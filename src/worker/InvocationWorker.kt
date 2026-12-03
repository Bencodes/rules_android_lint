package com.rules.android.lint.worker

import java.io.PrintWriter

internal class InvocationWorker(
  private val args: Array<String>,
  private val workerMessageProcessor: Worker.WorkRequestCallback,
) : Worker {
  override fun processRequests(): Int {
    // Handle a single work request
    val output = PrintWriter(System.err, true)
    return try {
      workerMessageProcessor.processWorkRequest(
        args.toList(),
        processWorkingDirectory(),
        output,
      )
    } finally {
      output.flush()
    }
  }
}
