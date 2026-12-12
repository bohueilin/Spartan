package com.spartan.data.whoop

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.spartan.data.security.SecureTokenStore
import com.spartan.data.security.SecureTokenStore.Companion.WHOOP_ACCESS
import com.spartan.data.security.SecureTokenStore.Companion.WHOOP_REFRESH
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ClientSecretPost
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.TokenRequest
import net.openid.appauth.TokenResponse
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Only an explicitly enabled personal debug build can use these credentials. */
class WhoopConfig(
    val clientId: String,
    val clientSecret: String,
    enabled: Boolean = false,
) {
    val isConfigured = enabled && clientId.isNotBlank() && clientSecret.isNotBlank()

    companion object {
        const val REDIRECT_URI = "com.spartan.oauth://whoop"
        const val AUTH_URL = "https://api.prod.whoop.com/oauth/oauth2/auth"
        const val TOKEN_URL = "https://api.prod.whoop.com/oauth/oauth2/token"
        const val API_BASE_URL = "https://api.prod.whoop.com/developer/"
        val DEFAULT_SCOPES = listOf("read:recovery", "read:sleep", "read:cycles", "read:profile", "offline")
    }
}

/**
 * AppAuth authorization code + PKCE. Only the requesting process can complete browser consent.
 * A disconnect, cancellation or local wipe invalidates the pending request and any token call.
 * No token is exposed in UI state, exceptions or logs.
 */
class WhoopAuthManager(
    context: Context,
    private val config: WhoopConfig,
    private val tokenStore: SecureTokenStore,
    private val client: Lazy<OkHttpClient> = lazy {
        OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(15, TimeUnit.SECONDS).build()
    },
    private val browserIntent: (AuthorizationRequest) -> Intent = { request ->
        val service = AuthorizationService(context)
        try {
            service.getAuthorizationRequestIntent(request)
        } finally {
            service.dispose()
        }
    },
) {
    val isAvailable = config.isConfigured
    private val serviceConfig by lazy {
        AuthorizationServiceConfiguration(Uri.parse(WhoopConfig.AUTH_URL), Uri.parse(WhoopConfig.TOKEN_URL))
    }
    private var pending: AuthorizationRequest? = null
    private var activeCall: Call? = null
    private val _connecting = MutableStateFlow(false)
    val connecting = _connecting.asStateFlow()
    private val _connected = MutableStateFlow(isAvailable && readToken(WHOOP_ACCESS) != null)
    val connected = _connected.asStateFlow()

    private fun String?.validToken(): String? =
        this?.takeIf { token -> token.isNotEmpty() && token.all { it in '!'..'~' } }

    private fun readToken(key: String): String? = try {
        tokenStore.load(key).validToken()
    } catch (_: Exception) {
        null
    }

    fun isConnected(): Boolean = accessToken() != null

    @Synchronized
    internal fun accessToken(): String? {
        if (!_connected.value) return null
        return readToken(WHOOP_ACCESS).also { if (it == null) _connected.value = false }
    }

    @Synchronized
    fun authorizationIntent(): Intent? {
        if (!isAvailable || isConnected() || _connecting.value) return null
        return try {
            val request = AuthorizationRequest.Builder(
                serviceConfig, config.clientId, ResponseTypeValues.CODE, Uri.parse(WhoopConfig.REDIRECT_URI),
            ).setScopes(WhoopConfig.DEFAULT_SCOPES).build()
            check(request.codeVerifierChallengeMethod == "S256" && !request.state.isNullOrBlank())
            browserIntent(request).also {
                pending = request
                _connecting.value = true
            }
        } catch (_: Exception) {
            null // No usable browser. Nothing was recorded or sent.
        }
    }

    @Synchronized
    internal fun pendingAuthorizationState(): String? = pending?.state

    @Synchronized
    fun cancelAuthorization() {
        if (_connecting.value) invalidateRequest()
    }

    /** Consume exactly one response. Never take endpoints or the verifier from the returned Intent. */
    suspend fun handleAuthResponse(data: Intent?): Result<Unit> {
        val exchange = synchronized(this) {
            val request = pending ?: return failure()
            pending = null
            try {
                val uri = requireNotNull(data?.data)
                require(uri.buildUpon().clearQuery().build() == request.redirectUri)
                require(!uri.queryParameterNames.contains("error") && !data.hasExtra(AuthorizationException.EXTRA_EXCEPTION))
                val response = requireNotNull(AuthorizationResponse.fromIntent(data))
                val code = requireNotNull(uri.getQueryParameters("code").singleOrNull())
                require(code.isNotBlank() && code == response.authorizationCode)
                require(uri.getQueryParameters("state").singleOrNull() == request.state && response.state == request.state)
                val tokenRequest = AuthorizationResponse.Builder(request).setAuthorizationCode(code)
                    .build().createTokenExchangeRequest()
                startExchange(tokenRequest)
            } catch (_: Exception) {
                invalidateRequest()
                return failure()
            }
        }
        return completeExchange(exchange)
    }

    /** Called once per 401 by the single-flight authenticator, never to silently start consent. */
    internal suspend fun refresh(): Result<Unit> {
        val exchange = synchronized(this) {
            if (!isConnected() || activeCall != null) return failure()
            val refresh = readToken(WHOOP_REFRESH) ?: run {
                clearLocalSession()
                return failure()
            }
            val request = TokenRequest.Builder(serviceConfig, config.clientId)
                .setGrantType("refresh_token")
                .setRefreshToken(refresh)
                .build()
            startExchange(request)
        }
        return completeExchange(exchange)
    }

    private class Exchange(val request: TokenRequest, val call: Call)

    // Keep AppAuth's PKCE and ClientSecretPost encoding, using a separate cancellable HTTP call
    // so neither token refresh nor user cancellation can be blocked by the API client's dispatcher.
    private fun startExchange(request: TokenRequest): Exchange {
        val auth = ClientSecretPost(config.clientSecret).getRequestParameters(config.clientId)
        val form = FormBody.Builder()
        (request.requestParameters + auth).forEach { (key, value) -> form.add(key, value) }
        val call = client.value.newCall(Request.Builder().url(WhoopConfig.TOKEN_URL).post(form.build()).build())
        activeCall = call
        return Exchange(request, call)
    }

    private suspend fun completeExchange(exchange: Exchange): Result<Unit> {
        val request = exchange.request
        val call = exchange.call
        try {
            val response = withContext(Dispatchers.IO) {
                call.execute().use { result ->
                    val json = JSONObject(requireNotNull(result.body).string())
                    if ((result.code == 400 || result.code == 401) && json.optString("error") == "invalid_grant") {
                        return@use null
                    }
                    check(result.isSuccessful && !json.has("error"))
                    // OAuth may omit scope for an unchanged grant. When the provider
                    // explicitly narrows it, never turn that into full local consent.
                    if (json.has("scope")) {
                        val scopes = (json.opt("scope") as? String)?.split(' ').orEmpty()
                        if (!scopes.containsAll(WhoopConfig.DEFAULT_SCOPES)) return@use null
                    }
                    check(json.opt("access_token") is String)
                    check(!json.has("refresh_token") || json.opt("refresh_token") is String)
                    TokenResponse.Builder(request).fromResponseJson(json).build()
                }
            }
            val coroutine = currentCoroutineContext()
            synchronized(this) {
                coroutine.ensureActive()
                if (activeCall !== call) return failure()
                if (response == null) {
                    if (request.refreshToken != null) clearLocalSession()
                    return failure()
                }
                if (!response.tokenType.equals("Bearer", ignoreCase = true)) return failure()
                val access = response.accessToken.validToken() ?: return failure()
                val refresh = (response.refreshToken ?: request.refreshToken).validToken() ?: return failure()
                tokenStore.replaceWhoopSession(access, refresh)
                _connected.value = true
            }
            return Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A transient network or provider failure is not evidence of revocation.
            return failure()
        } finally {
            synchronized(this) {
                if (activeCall === call) {
                    activeCall = null
                    _connecting.value = false
                }
            }
        }
    }

    /** Only the still-current bearer can be invalidated by a second 401 after refreshing. */
    @Synchronized
    internal fun rejectAccessToken(rejected: String) {
        if (accessToken() == rejected) clearLocalSession()
    }

    private fun failure(): Result<Unit> = Result.failure(IOException("WHOOP authorization unavailable"))

    private fun invalidateRequest() {
        pending = null
        activeCall?.cancel()
        activeCall = null
        _connecting.value = false
    }

    /** Privacy erasure must always work locally and invalidate even an unfinished sign-in. */
    @Synchronized
    fun clearLocalSession() {
        invalidateRequest()
        _connected.value = false
        tokenStore.replaceWhoopSession(null, null)
    }

    /** User-initiated disconnect also asks WHOOP to revoke the grant, best effort after local clear. */
    fun disconnect() {
        val token = synchronized(this) {
            accessToken().also { clearLocalSession() }
        } ?: return
        val request = Request.Builder()
            .url("${WhoopConfig.API_BASE_URL}v2/user/access")
            .header("Authorization", "Bearer $token")
            .delete()
            .build()
        client.value.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) = response.close()
        })
    }
}
