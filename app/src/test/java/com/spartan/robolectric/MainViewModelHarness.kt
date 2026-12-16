package com.spartan.robolectric

import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.spartan.data.calendar.AvailabilityService
import com.spartan.data.calendar.CalendarAuthManager
import com.spartan.data.calendar.CalendarConfig
import com.spartan.data.calendar.StubCalendarClient
import com.spartan.data.local.AppDatabase
import com.spartan.data.local.PreferencesStore
import com.spartan.data.reminder.ReminderScheduler
import com.spartan.data.repository.HealthRepository
import com.spartan.data.security.InMemoryTokenStore
import com.spartan.data.whoop.LocalFirstWhoopClient
import com.spartan.data.whoop.MockWhoopClient
import com.spartan.data.whoop.WhoopAuthManager
import com.spartan.data.whoop.WhoopConfig
import com.spartan.data.whoop.csv.WhoopCsvImporter
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.InsightEngine
import com.spartan.domain.engine.MetricEngine
import com.spartan.domain.engine.PlanEngine
import com.spartan.domain.engine.ReminderEngine
import com.spartan.domain.engine.ReviewEngine
import com.spartan.domain.usecase.DailyPlanSync
import com.spartan.ui.screens.LocalAccess
import com.spartan.ui.screens.MainViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf

/**
 * [MainViewModel] with the real repository, daily sync and engines (WHOOP mocked, calendar
 * stubbed, sign-in off) on an in-memory database, for Robolectric tests. One per test: call
 * [setUp] from @Before and [tearDown] from @After.
 */
internal class MainViewModelHarness {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val preferences = PreferencesStore(context)
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val stores = mutableListOf<ViewModelStore>()

    /** The repository of the latest [start]. */
    lateinit var repository: HealthRepository
        private set

    /** The token store of the latest [start]: in memory, as in a build with sign-in off. */
    lateinit var tokens: InMemoryTokenStore
        private set

    fun setUp() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor { it.run() }.build())
        preferences.clear()
    }

    fun tearDown() {
        stores.forEach { it.clear() } // cancels the view model's endless midnight ticker first
        WorkManagerTestInitHelper.closeWorkDatabase()
        db.close()
    }

    fun start(): MainViewModel {
        repository = HealthRepository(db.healthDao(), db)
        tokens = InMemoryTokenStore()
        val sync = DailyPlanSync(
            repository, LocalFirstWhoopClient(MockWhoopClient(), db.whoopCycleDao()), CoachingEngine(), preferences, context,
        )
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(
                repository, preferences, MetricEngine(), InsightEngine(), PlanEngine(), ReviewEngine(),
                ReminderScheduler(context, WorkManager.getInstance(context), ReminderEngine()), sync,
                StubCalendarClient(), AvailabilityService(),
                WhoopAuthManager(context, WhoopConfig("", "", enabled = false), tokens),
                CalendarAuthManager(context, CalendarConfig("", ""), tokens),
                WhoopCsvImporter(context, repository), db.whoopCycleDao(), context,
            ) as T
        }
        val store = ViewModelStore().also { stores += it }
        val vm = ViewModelProvider(store, factory)[MainViewModel::class.java]
        settle(vm, "local data to open") { vm.localAccess.value == LocalAccess.READY }
        return vm
    }

    /**
     * As after process death: the old view model's work is cancelled before a new one opens. The
     * repository, sync and view model are rebuilt on the same in-memory database. The DataStore is a
     * process-wide singleton, so preferences are not reloaded from disk.
     */
    fun restart(): MainViewModel {
        stores.forEach { it.clear() }
        return start()
    }

    /**
     * viewModelScope resumes on the paused main looper, so idle it until [done] holds and no
     * tracked view-model job (refresh, source change, import, photo) is still running.
     */
    fun settle(vm: MainViewModel, what: String, done: suspend () -> Boolean) {
        val looper = shadowOf(Looper.getMainLooper())
        val deadline = System.nanoTime() + 30_000_000_000
        while (true) {
            looper.idle()
            if (runBlocking { done() } && vm.jobsIdle() && looper.isIdle) return
            check(System.nanoTime() < deadline) { "Timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    private fun MainViewModel.jobsIdle() = listOf("refreshJob", "authJob", "importJob", "profilePhotoJob").none { name ->
        val job = MainViewModel::class.java.getDeclaredField(name).apply { isAccessible = true }.get(this) as Job?
        job?.isCompleted == false
    }
}
