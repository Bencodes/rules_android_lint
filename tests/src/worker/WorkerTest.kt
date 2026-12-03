package com.rules.android.lint.worker

import com.google.devtools.build.lib.worker.WorkerProtocol.WorkRequest
import com.google.devtools.build.lib.worker.WorkerProtocol.WorkResponse
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import java.io.IOException
import java.nio.channels.Channels
import java.nio.channels.Pipe
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@RunWith(JUnit4::class)
class WorkerTest {
  @get:Rule
  val temporaryFolder = TemporaryFolder()

  @Test
  fun `does return persistent worker when persistent worker flags are passed`() {
    val worker = Worker.fromArgs(arrayOf("--persistent_worker"), NO_OP_CALLBACK)
    assertThat(worker).isInstanceOf(PersistentWorker::class.java)
  }

  @Test
  fun `does return invocation worker when persistent worker flags are not passed`() {
    val worker = Worker.fromArgs(emptyArray(), NO_OP_CALLBACK)
    assertThat(worker).isInstanceOf(InvocationWorker::class.java)
  }

  @Test
  fun `does invocation worker return expected exit code`() {
    val worker = Worker.fromArgs(arrayOf(""), Worker.WorkRequestCallback { _, _, _ -> 100 })
    val exitCode = worker.processRequests()
    assertThat(exitCode).isEqualTo(100)
  }

  @Test
  fun `invocation worker runs its request in the process working directory`() {
    var executionRoot: Path? = null
    val worker =
      Worker.fromArgs(arrayOf("--label", "one-shot")) { args, root, _ ->
        assertThat(args).containsExactly("--label", "one-shot")
        executionRoot = root
        0
      }

    worker.processRequests()

    assertThat(executionRoot!!.isAbsolute).isTrue()
    assertThat(
      Files.isSameFile(executionRoot!!, Paths.get(System.getProperty("user.dir"))),
    ).isTrue()
  }

  @Test
  fun `concurrent multiplex requests run in their own sandbox and report their own output`() {
    // Both requests write their output while both are still in flight, so output written to a
    // stream shared between requests would show up in both responses.
    val bothWritten = CyclicBarrier(2)
    val responses =
      runPersistentWorker(
        workingDirectory = Paths.get("/worker"),
        requests =
          listOf(
            WorkRequest
              .newBuilder()
              .setRequestId(1)
              .addArguments("first")
              .setSandboxDir("__sandbox/1/_main")
              .build(),
            WorkRequest
              .newBuilder()
              .setRequestId(2)
              .addArguments("second")
              .setSandboxDir("__sandbox/2/_main")
              .build(),
          ),
      ) { args, executionRoot, output ->
        output.print("${args.single()} ran in $executionRoot")
        bothWritten.await(5, TimeUnit.SECONDS)
        0
      }

    assertThat(responses.values.map { it.exitCode }).containsOnly(0)
    assertThat(responses.getValue(1).output)
      .contains("first ran in /worker/__sandbox/1/_main")
      .doesNotContain("second")
    assertThat(responses.getValue(2).output)
      .contains("second ran in /worker/__sandbox/2/_main")
      .doesNotContain("first")
  }

  @Test
  fun `unsandboxed requests run in the worker working directory`() {
    val responses =
      runPersistentWorker(
        workingDirectory = Paths.get("/execroot/_main"),
        requests = listOf(WorkRequest.newBuilder().addArguments("only").build()),
      ) { args, executionRoot, output ->
        output.print("${args.single()} ran in $executionRoot")
        0
      }

    assertThat(responses.getValue(0).exitCode).isEqualTo(0)
    assertThat(responses.getValue(0).output).contains("only ran in /execroot/_main")
  }

  @Test
  fun `a checked exception fails the request instead of leaving it unanswered`() {
    val responses =
      runPersistentWorker(
        workingDirectory = Paths.get("/execroot/_main"),
        requests = listOf(WorkRequest.newBuilder().setRequestId(3).build()),
      ) { _, _, _ -> throw IOException("disk full") }

    assertThat(responses.getValue(3).exitCode).isEqualTo(1)
    assertThat(responses.getValue(3).output).contains("disk full")
  }

  @Test
  fun `working directory keeps PWD when it names the current directory`() {
    val directory = temporaryFolder.newFolder("execroot").toPath()
    val link = Files.createSymbolicLink(temporaryFolder.root.toPath().resolve("link"), directory)

    assertThat(workingDirectory(pwd = link.toString(), userDir = directory.toString()))
      .isEqualTo(link)
  }

  @Test
  fun `working directory ignores a stale PWD`() {
    val directory = temporaryFolder.newFolder("execroot").toPath()
    val elsewhere = temporaryFolder.newFolder("elsewhere").toPath()

    assertThat(workingDirectory(pwd = elsewhere.toString(), userDir = directory.toString()))
      .isEqualTo(directory)
    assertThat(workingDirectory(pwd = null, userDir = directory.toString()))
      .isEqualTo(directory)
  }

  /** Sends [requests] to a [PersistentWorker] and returns its responses keyed by request id. */
  private fun runPersistentWorker(
    workingDirectory: Path,
    requests: List<WorkRequest>,
    callback: Worker.WorkRequestCallback,
  ): Map<Int, WorkResponse> {
    val requestPipe = Pipe.open()
    val responsePipe = Pipe.open()
    val worker =
      PersistentWorker(
        workerWorkRequestCallback = callback,
        stdin = Channels.newInputStream(requestPipe.source()),
        stdout = Channels.newOutputStream(responsePipe.sink()),
        workingDirectory = workingDirectory,
      )
    val workerThread = thread { worker.processRequests() }
    val reader = Executors.newSingleThreadExecutor()
    val responses =
      try {
        val requestStream = Channels.newOutputStream(requestPipe.sink())
        requests.forEach { it.writeDelimitedTo(requestStream) }
        requestStream.flush()
        val responseStream = Channels.newInputStream(responsePipe.source())
        val responses =
          reader
            .submit<List<WorkResponse?>> {
              requests.map { WorkResponse.parseDelimitedFrom(responseStream) }
            }.get(10, TimeUnit.SECONDS)
        assertThat(responses).doesNotContainNull()
        responses.filterNotNull().associateBy { it.requestId }
      } finally {
        // Closing the request pipe ends the worker loop, which restores the System streams.
        requestPipe.sink().close()
        workerThread.join(TimeUnit.SECONDS.toMillis(5))
        reader.shutdownNow()
        requestPipe.source().close()
        responsePipe.sink().close()
        responsePipe.source().close()
      }
    assertThat(workerThread.isAlive).isFalse()
    return responses
  }

  companion object {
    private val NO_OP_CALLBACK = Worker.WorkRequestCallback { _, _, _ -> TODO("NO-OP!") }
  }
}
