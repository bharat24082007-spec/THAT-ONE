package com.thatone.app

import android.graphics.Bitmap
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONObject

internal class RemoteExchange(private val auth: SenderAuth) {
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .callTimeout(24, TimeUnit.SECONDS)
        .build()

    suspend fun publish(session: ShareSession, bitmap: Bitmap, progress: (Float) -> Unit): ShareSession {
        val bytes = withContext(Dispatchers.Default) {
            ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }.toByteArray()
        }
        if (bytes.size > 9 * 1024 * 1024) throw ExchangeFailure(413, "too_large")
        val digest = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val reply = request(session) {
            header("X-Reference-Id", session.referenceId.toString())
            header("X-Reference-Width", bitmap.width.toString())
            header("X-Reference-Height", bitmap.height.toString())
            header("X-Schema-Version", "1")
            header("X-Operation-Time", session.startedAt.toString())
            header("X-Content-SHA256", digest)
            put(PhotoBody(bytes, progress))
        }
        val link = reply.getString("link")
        check(reply.getInt("schemaVersion") == 1 &&
            Regex(Regex.escape("${BuildConfig.STAGING_ORIGIN}/#${session.id}.") + "[A-Za-z0-9_-]{43}").matches(link))
        return session.copy(link = link, expiresAt = reply.getLong("expiresAt"))
    }

    suspend fun point(session: ShareSession, bitmap: Bitmap) = decodePoint(request(session) { get() }, session, bitmap)

    suspend fun revoke(session: ShareSession) {
        request(session) { delete() }
    }

    private suspend fun request(session: ShareSession, configure: Request.Builder.() -> Unit): JSONObject {
        if (session.remoteOrigin != BuildConfig.STAGING_ORIGIN || !SenderAuth.configured) throw SenderSignInRequired()
        val token = auth.token(checkNotNull(session.remoteOwner))
        val request = Request.Builder().url("${BuildConfig.STAGING_ORIGIN}/api/sender/${session.id}")
            .header("Authorization", "Bearer $token").header("Accept", "application/json")
            .apply(configure).build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val json = response.use {
                            val body = checkNotNull(it.body).source()
                            body.request(4097)
                            check(body.buffer.size <= 4096)
                            val value = JSONObject(body.readUtf8())
                            if (!it.isSuccessful) throw ExchangeFailure(it.code, value.optString("error"))
                            value
                        }
                        continuation.resume(json)
                    } catch (error: Exception) {
                        continuation.resumeWithException(error)
                    }
                }
            })
        }
    }

    private class PhotoBody(private val bytes: ByteArray, private val progress: (Float) -> Unit) : RequestBody() {
        override fun contentType() = "image/png".toMediaType()
        override fun contentLength() = bytes.size.toLong()
        override fun isOneShot() = true

        override fun writeTo(sink: BufferedSink) {
            var sent = 0
            while (sent < bytes.size) {
                val length = minOf(65_536, bytes.size - sent)
                sink.write(bytes, sent, length)
                sent += length
                progress(sent.toFloat() / bytes.size)
            }
        }
    }
}
