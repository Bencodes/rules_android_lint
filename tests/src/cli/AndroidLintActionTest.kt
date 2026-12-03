package com.rules.android.lint.cli

import com.android.tools.lint.Main
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.CyclicBarrier
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.concurrent.thread

@RunWith(JUnit4::class)
class AndroidLintActionTest {
  @get:Rule
  val temporaryFolder = TemporaryFolder()

  private val executionRoot: Path by lazy { temporaryFolder.root.toPath() }

  private val stderr = PrintWriter(System.err, true)

  @Before
  fun setUp() {
    Main.reset()
  }

  @Test
  fun `sequential work requests reuse a single cached lint classloader`() {
    val cache = AndroidLintCliInvokerCache(parentClassloader = javaClass.classLoader)
    val executor = AndroidLintAction.AndroidLintExecutor(cache)
    val jar = writeStubLintJar(executionRoot.resolve("lint.jar"))

    val firstExitCode =
      executor.processWorkRequest(
        workRequestArgs(jar, "first"),
        executionRoot,
        stderr,
      )
    val secondExitCode =
      executor.processWorkRequest(
        workRequestArgs(jar, "second"),
        executionRoot,
        stderr,
      )

    assertThat(firstExitCode).isEqualTo(0)
    assertThat(secondExitCode).isEqualTo(0)
    assertThat(Main.recordedRuns).hasSize(2)
    assertThat(cache.createdCount).isEqualTo(1)
  }

  @Test
  fun `lint issue exit codes do not fail the work request or evict the cache`() {
    // By design the action always succeeds and produces a report; enforcement happens in the
    // android_lint_test validator. A lint exit code must not kill or degrade the worker.
    val cache = AndroidLintCliInvokerCache(parentClassloader = javaClass.classLoader)
    val executor = AndroidLintAction.AndroidLintExecutor(cache)
    val jar = writeStubLintJar(executionRoot.resolve("lint.jar"))

    Main.exitCode = AndroidLintCliInvoker.ERRNO_ERRORS
    val errorsExitCode =
      executor.processWorkRequest(
        workRequestArgs(jar, "failing"),
        executionRoot,
        stderr,
      )

    Main.exitCode = AndroidLintCliInvoker.ERRNO_SUCCESS
    val successExitCode =
      executor.processWorkRequest(
        workRequestArgs(jar, "passing"),
        executionRoot,
        stderr,
      )

    assertThat(errorsExitCode).isEqualTo(0)
    assertThat(successExitCode).isEqualTo(0)
    assertThat(Main.recordedRuns).hasSize(2)
    assertThat(cache.createdCount).isEqualTo(1)
  }

  @Test
  fun `concurrent requests share one lint user home that outlives them`() {
    val cache = AndroidLintCliInvokerCache(parentClassloader = javaClass.classLoader)
    val executor = AndroidLintAction.AndroidLintExecutor(cache)
    val jar = writeStubLintJar(executionRoot.resolve("lint.jar"))
    Main.runBarrier = CyclicBarrier(2)

    val exitCodes = IntArray(2)
    listOf("first", "second")
      .mapIndexed { index, label ->
        thread {
          exitCodes[index] =
            executor.processWorkRequest(
              workRequestArgs(jar, label),
              executionRoot,
              stderr,
            )
        }
      }.forEach { it.join() }

    val userHomes = Main.recordedRuns.map { it.userHome }
    assertThat(exitCodes).containsOnly(0)
    assertThat(userHomes).hasSize(2).doesNotContainNull()
    assertThat(userHomes.distinct()).hasSize(1)
    assertThat(userHomes.first()).contains("lint-user-home")
    assertThat(Files.isDirectory(Paths.get(userHomes.first()!!))).isTrue()
  }

  @Test
  fun `sandboxed request resolves every path against its sandbox`() {
    // The worker runs in a different directory than the sandbox, so any path resolved against the
    // worker's own working directory would miss these files.
    val sandbox = temporaryFolder.newFolder("worker", "__sandbox", "7", "_main").toPath()
    writeStubLintJar(sandbox.resolve("tools/lint.jar"))
    writeFile(sandbox.resolve("src/Foo.java"))
    writeFile(sandbox.resolve("src/AndroidManifest.xml"))
    writeFile(sandbox.resolve("lib/dep.jar"))
    writeFile(sandbox.resolve("libs/fixture.aar"))
    writeStubLintJar(sandbox.resolve("libs/fixture-aar/lint.jar"))
    writeFile(sandbox.resolve("lint.xml"))
    writeFile(sandbox.resolve("baseline.xml"))
    Files.createDirectories(sandbox.resolve("external/androidsdk"))
    Files.createDirectories(sandbox.resolve("external/jdk"))
    Files.write(
      sandbox.resolve("lint.flags"),
      listOf(
        "--android-lint-cli-tool",
        "tools/lint.jar",
        "--label",
        "sandboxed",
        "--src",
        "src/Foo.java",
        "--android-manifest",
        "src/AndroidManifest.xml",
        "--classpath-jar",
        "lib/dep.jar",
        "--classpath-aar",
        "libs/fixture.aar:libs/fixture-aar",
        "--config-file",
        "lint.xml",
        "--baseline-file",
        "baseline.xml",
        "--android-home",
        "external/androidsdk",
        "--jdk-home",
        "external/jdk",
        "--output",
        "bazel-out/cfg/bin/report.xml",
        "--compile-sdk-version",
        "34",
        "--java-language-level",
        "17",
        "--kotlin-language-level",
        "1.9",
      ),
    )
    val executor =
      AndroidLintAction.AndroidLintExecutor(
        AndroidLintCliInvokerCache(parentClassloader = javaClass.classLoader),
      )
    val output = StringWriter()

    val exitCode = executor.processWorkRequest(listOf("@lint.flags"), sandbox, PrintWriter(output))

    assertThat(output.toString()).isEmpty()
    assertThat(exitCode).isEqualTo(0)
    val run = Main.recordedRuns.single()
    val lintArgs = run.args
    assertThat(lintArgs.argumentAfter("--xml"))
      .isEqualTo(sandbox.resolve("bazel-out/cfg/bin/report.xml").toString())
    assertThat(lintArgs.argumentAfter("--path-variables")).isEqualTo("PWD=$sandbox")
    assertThat(lintArgs.argumentAfter("--config")).isEqualTo(sandbox.resolve("lint.xml").toString())
    assertThat(lintArgs.argumentAfter("--sdk-home"))
      .isEqualTo(sandbox.resolve("external/androidsdk").toString())
    assertThat(lintArgs.argumentAfter("--jdk-home"))
      .isEqualTo(sandbox.resolve("external/jdk").toString())
    assertThat(run.projectXml)
      .contains("<root dir=\"$sandbox\"/>")
      .contains("<src file=\"${sandbox.resolve("src/Foo.java")}\"/>")
      .contains("<manifest file=\"${sandbox.resolve("src/AndroidManifest.xml")}\"/>")
      .contains("<classpath jar=\"${sandbox.resolve("lib/dep.jar")}\"/>")
      .contains(
        "<aar extracted=\"${sandbox.resolve("libs/fixture-aar")}\" " +
          "file=\"${sandbox.resolve("libs/fixture.aar")}\"/>",
      ).contains("<lint-checks jar=\"${sandbox.resolve("libs/fixture-aar/lint.jar")}\"/>")
  }

  @Test
  fun `requests in different sandboxes share the cached lint classloader`() {
    // Sandboxes stage the same lint jar through different symlinks; the cache must see through
    // them, or every sandboxed request would reload lint.
    val realJar = writeStubLintJar(executionRoot.resolve("execroot/lint.jar"))
    val cache = AndroidLintCliInvokerCache(parentClassloader = javaClass.classLoader)
    val executor = AndroidLintAction.AndroidLintExecutor(cache)

    val exitCodes =
      listOf("1", "2").map { id ->
        val sandbox = temporaryFolder.newFolder("sandbox-$id").toPath()
        Files.createDirectories(sandbox.resolve("tools"))
        Files.createSymbolicLink(sandbox.resolve("tools/lint.jar"), realJar)
        executor.processWorkRequest(
          workRequestArgs(Paths.get("tools/lint.jar"), "sandbox-$id"),
          sandbox,
          stderr,
        )
      }

    assertThat(exitCodes).containsOnly(0)
    assertThat(Main.recordedRuns).hasSize(2)
    assertThat(cache.createdCount).isEqualTo(1)
  }

  @Test
  fun `failed request reports its error to its own output`() {
    val executor =
      AndroidLintAction.AndroidLintExecutor(
        AndroidLintCliInvokerCache(parentClassloader = javaClass.classLoader),
      )
    val output = StringWriter()

    val exitCode =
      executor.processWorkRequest(listOf("@missing.flags"), executionRoot, PrintWriter(output))

    assertThat(exitCode).isEqualTo(1)
    assertThat(output.toString()).contains("missing.flags")
  }

  private fun workRequestArgs(
    lintJar: Path,
    label: String,
  ): List<String> {
    val output = executionRoot.resolve("$label-output.xml")
    return listOf(
      "--android-lint-cli-tool",
      lintJar.toString(),
      "--label",
      label,
      "--output",
      output.toString(),
      "--compile-sdk-version",
      "34",
      "--java-language-level",
      "17",
      "--kotlin-language-level",
      "1.9",
    )
  }

  private fun writeFile(path: Path) {
    Files.createDirectories(path.parent)
    Files.writeString(path, "stub")
  }

  private fun writeStubLintJar(jar: Path): Path {
    Files.createDirectories(jar.parent)
    JarOutputStream(Files.newOutputStream(jar)).use { stream ->
      stream.putNextEntry(JarEntry("stub.txt"))
      stream.write("stub".toByteArray())
      stream.closeEntry()
    }
    return jar
  }
}

private fun List<String>.argumentAfter(argument: String): String {
  val argumentIndex = indexOf(argument)
  assertThat(argumentIndex)
    .describedAs("argument index for %s in %s", argument, this)
    .isGreaterThanOrEqualTo(0)
  assertThat(argumentIndex + 1)
    .describedAs("value index for %s in %s", argument, this)
    .isLessThan(size)
  return this[argumentIndex + 1]
}
