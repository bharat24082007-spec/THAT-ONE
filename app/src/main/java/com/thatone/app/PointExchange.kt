package com.thatone.app

import android.content.Context
import android.graphics.Bitmap
import android.util.AtomicFile
import android.util.Base64
import com.thatone.vision.UnitPoint
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.security.SecureRandom
import java.util.UUID
import org.json.JSONObject

private const val ORIGIN = "http://127.0.0.1:8347"

internal data class ShareSession(
    val id: UUID,
    val referenceId: UUID,
    val sender: String,
    val setupKey: String? = null,
    val link: String? = null,
    val expiresAt: Long = 0,
    val revoking: Boolean = false,
    val operation: String? = null,
    val remoteOwner: String? = null,
    val remoteOrigin: String? = null,
    val startedAt: Long = 0,
) {
    val remote get() = remoteOwner != null

    companion object {
        fun create(referenceId: UUID, setupKey: String) = ShareSession(
            UUID.randomUUID(), referenceId,
            Base64.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), setupKey,
            expiresAt = System.currentTimeMillis() + 600_000,
        )
    }
}

internal class ShareStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "reference-share"))
    private val secrets = ExchangeSecrets("that-one-remote-link")

    @Synchronized
    fun read(): ShareSession? = try {
        val stored = file.openRead().bufferedReader().use { it.readText() }
        val value = JSONObject(if (stored.startsWith("{")) stored else secrets.open(stored))
        ShareSession(UUID.fromString(value.getString("id")), UUID.fromString(value.getString("referenceId")),
            value.getString("sender"), value.optional("setupKey"), value.optional("link"),
            value.getLong("expiresAt"), value.getBoolean("revoking"), value.optional("operation"),
            value.optional("remoteOwner"), value.optional("remoteOrigin"), value.optLong("startedAt"))
    } catch (_: FileNotFoundException) {
        null
    }

    @Synchronized
    fun write(session: ShareSession?) {
        if (session == null) {
            file.delete()
            check(!file.baseFile.exists())
            return
        }
        val value = JSONObject()
            .put("id", session.id.toString()).put("referenceId", session.referenceId.toString())
            .put("sender", session.sender).put("setupKey", session.setupKey).put("link", session.link)
            .put("expiresAt", session.expiresAt).put("revoking", session.revoking).put("operation", session.operation)
            .put("remoteOwner", session.remoteOwner).put("remoteOrigin", session.remoteOrigin).put("startedAt", session.startedAt)
        val stream = file.startWrite()
        try {
            val text = value.toString()
            stream.write((if (session.remote) secrets.seal(text) else text).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (failure: Throwable) {
            file.failWrite(stream)
            throw failure
        }
    }

    private fun JSONObject.optional(key: String) = if (isNull(key)) null else getString(key)
}

internal class ExchangeFailure(val status: Int, val reason: String) : IOException()

internal class PointExchange {
    fun publish(session: ShareSession, bitmap: Bitmap): ShareSession {
        val reply = request(session, "PUT", checkNotNull(session.setupKey)) { connection ->
            connection.setRequestProperty("X-Sender-Capability", session.sender)
            connection.setRequestProperty("X-Reference-Id", session.referenceId.toString())
            connection.setRequestProperty("X-Reference-Width", bitmap.width.toString())
            connection.setRequestProperty("X-Reference-Height", bitmap.height.toString())
            connection.setRequestProperty("X-Schema-Version", "1")
            connection.setRequestProperty("Content-Type", "image/png")
            connection.doOutput = true
            connection.setChunkedStreamingMode(32 * 1024)
            connection.outputStream.use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        val link = reply.getString("link")
        val pattern = Regex(Regex.escape("$ORIGIN/#${session.id}.") + "[A-Za-z0-9_-]{43}")
        check(reply.getInt("schemaVersion") == 1 && pattern.matches(link))
        return session.copy(setupKey = null, link = link, expiresAt = reply.getLong("expiresAt"))
    }

    fun point(session: ShareSession, bitmap: Bitmap): Pair<String, UnitPoint>? {
        return decodePoint(request(session, "GET"), session, bitmap)
    }

    fun revoke(session: ShareSession) {
        try {
            request(session, "DELETE") { connection ->
                session.setupKey?.let { connection.setRequestProperty("X-Setup-Key", it) }
            }
        } catch (error: ExchangeFailure) {
            if (error.status != 404 && error.status != 410) throw error
        }
    }

    private fun request(
        session: ShareSession,
        method: String,
        token: String = session.sender,
        configure: (HttpURLConnection) -> Unit = {},
    ): JSONObject {
        val connection = (URI("$ORIGIN/api/shares/${session.id}").toURL().openConnection(Proxy.NO_PROXY)
            as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            connectTimeout = 2500
            readTimeout = 5000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }
        try {
            configure(connection)
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use {
                val buffer = ByteArray(4097)
                var length = 0
                while (length < buffer.size) {
                    val count = it.read(buffer, length, buffer.size - length)
                    if (count < 0) break
                    length += count
                }
                check(length < buffer.size)
                String(buffer, 0, length, Charsets.UTF_8)
            }
            if (status !in 200..299) {
                val reason = bytes?.let { runCatching { JSONObject(it).optString("error") }.getOrNull() }
                throw ExchangeFailure(status, reason.orEmpty())
            }
            return JSONObject(checkNotNull(bytes))
        } finally {
            connection.disconnect()
        }
    }
}

internal fun decodePoint(reply: JSONObject, session: ShareSession, bitmap: Bitmap): Pair<String, UnitPoint>? {
    val value = reply.optJSONObject("point") ?: return null
    check(value.getInt("schemaVersion") == 1 && value.getString("referenceId") == session.referenceId.toString() &&
        value.getInt("width") == bitmap.width && value.getInt("height") == bitmap.height)
    val x = value.get("x") as? Number ?: error("Point has non-numeric coordinates")
    val y = value.get("y") as? Number ?: error("Point has non-numeric coordinates")
    val point = UnitPoint(x.toDouble(), y.toDouble())
    check(point.inBounds())
    return UUID.fromString(value.getString("operationId")).toString() to point
}
