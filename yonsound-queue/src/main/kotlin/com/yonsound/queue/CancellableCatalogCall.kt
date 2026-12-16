package com.yonsound.queue

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resumeWithException

/** Shared by queue providers and the catalog. Cancellation also interrupts the body read. */
suspend fun <T> Call.awaitCatalogResponse(read: (Response) -> T): T {
    currentCoroutineContext().ensureActive()
    return suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                // Close before delivering the result, even on malformed JSON or cancellation.
                continuation.resumeWith(runCatching {
                    response.use {
                        continuation.context.ensureActive()
                        read(it)
                    }
                })
            }
        })
    }
}
