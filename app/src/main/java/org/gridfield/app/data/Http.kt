package org.gridfield.app.data

import kotlinx.coroutines.CancellableContinuation
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import org.gridfield.app.BuildConfig
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Sent to every tile and parcel provider. Built from the Gradle version so the
// identifier cannot drift from the released app.
internal val USER_AGENT = "GridField/${BuildConfig.VERSION_NAME} Android (${BuildConfig.APPLICATION_ID})"

internal fun <T> Call.readAsync(continuation: CancellableContinuation<T>, read: (Response) -> T) {
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

        override fun onResponse(call: Call, response: Response) {
            val value = try {
                response.use {
                    if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                    read(it)
                }
            } catch (e: Exception) {
                continuation.resumeWithException(e)
                return
            }
            continuation.resume(value)
        }
    })
}
