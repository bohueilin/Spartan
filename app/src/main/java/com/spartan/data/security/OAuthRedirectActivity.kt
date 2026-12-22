package com.spartan.data.security

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.spartan.BuildConfig
import com.spartan.data.calendar.CalendarConfig
import com.spartan.data.whoop.WhoopAuthManager
import com.spartan.data.whoop.WhoopConfig
import dagger.hilt.android.AndroidEntryPoint
import net.openid.appauth.AuthorizationManagementActivity
import javax.inject.Inject

/**
 * AppAuth parses redirect parameters before delivering the activity result. Route only validated
 * authorization-code responses to its private management activity, without any external extras.
 */
@AndroidEntryPoint
class OAuthRedirectActivity : ComponentActivity() {
    @Inject lateinit var whoop: WhoopAuthManager
    @Inject lateinit var calendar: CalendarConfig

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if (intent.action != Intent.ACTION_VIEW) return
            val redirect = redirectForAppAuth(
                intent.data ?: return, whoop, calendar.takeUnless { BuildConfig.USE_MOCK_CALENDAR },
            ) ?: return
            startActivity(AuthorizationManagementActivity.createResponseHandlingIntent(this, redirect))
        } finally {
            finish()
        }
    }
}

/** Ignore unsolicited or stale WHOOP responses, including callbacks after process loss. */
internal fun redirectForAppAuth(uri: Uri, whoop: WhoopAuthManager, calendar: CalendarConfig?): Uri? {
    if (!uri.isHierarchical) return null
    val target = uri.buildUpon().clearQuery().build()
    val state = uri.getQueryParameters("state").singleOrNull()?.takeIf { it.isNotBlank() } ?: return null
    if (target.toString() == WhoopConfig.REDIRECT_URI) {
        if (state != whoop.pendingAuthorizationState()) return null
    } else {
        // AppAuth verifies Calendar's own request state. An unrelated redirect cannot
        // interrupt an active WHOOP sign-in, even with both integrations configured.
        if (whoop.connecting.value || calendar?.isConfigured != true || target.toString() != calendar.redirectUri) {
            return null
        }
    }
    val codes = uri.getQueryParameters("code")
    val errors = uri.getQueryParameters("error")
    val clean = target.buildUpon().appendQueryParameter("state", state)
    return when {
        errors.isEmpty() && codes.singleOrNull()?.isNotBlank() == true ->
            clean.appendQueryParameter("code", codes.single()).build()
        codes.isEmpty() && errors.singleOrNull()?.isNotBlank() == true ->
            clean.appendQueryParameter("error", "access_denied").build()
        else -> null
    }
}
