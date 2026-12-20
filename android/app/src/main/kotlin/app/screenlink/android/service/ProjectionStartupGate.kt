package app.screenlink.android.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

/** Correlates each asynchronous foreground promotion with only its own request. */
internal class ProjectionStartupGate {
    internal class Attempt internal constructor(
        val id: Long,
        private val outcome: CompletableDeferred<Boolean> = CompletableDeferred()
    ) {
        val ready: Deferred<Boolean> get() = outcome
        internal fun complete(ready: Boolean) { outcome.complete(ready) }
    }

    private var nextId = 0L
    private var current: Attempt? = null

    @Synchronized
    fun begin(): Attempt {
        val previous = current
        return Attempt(++nextId).also {
            current = it
            previous?.complete(false)
        }
    }

    @Synchronized
    fun accepts(id: Long): Boolean = current?.let { it.id == id && !it.ready.isCompleted } == true

    @Synchronized
    fun isCurrent(attempt: Attempt): Boolean = current === attempt

    @Synchronized
    fun complete(id: Long, ready: Boolean) {
        current?.takeIf { it.id == id }?.complete(ready)
    }

    @Synchronized
    fun invalidate() {
        val previous = current
        current = null
        previous?.complete(false)
    }
}
