package com.spartan.di

import com.spartan.data.calendar.CalendarAuthManager
import com.spartan.data.calendar.GoogleCalendarApi
import com.spartan.data.security.SecureTokenStore
import com.spartan.data.whoop.WhoopApi
import com.spartan.data.whoop.WhoopAuthManager
import com.spartan.data.whoop.WhoopConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.Route
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import javax.inject.Singleton

/**
 * Networking for the Phase-2 real integrations. These bindings are only exercised when a real
 * client is bound: a debug build with `USE_MOCK_* = false` and credentials. Release builds pin the
 * mock and stub clients and blank credentials (app/build.gradle.kts). Each request carries a bearer token
 * read from [SecureTokenStore]; on a 401 the [Authenticator] transparently refreshes the token once
 * and retries. Tokens never appear in URLs, logs, or request bodies.
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    // Single-flight guards: concurrent 401s refresh once, not N times (one lock per provider).
    private val whoopRefreshLock = Any()
    private val googleRefreshLock = Any()

    @Provides
    @Singleton
    fun provideWhoopApi(
        json: Json,
        authManager: WhoopAuthManager,
    ): WhoopApi {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor(bearerInterceptor(authManager::accessToken))
            .authenticator(refreshAuthenticator(authManager::accessToken, whoopRefreshLock, authManager::rejectAccessToken) {
                runBlocking { authManager.refresh() }.isSuccess
            })
            .build()
        return Retrofit.Builder()
            .baseUrl(WhoopConfig.API_BASE_URL)
            .client(client)
            .addConverterFactory(json.asConverterFactory(JSON_MEDIA))
            .build()
            .create(WhoopApi::class.java)
    }

    @Provides
    @Singleton
    fun provideGoogleCalendarApi(
        json: Json,
        authManager: CalendarAuthManager,
    ): GoogleCalendarApi {
        val client = OkHttpClient.Builder()
            .addInterceptor(bearerInterceptor(authManager::accessToken))
            .authenticator(refreshAuthenticator(authManager::accessToken, googleRefreshLock) {
                runBlocking { authManager.refresh() }.isSuccess
            })
            .build()
        return Retrofit.Builder()
            .baseUrl("https://www.googleapis.com/calendar/v3/")
            .client(client)
            .addConverterFactory(json.asConverterFactory(JSON_MEDIA))
            .build()
            .create(GoogleCalendarApi::class.java)
    }

    // Check again on the network thread. Consent may have been withdrawn after fetch began.
    internal fun bearerInterceptor(accessToken: () -> String?) = Interceptor { chain ->
        val token = accessToken()?.takeIf { it.isNotBlank() } ?: throw IOException("Signed out")
        chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer $token").build())
    }

    /**
     * On a 401, refresh the token once and retry with the new bearer. Gives up after a single
     * attempt (avoids infinite loops if refresh yields a token the server still rejects).
     * Single-flight: refresh runs under [lock]; if another request already refreshed while we
     * waited (token changed under us), we skip the redundant refresh and just retry.
     */
    internal fun refreshAuthenticator(
        accessToken: () -> String?,
        lock: Any,
        rejected: (String) -> Unit = {},
        refresh: () -> Boolean,
    ) = Authenticator { _: Route?, response: Response ->
        val failedToken = response.request.header("Authorization")?.removePrefix("Bearer ")
            ?: return@Authenticator null
        if (response.priorResponse?.code == 401) {
            rejected(failedToken)
            return@Authenticator null
        }
        val token = synchronized(lock) {
            val current = accessToken()?.takeIf { it.isNotBlank() } ?: return@Authenticator null
            if (current != failedToken) current // another caller already refreshed
            else if (refresh()) accessToken() else null
        }
        if (token.isNullOrBlank()) return@Authenticator null
        response.request.newBuilder().header("Authorization", "Bearer $token").build()
    }

    private val JSON_MEDIA = "application/json".toMediaType()
}
