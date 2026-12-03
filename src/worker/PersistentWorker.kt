package com.rules.android.lint.worker

import com.google.devtools.build.lib.worker.ProtoWorkerMessageProcessor
import com.google.devtools.build.lib.worker.WorkRequestHandler
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintStream
import java.nio.file.Path
import java.time.Duration

internal class PersistentWorker(
  private val workerWorkRequestCallback: Worker.WorkRequestCallback,
  private val stdin: InputStream = System.`in`,
  private val stdout: OutputStream = System.out,
  private val workingDirectory: Path = processWorkingDirectory(),
) : Worker {
  override fun processRequests(): Int {
    val realStdErr: PrintStream = System.err

    try {
      val workerHandler: WorkRequestHandler =
        WorkRequestHandler
          .WorkRequestHandlerBuilder(
            WorkRequestHandler.WorkRequestCallback { request, pw ->
              // Multiplex sandboxing stages each request's inputs under its own sandbox
              // directory, relative to the worker's working directory.
              val executionRoot = workingDirectory.resolve(request.sandboxDir).normalize()
              try {
                workerWorkRequestCallback.processWorkRequest(
                  request.argumentsList.toList(),
                  executionRoot,
                  pw,
                )
              } catch (e: Exception) {
                // WorkRequestHandler answers only RuntimeExceptions and InterruptedExceptions. Kotlin
                // does not declare checked exceptions, so any other one escaping here would leave
                // Bazel waiting on a request that never gets a response.
                if (e is InterruptedException) throw e
                e.printStackTrace(pw)
                1
              }
            },
            realStdErr,
            ProtoWorkerMessageProcessor(stdin, stdout),
          ).setCpuUsageBeforeGc(Duration.ofSeconds(10))
          .build()
      workerHandler.processRequests()
    } catch (e: IOException) {
      e.printStackTrace(realStdErr)
      return 1
    }

    return 0
  }
}
