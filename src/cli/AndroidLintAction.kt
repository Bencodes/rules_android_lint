package com.rules.android.lint.cli

import com.rules.android.lint.worker.Worker
import java.io.PrintWriter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess

object AndroidLintAction {
  @JvmStatic
  fun main(args: Array<String>) {
    val worker = Worker.fromArgs(args, AndroidLintExecutor())
    val exitCode = worker.processRequests()
    exitProcess(exitCode)
  }

  internal class AndroidLintExecutor(
    private val invokerCache: AndroidLintCliInvokerCache = AndroidLintCliInvokerCache(),
  ) : Worker.WorkRequestCallback {
    override fun processWorkRequest(
      args: List<String>,
      executionRoot: Path,
      output: PrintWriter,
    ): Int {
      val workingDirectory = Files.createTempDirectory("rules")

      try {
        val runner = AndroidLintRunner(invokerCache)
        val parsedArgs = AndroidLintActionArgs.parseArgs(args, executionRoot)
        runner.runAndroidLint(parsedArgs, workingDirectory)
        return 0
      } catch (exception: Exception) {
        if (exception is InterruptedException) throw exception
        exception.printStackTrace(output)
        return 1
      } finally {
        try {
          workingDirectory.toFile().deleteRecursively()
        } catch (e: Exception) {
          e.printStackTrace(output)
        }
      }
    }
  }
}
