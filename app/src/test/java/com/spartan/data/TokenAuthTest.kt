package com.spartan.data

import com.spartan.BuildConfig
import com.spartan.data.calendar.GoogleCalendarApi
import com.spartan.data.calendar.StubCalendarClient
import com.spartan.data.security.InMemoryTokenStore
import com.spartan.data.security.SecureTokenStore.Companion.GOOGLE_ACCESS
import com.spartan.data.security.SecureTokenStore.Companion.WHOOP_ACCESS
import com.spartan.data.security.SecureTokenStore.Companion.WHOOP_REFRESH
import com.spartan.di.AppModule
import com.spartan.di.NetworkModule
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Token storage plus the bearer/401-refresh plumbing every real API call goes through. */
class TokenAuthTest {

    private val store = InMemoryTokenStore()
    private var refreshCalls = 0
    private val rejected = mutableListOf<String>()

    @Test
    fun releaseAndMockBuilds_excludeWhoopCredentialsAndCannotEnableOAuth() {
        val config = AppModule.provideWhoopConfig()
        if (!BuildConfig.DEBUG || BuildConfig.USE_MOCK_WHOOP || BuildConfig.USE_HEALTH_CONNECT) {
            assertTrue(BuildConfig.USE_MOCK_WHOOP)
            assertTrue(BuildConfig.WHOOP_CLIENT_SECRET.isEmpty())
            assertTrue(BuildConfig.WHOOP_CLIENT_ID.isEmpty())
            assertFalse(config.isConfigured)
        } else {
            assertTrue(config.isConfigured)
        }
    }

    /**
     * Literal values, not BuildConfig mirrors: a release must not follow local.properties or the environment.
     * String checks never print the compiled value, so a broken pin cannot copy a credential into test reports.
     */
    @Test
    fun releaseBuild_keepsProvidersOffWhateverTheLocalConfiguration() {
        val calendar = AppModule.provideCalendarConfig()
        if (!BuildConfig.DEBUG) {
            assertTrue(BuildConfig.USE_MOCK_WHOOP)
            assertTrue(BuildConfig.USE_MOCK_CALENDAR)
            assertFalse(BuildConfig.USE_HEALTH_CONNECT)
            assertTrue("release WHOOP client ID must be blank", BuildConfig.WHOOP_CLIENT_ID.isEmpty())
            assertTrue("release WHOOP client secret must be blank", BuildConfig.WHOOP_CLIENT_SECRET.isEmpty())
            assertTrue("release Google client ID must be blank", BuildConfig.GOOGLE_OAUTH_CLIENT_ID.isEmpty())
            assertTrue("release Google redirect must be blank", BuildConfig.GOOGLE_OAUTH_REDIRECT_URI.isEmpty())
            assertFalse(AppModule.provideWhoopConfig().isConfigured)
            assertFalse(calendar.isConfigured)
            val client = AppModule.provideCalendarClient(
                calendar,
                dagger.Lazy { StubCalendarClient() },
                dagger.Lazy<GoogleCalendarApi> { throw AssertionError("live Calendar API built in release") },
            )
            assertTrue(client.isStub)
        } else {
            // A debug opt-in is all or nothing: no live Calendar copy over the stub client, and
            // Health Connect never runs beside WHOOP sign-in.
            assertEquals(!BuildConfig.USE_MOCK_CALENDAR, calendar.isConfigured)
            // The build script, not only AppModule, keeps personal WHOOP out of a Health Connect build.
            if (BuildConfig.USE_HEALTH_CONNECT) {
                assertTrue("a Health Connect build must keep mock WHOOP", BuildConfig.USE_MOCK_WHOOP)
                assertTrue("a Health Connect build must not carry a WHOOP secret", BuildConfig.WHOOP_CLIENT_SECRET.isEmpty())
            }
        }
    }

    @Test
    fun inMemoryStore_roundTripsAndClears() {
        store.save(WHOOP_ACCESS, "a")
        store.save(WHOOP_REFRESH, "r")
        store.save(GOOGLE_ACCESS, "g")
        assertEquals("a", store.load(WHOOP_ACCESS))

        store.clear(WHOOP_ACCESS)
        assertNull(store.load(WHOOP_ACCESS))
        assertEquals("r", store.load(WHOOP_REFRESH))

        store.clearAll()
        assertNull(store.load(WHOOP_REFRESH))
        assertNull(store.load(GOOGLE_ACCESS))
    }

    @Test
    fun bearerInterceptor_blocksSignedOutRequests() {
        val seen = mutableListOf<Request>()
        // The second interceptor answers in place of the server, so no network is touched.
        val client = OkHttpClient.Builder()
            .addInterceptor(NetworkModule.bearerInterceptor { store.load(WHOOP_ACCESS) })
            .addInterceptor { chain ->
                seen += chain.request()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("".toResponseBody()).build()
            }
            .build()
        val call = { client.newCall(Request.Builder().url(URL).build()).execute().close() }

        assertThrows(IOException::class.java) { call() }
        store.save(WHOOP_ACCESS, " ")
        assertThrows(IOException::class.java) { call() }
        store.save(WHOOP_ACCESS, "t1")
        call()

        assertEquals("Bearer t1", seen.single().header("Authorization"))
    }

    @Test
    fun authenticator_doesNotRefreshAfterDisconnect() {
        assertNull(authenticator { true }.authenticate(null, unauthorized("old")))
        assertEquals(0, refreshCalls)
    }

    @Test
    fun authenticator_refreshesOnceAndRetriesWithNewBearer() {
        store.save(WHOOP_ACCESS, "old")
        val retry = authenticator { store.save(WHOOP_ACCESS, "new"); true }.authenticate(null, unauthorized("old"))
        assertEquals("Bearer new", retry?.header("Authorization"))
        assertEquals(1, refreshCalls)
    }

    @Test
    fun authenticator_givesUpWhenRefreshFails() {
        store.save(WHOOP_ACCESS, "old")
        assertNull(authenticator { false }.authenticate(null, unauthorized("old")))
        assertEquals(1, refreshCalls)
    }

    @Test
    fun authenticator_givesUpOnSecond401WithoutRefreshing() {
        store.save(WHOOP_ACCESS, "new")
        val second = unauthorized("new", prior = unauthorized("old"))
        assertNull(authenticator { true }.authenticate(null, second))
        assertEquals(listOf("new"), rejected)
        assertEquals(0, refreshCalls)
    }

    @Test
    fun authenticator_skipsRedundantRefreshWhenTokenAlreadyChanged() {
        store.save(WHOOP_ACCESS, "fresh") // another caller refreshed while this request was in flight
        val retry = authenticator { true }.authenticate(null, unauthorized("stale"))
        assertEquals("Bearer fresh", retry?.header("Authorization"))
        assertEquals(0, refreshCalls)
    }

    private fun authenticator(refresh: () -> Boolean) =
        NetworkModule.refreshAuthenticator({ store.load(WHOOP_ACCESS) }, Any(), rejected::add) { refreshCalls++; refresh() }

    private fun unauthorized(bearer: String, prior: Response? = null): Response =
        Response.Builder()
            .request(Request.Builder().url(URL).header("Authorization", "Bearer $bearer").build())
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .priorResponse(prior)
            .build()

    private companion object {
        const val URL = "https://api.example.test/v2/cycle"
    }
}
