package com.android.tools.lint

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit

/**
 * Test stub standing in for lint's real entrypoint. [AndroidLintCliInvoker] resolves this class
 * reflectively through the jar classloader, which delegates to the test classpath, so tests can
 * observe invocations through the companion recorders.
 */
class Main {
  @JvmField
  val flags: LintCliFlags = LintCliFlags()

  fun run(args: Array<String>): Int {
    runBarrier?.await(5, TimeUnit.SECONDS)
    recordedRuns.add(
      RunRecord(
        instance = this,
        args = args.toList(),
        checkDependencies = flags.checkDependencies,
        userHome = System.getProperty("user.home"),
        // The worker deletes the project file once the request finishes, so read it now.
        projectXml =
          args
            .indexOf("--project")
            .takeIf { it >= 0 }
            ?.let { File(args[it + 1]).readText() },
      ),
    )
    return exitCode
  }

  data class RunRecord(
    val instance: Main,
    val args: List<String>,
    val checkDependencies: Boolean,
    val userHome: String?,
    val projectXml: String?,
  )

  companion object {
    val recordedRuns = CopyOnWriteArrayList<RunRecord>()

    @Volatile
    var exitCode: Int = 0

    /** When set, run() blocks until [CyclicBarrier.parties] runs are in flight concurrently. */
    @Volatile
    var runBarrier: CyclicBarrier? = null

    fun reset() {
      recordedRuns.clear()
      exitCode = 0
      runBarrier = null
    }
  }
}
