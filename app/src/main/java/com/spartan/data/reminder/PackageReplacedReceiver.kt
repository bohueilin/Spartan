package com.spartan.data.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import com.spartan.data.local.PreferencesStore
import com.spartan.diagnostics.DebugLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Re-arms scheduling after an app update. WorkManager persists its own jobs across reboot, but a
 * package replace is the moment to re-assert the periodic refresh and rebuild today's reminders
 * (see docs/Spartan_Enhancements.md §2 — reboot re-arm is WorkManager-native; update re-arm is ours).
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val application = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (!PreferencesStore(application).onboardingComplete.first()) return@launch
                val workManager = WorkManager.getInstance(application)
                DailyPlanRefreshWorker.schedule(workManager)
                EveningNudgeWorker.schedule(workManager)
                DailyPlanRefreshWorker.refreshNow(workManager)
            } catch (_: IOException) {
                DebugLog.log("receiver", "preferences unavailable, deferring until next open")
            } finally {
                pending.finish()
            }
        }
    }
}
