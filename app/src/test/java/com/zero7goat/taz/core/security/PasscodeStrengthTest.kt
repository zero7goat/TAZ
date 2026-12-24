package com.zero7goat.taz.core.security

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.zero7goat.taz.core.settings.SettingsDataStore
import com.zero7goat.taz.core.settings.SettingsRepository
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A passcode saved by an older TAZ gets today's strength when it is typed, and stays the same passcode. */
class PasscodeStrengthTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun tearDown() = scope.cancel()

    private fun data(name: String) = PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("$name.preferences_pb") }

    @Test fun oldPasscodesAreStrengthenedOnce() = runBlocking {
        val key = SecretKeySpec(ByteArray(32) { 5 }, "AES")
        val store = PasscodeStore(data("lock"), AesGcmFieldCipher({ key }))
        val lock = AppLockManager(store, SettingsRepository(SettingsDataStore(data("settings"))), scope, { 0L }, { 1_000L })
        suspend fun rounds() = (store.load() as PasscodeStore.Loaded.Present).iterations
        suspend fun duressRounds() = (store.loadDuress() as PasscodeStore.Loaded.Present).iterations
        fun old(passcode: String) = PasscodeHasher.newSalt().let { it to PasscodeHasher.hash(passcode.toCharArray(), it, 200_000) }

        old("2468").let { (salt, hash) -> store.save(salt, 200_000, hash) }
        old("1357").let { (salt, hash) -> store.saveDuress(salt, 200_000, hash) }
        store.addFailedUnlock(500L)

        assertTrue(lock.verify("9999".toCharArray()) is UnlockResult.Wrong)
        assertEquals("a wrong passcode changes nothing", 200_000, rounds())

        assertEquals(UnlockResult.Success, lock.verify("2468".toCharArray()))
        assertEquals(600_000, rounds())
        assertEquals("the log of wrong passcodes is kept", listOf(500L), store.readFailedUnlocks())
        assertEquals(UnlockResult.Success, lock.verify("2468".toCharArray()))
        assertTrue(lock.verify("2469".toCharArray()) is UnlockResult.Wrong)

        assertEquals(200_000, duressRounds())
        assertEquals(UnlockResult.Decoy, lock.verify("1357".toCharArray()))
        assertEquals(600_000, duressRounds())
        assertEquals(UnlockResult.Decoy, lock.verify("1357".toCharArray()))
    }
}
