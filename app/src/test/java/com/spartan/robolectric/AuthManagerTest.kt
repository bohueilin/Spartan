package com.spartan.robolectric

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spartan.BuildConfig
import com.spartan.data.calendar.CalendarAuthManager
import com.spartan.data.calendar.CalendarConfig
import com.spartan.data.healthconnect.HealthConnectSource
import com.spartan.data.local.AppDatabase
import com.spartan.data.repository.HealthRepository
import com.spartan.data.security.EncryptedTokenStore
import com.spartan.data.security.InMemoryTokenStore
import com.spartan.data.security.SecureTokenStore
import com.spartan.data.security.SecureTokenStore.Companion.GOOGLE_ACCESS
import com.spartan.data.security.SecureTokenStore.Companion.GOOGLE_REFRESH
import com.spartan.data.security.SecureTokenStore.Companion.WHOOP_ACCESS
import com.spartan.data.security.SecureTokenStore.Companion.WHOOP_REFRESH
import com.spartan.data.security.redirectForAppAuth
import com.spartan.data.whoop.MockWhoopClient
import com.spartan.data.whoop.WhoopApi
import com.spartan.data.whoop.WhoopAuthManager
import com.spartan.data.whoop.WhoopConfig
import com.spartan.di.AppModule
import kotlinx.coroutines.runBlocking
import net.openid.appauth.AuthorizationManagementActivity
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** OAuth managers: PKCE/scopes of the consent request, and disconnect = local clear + best-effort revoke. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AuthManagerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val store = InMemoryTokenStore()
    private val sent = CopyOnWriteArrayList<Request>()
    // Per request: sent off the main thread, after the local tokens were already gone.
    private val sentInBackgroundAfterClear = CopyOnWriteArrayList<Boolean>()
    private var failure: IOException? = null
    private var status = 200
    private var body = """{"token_type":"Bearer","access_token":"new","refresh_token":"rotated"}"""
    private var beforeResponse: () -> Unit = {}
    private lateinit var launched: AuthorizationRequest

    // Answers in place of WHOOP/Google (or fails like a dead network), so no real request is made.
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        sent += chain.request()
        sentInBackgroundAfterClear += !Looper.getMainLooper().isCurrentThread &&
            listOf(WHOOP_ACCESS, WHOOP_REFRESH, GOOGLE_ACCESS, GOOGLE_REFRESH).all { store.load(it) == null }
        failure?.let { throw it }
        beforeResponse()
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("Response")
            .body(body.toResponseBody()).build()
    }.build()

    private val config = WhoopConfig("client-id", "fake-secret", enabled = true)
    private val whoop by lazy {
        WhoopAuthManager(context, config, store, lazyOf(client)) {
            launched = it
            Intent()
        }
    }

    private fun callback(): Intent {
        val uri = launched.redirectUri.buildUpon().appendQueryParameter("state", launched.state)
            .appendQueryParameter("code", "fake-code").build()
        return AuthorizationResponse.Builder(launched).fromUri(uri).build().toIntent().setData(uri)
    }

    private val calendar = CalendarAuthManager(
        context,
        CalendarConfig(clientId = "client-id", redirectUri = "com.spartan:/oauth2redirect"),
        store,
        lazyOf(client),
    )

    /** Whether a browser could hand [uri] to this app. */
    private fun resolves(uri: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        return context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .any { it.activityInfo.enabled && it.activityInfo.exported }
    }

    @Test
    fun browserCallback_onlyResolvesForEnabledProvidersAndExactHosts() {
        assertTrue(resolves("spartan://today"))
        assertTrue(resolves("spartan://connections"))
        assertFalse(resolves("com.spartan.oauth://unknown"))
        assertEquals(BuildConfig.DEBUG && !BuildConfig.USE_MOCK_WHOOP, resolves(WhoopConfig.REDIRECT_URI))
        assertEquals(!BuildConfig.USE_MOCK_CALENDAR && BuildConfig.GOOGLE_OAUTH_CLIENT_ID.isNotBlank(),
            resolves(BuildConfig.GOOGLE_OAUTH_REDIRECT_URI))
    }

    /**
     * Literal callbacks, not BuildConfig mirrors: a release never follows local.properties or the
     * environment, and a debug build exposes only the callback of a provider it opted into. Default
     * debug builds, the variant CI tests, run the same checks.
     */
    @Test
    fun releaseAndDefaultBuilds_resolveNoProviderCallbackButKeepAppLinks() {
        val packages = context.packageManager
        fun component(name: String) =
            packages.getActivityInfo(ComponentName(context.packageName, name), PackageManager.MATCH_DISABLED_COMPONENTS)
        assertTrue(resolves("spartan://today"))
        assertTrue(resolves("spartan://connections"))
        assertFalse(resolves("com.spartan.oauth://unknown"))
        assertFalse(component("com.spartan.data.security.OAuthRedirectActivity").exported)
        assertThrows(PackageManager.NameNotFoundException::class.java) {
            component("net.openid.appauth.RedirectUriReceiverActivity")
        }
        if (!BuildConfig.DEBUG || BuildConfig.USE_MOCK_CALENDAR) {
            assertFalse(resolves("com.spartan.oauth://google"))
            val calendarAlias = component("com.spartan.CalendarRedirect")
            assertFalse(calendarAlias.enabled)
            assertFalse(calendarAlias.exported)
        }
        if (!BuildConfig.DEBUG || BuildConfig.USE_MOCK_WHOOP) {
            assertFalse(resolves(WhoopConfig.REDIRECT_URI))
            assertThrows(PackageManager.NameNotFoundException::class.java) { component("com.spartan.WhoopRedirect") }
        }
    }

    /** Neither WHOOP sign-in nor Health Connect is ever built into a release: it keeps the mock source. */
    @Test
    fun releaseAndDefaultBuilds_bindOnlyTheMockWhoopSource() {
        // Only a debug build may opt in to a live source; that path is covered by the tests above.
        if (BuildConfig.DEBUG && (BuildConfig.USE_HEALTH_CONNECT || AppModule.provideWhoopConfig().isConfigured)) return
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val source = AppModule.provideWhoopClient(
                WhoopAuthManager(context, AppModule.provideWhoopConfig(), store),
                dagger.Lazy { MockWhoopClient() },
                dagger.Lazy<WhoopApi> { throw AssertionError("WHOOP API built in release") },
                dagger.Lazy<HealthConnectSource> { throw AssertionError("Health Connect built in release") },
                db.whoopCycleDao(),
                HealthRepository(db.healthDao(), db),
            )
            assertTrue(source.isMock)
        } finally {
            db.close()
        }
    }

    /** Over a build that saved tokens, an offline build keeps the Keystore store, so the erase reaches them. */
    @Test
    fun releaseAndDefaultBuilds_useTheKeystoreStoreOnlyWhenATokenFileExists() {
        if (!BuildConfig.USE_MOCK_WHOOP || !BuildConfig.USE_MOCK_CALENDAR) return // a live debug build always uses it
        val inMemory = InMemoryTokenStore()
        val encrypted = EncryptedTokenStore(context) // opens the Keystore only when first used
        fun chosen() = AppModule.provideSecureTokenStore(context, dagger.Lazy { inMemory }, dagger.Lazy { encrypted })

        assertSame(inMemory, chosen())
        context.getSharedPreferences("spartan_secure_tokens", Context.MODE_PRIVATE).edit().putString("k", "v").commit()
        assertSame(encrypted, chosen())
    }

    @Test
    fun guardedCallback_onlyForwardsPendingStateAndCodeToAppAuth() = runBlocking {
        checkNotNull(whoop.authorizationIntent())
        val uri = callback().data!!.buildUpon()
            .appendQueryParameter("expires_in", "not a number")
            .appendQueryParameter("extra", "ignored").build()
        val safe = checkNotNull(redirectForAppAuth(uri, whoop, null))
        assertEquals(setOf("state", "code"), safe.queryParameterNames)
        val browser = Intent(Intent.ACTION_VIEW, launched.toUri())
        val start = AuthorizationManagementActivity.createStartForResultIntent(context, launched, browser)
        val redirect = AuthorizationManagementActivity.createResponseHandlingIntent(context, safe)
        // Feed the callback through the installed AppAuth library. Robolectric intercepts the
        // browser launch and the token request is answered by the fixture interceptor.
        val controller = Robolectric.buildActivity(AuthorizationManagementActivity::class.java, start)
            .create().start().resume().pause().newIntent(redirect).resume()
        val result = shadowOf(controller.get())
        assertEquals(android.app.Activity.RESULT_OK, result.resultCode)
        assertEquals(safe, result.resultIntent.data)
        assertTrue(whoop.handleAuthResponse(result.resultIntent).isSuccess)
        assertNull(redirectForAppAuth(uri, whoop, null))
        assertEquals(1, sent.size)
    }

    @Test
    fun guardedCallback_ignoresUnsolicitedAndCrossProviderResults_andAllowsDenial() {
        val google = CalendarConfig("fake", "com.spartan.oauth://google")
        val calendarResult = Uri.parse("com.spartan.oauth://google?state=google-state&code=fake-code")
        assertNull(redirectForAppAuth(calendarResult, whoop, null))
        assertEquals(calendarResult, redirectForAppAuth(calendarResult, whoop, google))
        checkNotNull(whoop.authorizationIntent())
        assertNull(redirectForAppAuth(calendarResult, whoop, google))
        val uri = callback().data!!
        assertNull(redirectForAppAuth(Uri.parse("com.spartan.oauth:invalid"), whoop, null))
        assertNull(redirectForAppAuth(Uri.parse("com.spartan.oauth://whoop?state=wrong&code=fake"), whoop, null))
        listOf("state", "code", "error").forEach {
            assertNull(redirectForAppAuth(uri.buildUpon().appendQueryParameter(it, "other").build(), whoop, null))
        }
        val denial = launched.redirectUri.buildUpon().appendQueryParameter("state", launched.state)
            .appendQueryParameter("error", "access_denied").build()
        assertEquals(denial, redirectForAppAuth(denial, whoop, null))
        whoop.clearLocalSession()
        assertNull(redirectForAppAuth(uri, whoop, google))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun disabledOrIncompleteConfig_blocksConsentAndIgnoresStaleCredentials() = runBlocking {
        store.replaceWhoopSession("old", "refresh")
        listOf(
            WhoopConfig("client-id", "fake-secret"),
            WhoopConfig("client-id", " ", enabled = true),
            WhoopConfig("", "fake-secret", enabled = true),
        ).forEach { config ->
            val auth = WhoopAuthManager(context, config, store, lazyOf(client)) { error("Unexpected launch") }
            assertFalse(auth.isAvailable)
            assertFalse(auth.isConnected())
            assertNull(auth.authorizationIntent())
            assertTrue(auth.refresh().isFailure)
        }
        val disabled = WhoopAuthManager(context, WhoopConfig("", ""), store, lazyOf(client))
        disabled.disconnect()
        assertNull(store.load(WHOOP_ACCESS))
        assertNull(store.load(WHOOP_REFRESH))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun unavailableStorage_staysSignedOutAndAllowsLocalErasure() {
        store.replaceWhoopSession("old", "refresh")
        val unreadable = object : SecureTokenStore by store {
            override fun load(key: String): String? = throw SecurityException()
        }
        val auth = WhoopAuthManager(context, config, unreadable, lazyOf(client))
        assertFalse(auth.isConnected())
        auth.clearLocalSession()
        assertNull(store.load(WHOOP_ACCESS))
        assertNull(store.load(WHOOP_REFRESH))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun whoopAuthorizationRequest_usesPkceS256AndLeastPrivilegeScopes() {
        checkNotNull(whoop.authorizationIntent())
        val request = launched
        assertEquals(
            setOf("read:recovery", "read:sleep", "read:cycles", "read:profile", "offline"),
            request.scopeSet,
        )
        assertEquals("com.spartan.oauth://whoop", request.redirectUri.toString())
        assertPkceS256(request)
    }

    @Test
    fun signIn_exchangesOnceWithOriginalVerifierAndPublishesState() = runBlocking {
        assertFalse(whoop.connected.value)
        checkNotNull(whoop.authorizationIntent())
        assertTrue(whoop.connecting.value)
        assertNull(whoop.authorizationIntent())
        val result = callback()
        assertTrue(whoop.handleAuthResponse(result).isSuccess)
        assertTrue(whoop.handleAuthResponse(result).isFailure)
        assertFalse(whoop.connecting.value)
        assertTrue(whoop.connected.value)
        assertEquals("new", store.load(WHOOP_ACCESS))
        assertEquals("rotated", store.load(WHOOP_REFRESH))
        assertNull(whoop.authorizationIntent())
        val exchange = sent.single()
        assertEquals("POST", exchange.method)
        assertEquals(WhoopConfig.TOKEN_URL, exchange.url.toString())
        assertTrue(exchange.bodyText().contains("code_verifier=" + launched.codeVerifier))
        assertTrue(exchange.bodyText().contains("client_secret=fake-secret"))
        assertTrue(exchange.bodyText().contains("code=fake-code"))
    }

    @Test
    fun explicitPartialGrantsNeverBecomeALiveSession() = runBlocking {
        for (missing in WhoopConfig.DEFAULT_SCOPES) {
            checkNotNull(whoop.authorizationIntent())
            val remaining = WhoopConfig.DEFAULT_SCOPES.filterNot { it == missing }.joinToString(" ")
            body = """{"token_type":"Bearer","access_token":"new","refresh_token":"rotated","scope":"$remaining"}"""
            assertTrue("missing $missing", whoop.handleAuthResponse(callback()).isFailure)
            assertFalse(whoop.connected.value)
            assertNull(store.load(WHOOP_ACCESS))
            assertNull(store.load(WHOOP_REFRESH))
        }
    }

    @Test
    fun browserUnavailableOrCancelled_doesNotLeaveBusyStateOrRetry() = runBlocking {
        val unavailable = WhoopAuthManager(context, config, store, lazyOf(client)) {
            throw android.content.ActivityNotFoundException()
        }
        assertNull(unavailable.authorizationIntent())
        assertFalse(unavailable.connecting.value)
        checkNotNull(whoop.authorizationIntent())
        val result = callback()
        whoop.cancelAuthorization()
        assertFalse(whoop.connecting.value)
        assertTrue(whoop.handleAuthResponse(result).isFailure)
        checkNotNull(whoop.authorizationIntent())
        assertTrue(whoop.handleAuthResponse(null).isFailure)
        assertFalse(whoop.connecting.value)
        assertFalse(whoop.isConnected())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun wrongCallbackHostStateOrCode_deniedOrUnsolicitedResponse_neverExchanges() = runBlocking {
        checkNotNull(whoop.authorizationIntent())
        val old = callback()
        whoop.clearLocalSession()
        val restarted = WhoopAuthManager(context, config, store, lazyOf(client))
        assertTrue(restarted.handleAuthResponse(old).isFailure)
        checkNotNull(whoop.authorizationIntent())
        assertTrue(whoop.handleAuthResponse(old).isFailure)
        listOf("com.spartan.oauth://google", "com.spartan.oauth://whoop/other").forEach { target ->
            checkNotNull(whoop.authorizationIntent())
            val result = callback()
            result.data = android.net.Uri.parse(target + "?" + result.data!!.encodedQuery)
            assertTrue(whoop.handleAuthResponse(result).isFailure)
        }
        listOf("error", "state", "code").forEach { key ->
            checkNotNull(whoop.authorizationIntent())
            val result = callback()
            result.data = result.data!!.buildUpon().appendQueryParameter(key, "other").build()
            assertTrue(whoop.handleAuthResponse(result).isFailure)
        }
        assertFalse(whoop.connecting.value)
        assertFalse(whoop.isConnected())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun cancelDisconnectAndErasure_duringExchange_discardLateResponses() = runBlocking {
        listOf(whoop::cancelAuthorization, whoop::disconnect, whoop::clearLocalSession).forEach { clear ->
            checkNotNull(whoop.authorizationIntent())
            beforeResponse = clear
            assertTrue(whoop.handleAuthResponse(callback()).isFailure)
            assertFalse(whoop.connected.value)
            assertFalse(whoop.connecting.value)
            assertNull(store.load(WHOOP_ACCESS))
            assertNull(store.load(WHOOP_REFRESH))
        }
        assertEquals(3, sent.size)
        assertTrue(sent.all { it.method == "POST" })
    }

    @Test
    fun erasureDuringRefresh_neverRestoresTokensOrSendsRevoke() = runBlocking {
        store.replaceWhoopSession("old", "refresh")
        store.save(GOOGLE_ACCESS, "other")
        beforeResponse = whoop::clearLocalSession
        assertTrue(whoop.refresh().isFailure)
        assertFalse(whoop.isConnected())
        assertNull(store.load(WHOOP_ACCESS))
        assertNull(store.load(WHOOP_REFRESH))
        assertEquals("other", store.load(GOOGLE_ACCESS))
        assertEquals("POST", sent.single().method)
    }

    @Test
    fun refresh_rotatesTokens_preservesOmittedRefresh_andOnlyDropsCurrentRejectedBearer() = runBlocking {
        store.replaceWhoopSession("old", "refresh")
        assertTrue(whoop.refresh().isSuccess)
        assertTrue(sent.single().bodyText().contains("refresh_token=refresh"))
        assertEquals("new", store.load(WHOOP_ACCESS))
        assertEquals("rotated", store.load(WHOOP_REFRESH))
        body = """{"token_type":"Bearer","access_token":"latest"}"""
        assertTrue(whoop.refresh().isSuccess)
        assertEquals("latest", store.load(WHOOP_ACCESS))
        assertEquals("rotated", store.load(WHOOP_REFRESH))
        whoop.rejectAccessToken("old")
        assertTrue(whoop.connected.value)
        whoop.rejectAccessToken("latest")
        assertFalse(whoop.connected.value)
        assertNull(store.load(WHOOP_ACCESS))
        assertNull(store.load(WHOOP_REFRESH))
    }

    @Test
    fun refresh_onlyInvalidGrantClearsSession_transientErrorsDoNot() = runBlocking {
        store.replaceWhoopSession("old", "refresh")
        failure = IOException("private provider detail")
        val failureResult = whoop.refresh()
        assertTrue(failureResult.isFailure)
        assertFalse(failureResult.exceptionOrNull().toString().contains("private provider detail"))
        failure = null
        status = 503
        body = """{"error":"invalid_grant"}"""
        assertTrue(whoop.refresh().isFailure)
        assertTrue(whoop.connected.value)
        assertEquals("old", store.load(WHOOP_ACCESS))
        assertEquals("refresh", store.load(WHOOP_REFRESH))
        status = 400
        assertTrue(whoop.refresh().isFailure)
        assertFalse(whoop.connected.value)
        assertNull(store.load(WHOOP_ACCESS))
        assertNull(store.load(WHOOP_REFRESH))
        assertTrue(whoop.refresh().isFailure)
        assertEquals(3, sent.size)
    }

    @Test
    fun malformedAndIncompleteTokenResponses_neverConnect() = runBlocking {
        listOf(
            "not json", "{}",
            """{"token_type":"Bearer","access_token":"only"}""",
            """{"token_type":"Bearer","access_token":null,"refresh_token":"r"}""",
            """{"token_type":"Bearer","access_token":"invalid token","refresh_token":"r"}""",
            """{"token_type":"Other","access_token":"a","refresh_token":"r"}""",
        ).forEach {
            body = it
            checkNotNull(whoop.authorizationIntent())
            assertTrue(whoop.handleAuthResponse(callback()).isFailure)
            assertFalse(whoop.connected.value)
            assertFalse(whoop.connecting.value)
            assertNull(store.load(WHOOP_ACCESS))
        }
    }

    @Test
    fun calendarAuthorizationRequest_asksForWriteScopeOnlyWhenOptedIn() {
        val readOnly = calendar.authorizationRequest()
        assertEquals(setOf(CalendarConfig.FREEBUSY_SCOPE), readOnly.scopeSet)
        assertEquals(
            setOf(CalendarConfig.FREEBUSY_SCOPE, CalendarConfig.EVENTS_SCOPE),
            calendar.authorizationRequest(includeWriteScope = true).scopeSet,
        )
        assertEquals("com.spartan:/oauth2redirect", readOnly.redirectUri.toString())
        assertPkceS256(readOnly)
    }

    @Test
    fun whoopDisconnect_clearsTokensThenRevokesWithBearerHeader() {
        store.save(WHOOP_ACCESS, "acc")
        store.save(WHOOP_REFRESH, "ref")

        whoop.disconnect()
        // Cleared synchronously: the local clear never waits on the network.
        assertNull(store.load(WHOOP_ACCESS))
        assertNull(store.load(WHOOP_REFRESH))

        awaitRevokes()
        val revoke = sent.single()
        assertEquals("DELETE", revoke.method)
        assertEquals("https://api.prod.whoop.com/developer/v2/user/access", revoke.url.toString())
        assertEquals("Bearer acc", revoke.header("Authorization"))
        assertEquals(listOf(true), sentInBackgroundAfterClear)
    }

    @Test
    fun calendarDisconnect_clearsTokensThenRevokesRefreshTokenInFormBody() {
        store.save(GOOGLE_ACCESS, "acc")
        store.save(GOOGLE_REFRESH, "ref")

        calendar.disconnect()
        assertNull(store.load(GOOGLE_ACCESS))
        assertNull(store.load(GOOGLE_REFRESH))

        awaitRevokes()
        val revoke = sent.single()
        assertEquals("POST", revoke.method)
        assertEquals(CalendarConfig.REVOKE_URL, revoke.url.toString()) // token is not in the URL
        assertEquals("application/x-www-form-urlencoded", revoke.body?.contentType().toString())
        assertEquals("token=ref", revoke.bodyText())
        assertEquals(listOf(true), sentInBackgroundAfterClear)
    }

    @Test
    fun calendarDisconnect_fallsBackToAccessTokenWithoutRefreshToken() {
        store.save(GOOGLE_ACCESS, "acc")
        calendar.disconnect()
        awaitRevokes()
        assertEquals("token=acc", sent.single().bodyText())
    }

    @Test
    fun disconnect_withNoStoredToken_sendsNothing() {
        whoop.disconnect()
        calendar.disconnect()
        awaitRevokes()
        assertTrue(sent.isEmpty())
    }

    @Test
    fun failedRevoke_isSwallowedAndTokensStayCleared() {
        failure = InterruptedIOException("timeout")
        store.save(WHOOP_ACCESS, "acc")
        store.save(GOOGLE_REFRESH, "ref")

        whoop.disconnect()
        calendar.disconnect()
        awaitRevokes()

        assertEquals(2, sent.size)
        assertNull(store.load(WHOOP_ACCESS))
        assertNull(store.load(GOOGLE_REFRESH))
    }

    @Test
    fun refresh_withoutRefreshToken_failsImmediately() = runBlocking {
        store.save(WHOOP_ACCESS, "acc")
        store.save(GOOGLE_ACCESS, "acc")
        assertTrue(whoop.refresh().isFailure)
        assertTrue(calendar.refresh().isFailure)
    }

    /** Lets any background revoke call finish before asserting on it. */
    private fun awaitRevokes() {
        client.dispatcher.executorService.shutdown()
        client.dispatcher.executorService.awaitTermination(5, TimeUnit.SECONDS)
    }

    private fun Request.bodyText() = Buffer().also { body!!.writeTo(it) }.readUtf8()

    private fun assertPkceS256(request: AuthorizationRequest) {
        assertEquals("S256", request.codeVerifierChallengeMethod)
        val sha256 = MessageDigest.getInstance("SHA-256").digest(request.codeVerifier!!.toByteArray())
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(sha256), request.codeVerifierChallenge)
    }
}
