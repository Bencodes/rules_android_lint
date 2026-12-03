package com.rules.android.lint.cli

import java.nio.file.Files
import java.nio.file.Path

/**
 * A writable `user.home` for lint, owned by the worker process.
 *
 * Lint keeps state under `user.home`, so the worker points it at a private temporary directory
 * instead of the real home directory. The property is JVM-global and lint caches the locations it
 * derives from it per classloader, so it is set once per process, before lint first runs, rather
 * than per request, where concurrent multiplex requests would race on it.
 */
internal object LintUserHome {
  private val directory: Path by lazy {
    Files.createTempDirectory("lint-user-home").also { home ->
      System.setProperty("user.home", home.toString())
      Runtime.getRuntime().addShutdownHook(Thread { home.toFile().deleteRecursively() })
    }
  }

  /** Points `user.home` at the lint user home, creating it on the first call. Thread-safe. */
  fun install() {
    directory
  }
}
