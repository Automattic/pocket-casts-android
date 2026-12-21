package au.com.shiftyjelly.pocketcasts.utils

import timber.log.Timber

class ChainedExceptionHandler(
    val handlers: List<Thread.UncaughtExceptionHandler>,
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        handlers.forEach { handler ->
            runCatching { handler.uncaughtException(thread, throwable) }.onFailure { Timber.e(it, "Uncaught exception handler failed") }
        }
    }
}
