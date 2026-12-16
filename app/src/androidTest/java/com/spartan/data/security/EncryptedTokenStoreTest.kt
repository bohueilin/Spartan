package com.spartan.data.security

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spartan.data.calendar.CalendarAuthManager
import com.spartan.data.calendar.CalendarConfig
import com.spartan.data.whoop.WhoopAuthManager
import com.spartan.data.whoop.WhoopConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Needs the real Android Keystore, which Robolectric lacks, so this runs on a device/emulator. */
@RunWith(AndroidJUnit4::class)
class EncryptedTokenStoreTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = EncryptedTokenStore(context)

    @Test
    fun saveLoadClearAndClearAll_andNothingIsPlaintextOnDisk() {
        store.save(SecureTokenStore.WHOOP_ACCESS, "plaintext-whoop-token")
        store.save(SecureTokenStore.GOOGLE_REFRESH, "plaintext-google-token")
        assertEquals("plaintext-whoop-token", store.load(SecureTokenStore.WHOOP_ACCESS))
        val raw = context.getSharedPreferences("spartan_secure_tokens", Context.MODE_PRIVATE).all
        assertTrue(raw.values.none { it.toString().contains("plaintext") })

        store.clear(SecureTokenStore.WHOOP_ACCESS)
        assertNull(store.load(SecureTokenStore.WHOOP_ACCESS))
        assertEquals("plaintext-google-token", store.load(SecureTokenStore.GOOGLE_REFRESH))

        store.clearAll()
        assertNull(store.load(SecureTokenStore.GOOGLE_REFRESH))
    }

    /** Delete local data clears each provider this way; this store has its own WHOOP erase. */
    @Test
    fun clearingBothProviders_removesTheirTokens() {
        // Every key constant the store defines, so a constant added later is checked on this store too.
        val keys = SecureTokenStore::class.java.fields
            .filter { it.type == String::class.java }
            .map { it.get(null) as String }
        val known = listOf(
            SecureTokenStore.WHOOP_ACCESS, SecureTokenStore.WHOOP_REFRESH,
            SecureTokenStore.GOOGLE_ACCESS, SecureTokenStore.GOOGLE_REFRESH,
        )
        assertTrue("the field scan missed a key", keys.containsAll(known))
        keys.forEach { store.save(it, "synthetic-token") }

        WhoopAuthManager(context, WhoopConfig("client-id", "fake-secret"), store).clearLocalSession()
        CalendarAuthManager(context, CalendarConfig("client-id", "com.spartan:/oauth2redirect"), store).clearLocalSession()

        keys.forEach { assertNull(it, store.load(it)) }
    }
}
