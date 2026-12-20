package com.thatone.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import org.json.JSONObject

internal class SenderSignInRequired : IOException()

internal class SenderAuth(context: Context) {
    private val service by lazy { AuthorizationService(context.applicationContext) }
    private val file = AtomicFile(File(context.noBackupFilesDir, "sender-auth"))
    private val secrets = ExchangeSecrets("that-one-sender-auth")
    private val mutex = Mutex()
    private val redirect = if (BuildConfig.REHEARSAL && Uri.parse(BuildConfig.STAGING_ORIGIN).host == "localhost") {
        Uri.parse("${BuildConfig.APPLICATION_ID}:/oauth/callback")
    } else {
        Uri.parse("${BuildConfig.STAGING_ORIGIN}/oauth/callback")
    }
    private val issuer = Uri.parse(BuildConfig.OIDC_ISSUER)
    private var auth: AuthState? = null
    private var account: String? = null
    private var loaded = false

    suspend fun signInIntent(): Intent {
        check(configured)
        val configuration = suspendCancellableCoroutine { continuation ->
            AuthorizationServiceConfiguration.fetchFromIssuer(issuer) { result, _ ->
                if (result == null) continuation.resumeWithException(IOException())
                else continuation.resume(result)
            }
        }
        check(configuration.discoveryDoc?.issuer == issuer.toString() &&
            configuration.authorizationEndpoint.isHttps() && configuration.tokenEndpoint.isHttps())
        val request = AuthorizationRequest.Builder(configuration, BuildConfig.OIDC_CLIENT_ID,
            ResponseTypeValues.CODE, redirect)
            .setScope("openid offline_access exchange:send")
            .setPrompt("login consent")
            .setAdditionalParameters(mapOf(BuildConfig.OIDC_AUDIENCE_PARAMETER to BuildConfig.OIDC_AUDIENCE))
            .build()
        return service.getAuthorizationRequestIntent(request)
    }

    suspend fun finish(data: Intent, expectedSubject: String?): String = mutex.withLock {
        val response = AuthorizationResponse.fromIntent(data) ?: throw SenderSignInRequired()
        val request = response.request
        check(request.configuration.discoveryDoc?.issuer == issuer.toString() &&
            request.clientId == BuildConfig.OIDC_CLIENT_ID && request.redirectUri == redirect &&
            request.configuration.tokenEndpoint.isHttps() && request.codeVerifierChallengeMethod == "S256")
        withContext(NonCancellable + Dispatchers.IO) {
            val state = AuthState(response, null)
            val token = suspendCancellableCoroutine { continuation ->
                service.performTokenRequest(response.createTokenExchangeRequest()) { result, error ->
                    if (result == null) continuation.resumeWithException(error ?: SenderSignInRequired())
                    else continuation.resume(result)
                }
            }
            state.update(token, null)
            val subject = state.parsedIdToken?.subject ?: throw SenderSignInRequired()
            require(expectedSubject == null || expectedSubject == subject)
            save(state, subject)
            subject
        }
    }

    suspend fun signedInSubject(): String? = mutex.withLock {
        withContext(Dispatchers.IO) { load(); account }
    }

    suspend fun token(expectedSubject: String): String = mutex.withLock {
        withContext(NonCancellable + Dispatchers.IO) {
            val current = load()?.takeIf { account == expectedSubject } ?: throw SenderSignInRequired()
            val oldToken = current.accessToken
            suspendCancellableCoroutine { continuation ->
                current.performActionWithFreshTokens(service) { token, _, failure ->
                    try {
                        if (failure?.type == AuthorizationException.TYPE_OAUTH_TOKEN_ERROR) {
                            save(null, null)
                            throw SenderSignInRequired()
                        }
                        if (token == null) throw IOException()
                        if (token != oldToken) {
                            val returnedSubject = current.parsedIdToken?.subject
                            check(returnedSubject == null || returnedSubject == expectedSubject)
                            save(current, expectedSubject)
                        }
                        continuation.resume(token)
                    } catch (error: Exception) {
                        continuation.resumeWithException(error)
                    }
                }
            }
        }
    }

    suspend fun signOut() = mutex.withLock { withContext(Dispatchers.IO) { save(null, null) } }

    private fun load(): AuthState? {
        if (!loaded) {
            val json = try {
                JSONObject(secrets.open(file.openRead().bufferedReader().use { it.readText() }))
            } catch (_: FileNotFoundException) {
                null
            }
            val saved = json?.takeIf { it.getString("issuer") == issuer.toString() &&
                it.getString("client") == BuildConfig.OIDC_CLIENT_ID &&
                it.getString("origin") == BuildConfig.STAGING_ORIGIN }
            auth = saved?.getJSONObject("state")?.let(AuthState::jsonDeserialize)
            account = saved?.getString("subject")
            loaded = true
        }
        return auth
    }

    private fun save(value: AuthState?, subject: String?) {
        if (value == null) {
            file.delete()
            check(!file.baseFile.exists())
        } else {
            val json = JSONObject().put("issuer", issuer.toString()).put("client", BuildConfig.OIDC_CLIENT_ID)
                .put("origin", BuildConfig.STAGING_ORIGIN).put("state", value.jsonSerialize()).put("subject", subject)
            val stream = file.startWrite()
            try {
                stream.write(secrets.seal(json.toString()).toByteArray(Charsets.UTF_8))
                file.finishWrite(stream)
            } catch (error: Throwable) {
                file.failWrite(stream)
                throw error
            }
        }
        auth = value
        account = subject
        loaded = true
    }

    private fun Uri.isHttps() = scheme == "https" && host != null && userInfo == null

    companion object {
        val configured = BuildConfig.STAGING_ORIGIN.isNotEmpty()
    }
}
