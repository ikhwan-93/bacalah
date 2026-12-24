package app.bacalah.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Receives each value a Kotlin flow emits; Task 18 feeds it typed `IosListener`s from Swift. */
interface IosListener {
    fun onValue(value: Any?)
}

/** Cancels one flow subscription. */
class CancelHandle internal constructor(private val job: Job) {
    fun cancel() = job.cancel()
}

internal fun <T> watchOnMain(flow: Flow<T>, listener: IosListener): CancelHandle =
    CancelHandle(
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            flow.collect { listener.onValue(it) }
        },
    )
