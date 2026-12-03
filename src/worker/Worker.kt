package com.rules.android.lint.worker

import java.io.IOException
import java.io.PrintWriter
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

interface Worker {
  fun processRequests(): Int

  fun interface WorkRequestCallback {
    /**
     * Processes an individual work request.
     *
     * @param args the request arguments, possibly a single `@flagfile`.
     * @param executionRoot the absolute directory that relative paths in [args], including a
     *   `@flagfile`, resolve against. For a multiplex sandboxed request this is the request's
     *   sandbox directory; otherwise it is the worker's working directory.
     * @param output receives the diagnostic output for this request only.
     */
    fun processWorkRequest(
      args: List<String>,
      executionRoot: Path,
      output: PrintWriter,
    ): Int
  }

  companion object {
    /**
     * Creates the appropriate worker instance using the provided worker arguments.
     *
     * If `--persistent_worker` exists in the arguments, an instance of PersistentWorker will
     * be returned. Otherwise an instance of InvocationWorker will be returned.
     */
    fun fromArgs(
      args: Array<String>,
      workerMessageProcessor: WorkRequestCallback,
    ): Worker =
      when {
        "--persistent_worker" in args -> PersistentWorker(workerMessageProcessor)
        else -> InvocationWorker(args, workerMessageProcessor)
      }
  }
}

/** The worker process's working directory: the execution root for unsandboxed requests. */
internal fun processWorkingDirectory(): Path =
  workingDirectory(pwd = System.getenv("PWD"), userDir = System.getProperty("user.dir"))

/**
 * Prefers [pwd], which keeps the path in the form the worker was launched with, but only when it
 * names the same directory as [userDir]: a launcher that changes directory without a shell can
 * leave a stale `PWD` behind.
 */
internal fun workingDirectory(
  pwd: String?,
  userDir: String,
): Path {
  val current = Paths.get(userDir).toAbsolutePath().normalize()
  if (pwd.isNullOrEmpty()) {
    return current
  }
  val logical = Paths.get(pwd).normalize()
  val namesCurrent =
    try {
      logical.isAbsolute && Files.isSameFile(logical, current)
    } catch (e: IOException) {
      false
    }
  return if (namesCurrent) logical else current
}
