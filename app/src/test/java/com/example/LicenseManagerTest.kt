package com.example

import com.example.licensing.CachedLicenseRecord
import com.example.licensing.DeviceIdentityProvider
import com.example.licensing.DeviceIdentityResult
import com.example.licensing.IntegrityStatus
import com.example.licensing.IntegrityVerifier
import com.example.licensing.LicenseApiClient
import com.example.licensing.LicenseApiResponse
import com.example.licensing.LicenseClock
import com.example.licensing.LicenseGateState
import com.example.licensing.LicenseManager
import com.example.licensing.LicenseStorage
import com.example.licensing.NetworkAvailabilityProvider
import com.example.licensing.PassThroughIntegrityVerifier
import com.example.licensing.SecretCipher
import com.example.licensing.VexronLicenseMessages
import com.example.licensing.sha256Hex
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

private class FakeXorCipher : SecretCipher {
    override fun encrypt(plaintext: String): String {
        val obf = plaintext.toByteArray(Charsets.UTF_8).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        return "enc:" + Base64.getEncoder().encodeToString(obf)
    }

    override fun decrypt(ciphertext: String): String? {
        if (!ciphertext.startsWith("enc:")) return null
        val raw = Base64.getDecoder().decode(ciphertext.removePrefix("enc:"))
        val plain = raw.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        return String(plain, Charsets.UTF_8)
    }
}

private class InMemoryEncryptedLicenseStorage(
    private val cipher: SecretCipher = FakeXorCipher()
) : LicenseStorage {
    var rawEncryptedKey: String? = null
    private var storedMeta: CachedLicenseRecord? = null
    var lastExpired: Long? = null

    override fun readActive(): CachedLicenseRecord? {
        val enc = rawEncryptedKey ?: return null
        val decrypted = cipher.decrypt(enc) ?: return null
        return storedMeta?.copy(key = decrypted)
    }

    override fun writeActive(record: CachedLicenseRecord) {
        rawEncryptedKey = cipher.encrypt(record.key)
        storedMeta = record.copy(key = "")
        lastExpired = null
    }

    override fun clearActive(expiredAtSec: Long?) {
        rawEncryptedKey = null
        storedMeta = null
        if (expiredAtSec != null) {
            lastExpired = expiredAtSec
        }
    }

    override fun readLastExpiredAt(): Long? = lastExpired
}

private class MutableClock(
    var wallSec: Long = 1_700_000_000L,
    var elapsedMs: Long = 10_000L
) : LicenseClock {
    override fun wallTimeSeconds(): Long = wallSec
    override fun elapsedRealtimeMillis(): Long = elapsedMs
}

private class StaticDeviceIdentityProvider(
    var result: DeviceIdentityResult
) : DeviceIdentityProvider {
    override fun getDeviceIdentity(): DeviceIdentityResult = result
}

private class FakeNetworkMonitor(initialOnline: Boolean = true) : NetworkAvailabilityProvider {
    private val _online = MutableStateFlow(initialOnline)
    override val isOnlineFlow: StateFlow<Boolean> = _online.asStateFlow()

    var online: Boolean
        get() = _online.value
        set(value) {
            _online.value = value
        }

    override fun isOnline(): Boolean = _online.value
}

private class MutableIntegrityVerifier(
    var status: IntegrityStatus = IntegrityStatus.Trusted
) : IntegrityVerifier {
    override fun verify(): IntegrityStatus = status
}

private class FakeLicenseServer(private val clock: MutableClock) : LicenseApiClient {
    data class Entry(
        val issuedAt: Long = 0L,
        var activatedAt: Long? = null,
        var expiresAt: Long? = null,
        var boundDeviceHash: String? = null,
        var revoked: Boolean = false
    )

    val db = mutableMapOf<String, Entry>()
    var forceServerUnavailable = false
    var forceNoInternet = false
    var artificialDelayMs = 0L
    var verifyCallCount = 0

    override suspend fun activate(key: String, deviceHash: String): LicenseApiResponse {
        if (artificialDelayMs > 0) delay(artificialDelayMs)
        if (forceNoInternet) {
            return LicenseApiResponse.Outage(VexronLicenseMessages.NO_INTERNET, isNoInternet = true)
        }
        if (forceServerUnavailable) {
            return LicenseApiResponse.Outage(VexronLicenseMessages.SERVER_UNAVAILABLE, isNoInternet = false)
        }
        val entry = db[key] ?: return LicenseApiResponse.Rejected("INVALID_KEY", "Invalid activation key.")
        if (entry.revoked) return LicenseApiResponse.Rejected("REVOKED", "This activation key has been revoked.")
        val now = clock.wallSec
        if (entry.activatedAt == null) {
            entry.activatedAt = now
            entry.expiresAt = now + 86_400L
            entry.boundDeviceHash = deviceHash
            return LicenseApiResponse.Success(entry.expiresAt!!, now, entry.activatedAt)
        }
        if (entry.boundDeviceHash != deviceHash) {
            return LicenseApiResponse.Rejected("DEVICE_MISMATCH", "This key is already activated on another device.")
        }
        if (entry.expiresAt!! <= now) {
            return LicenseApiResponse.Rejected("EXPIRED", "Your activation key has expired. Enter another key.", entry.expiresAt)
        }
        return LicenseApiResponse.Success(entry.expiresAt!!, now, entry.activatedAt)
    }

    override suspend fun verify(key: String, deviceHash: String): LicenseApiResponse {
        verifyCallCount++
        if (artificialDelayMs > 0) delay(artificialDelayMs)
        if (forceNoInternet) {
            return LicenseApiResponse.Outage(VexronLicenseMessages.NO_INTERNET, isNoInternet = true)
        }
        if (forceServerUnavailable) {
            return LicenseApiResponse.Outage(VexronLicenseMessages.SERVER_UNAVAILABLE, isNoInternet = false)
        }
        val entry = db[key] ?: return LicenseApiResponse.Rejected("INVALID_KEY", "Invalid activation key.")
        if (entry.revoked) return LicenseApiResponse.Rejected("REVOKED", "This activation key has been revoked.")
        if (entry.activatedAt == null) return LicenseApiResponse.Rejected("NOT_ACTIVATED", "Invalid activation key.")
        if (entry.boundDeviceHash != deviceHash) {
            return LicenseApiResponse.Rejected("DEVICE_MISMATCH", "This key is already activated on another device.")
        }
        val now = clock.wallSec
        if (entry.expiresAt!! <= now) {
            return LicenseApiResponse.Rejected("EXPIRED", "Your activation key has expired. Enter another key.", entry.expiresAt)
        }
        return LicenseApiResponse.Success(entry.expiresAt!!, now, entry.activatedAt)
    }
}

class LicenseManagerTest {

    private fun devId(label: String = "device-a"): DeviceIdentityProvider =
        StaticDeviceIdentityProvider(DeviceIdentityResult.Available(sha256Hex("shadow-chess-android-id-v1:$label")))

    @Test
    fun firstLaunchWithNoSavedKeyLocksAndShowsActivationPrompt() = runBlocking {
        val clock = MutableClock()
        val server = FakeLicenseServer(clock)
        val storage = InMemoryEncryptedLicenseStorage()
        val network = FakeNetworkMonitor(true)
        val manager = LicenseManager(storage, server, devId(), network, clock)

        manager.verifyOnStartupOrResume()
        val state = manager.state.value as LicenseGateState.Locked
        assertFalse(manager.isAuthorized())
        assertFalse(state.hasSavedKey)
        assertFalse(state.canRetryVerify)
        assertNull(state.errorMessage)
        assertEquals(0, server.verifyCallCount)
    }

    @Test
    fun validKeyActivationEncryptsKeyLocallyAndUnlocksWithWelcomeToVexronMessage() = runBlocking {
        val clock = MutableClock()
        val server = FakeLicenseServer(clock)
        server.db["VX-VALID-1111"] = FakeLicenseServer.Entry()
        val storage = InMemoryEncryptedLicenseStorage()
        val network = FakeNetworkMonitor(true)
        val manager = LicenseManager(storage, server, devId(), network, clock)

        manager.activateKey("vx-valid-1111")
        val state = manager.state.value as LicenseGateState.Activated
        assertTrue(manager.isAuthorized())
        assertEquals("Activation successful. Welcome to Vexron.", state.justActivatedMessage)
        assertEquals(VexronLicenseMessages.ACTIVATION_SUCCESS, state.justActivatedMessage)
        // Stored key is encrypted, never raw plaintext
        assertFalse(storage.rawEncryptedKey.isNullOrBlank())
        assertFalse(storage.rawEncryptedKey!!.contains("VX-VALID-1111"))
        assertEquals("VX-VALID-1111", storage.readActive()?.key)
    }

    @Test
    fun savedKeyAutoRetrievesAcrossAppRestartPhoneRebootAndAppUpdateWithOnlineCheck() = runBlocking {
        val clock = MutableClock()
        val server = FakeLicenseServer(clock)
        server.db["VX-PERSIST-2222"] = FakeLicenseServer.Entry()
        val storage = InMemoryEncryptedLicenseStorage()
        val network = FakeNetworkMonitor(true)

        val firstRun = LicenseManager(storage, server, devId(), network, clock)
        firstRun.activateKey("VX-PERSIST-2222")
        assertTrue(firstRun.isAuthorized())

        // Simulate app restart 1 hour later
        clock.wallSec += 3600L
        clock.elapsedMs += 3_600_000L
        val afterRestart = LicenseManager(storage, server, devId(), network, clock)
        assertFalse(afterRestart.isAuthorized()) // Starts locked/checking until server responds
        afterRestart.verifyOnStartupOrResume()
        assertTrue(afterRestart.isAuthorized())
        assertEquals(1, server.verifyCallCount)

        // Simulate phone restart (monotonic uptime resets back to 5000ms) + app update
        clock.wallSec += 3600L
        clock.elapsedMs = 5_000L
        val afterRebootAndUpdate = LicenseManager(storage, server, devId(), network, clock)
        afterRebootAndUpdate.verifyOnStartupOrResume()
        assertTrue(afterRebootAndUpdate.isAuthorized())
        assertEquals(2, server.verifyCallCount)
    }

    @Test
    fun strictlyEnforcesZeroOfflineAccessWhenNoInternetAndPreservesSavedKey() = runBlocking {
        val clock = MutableClock()
        val server = FakeLicenseServer(clock)
        server.db["VX-ONLINE-3333"] = FakeLicenseServer.Entry()
        val storage = InMemoryEncryptedLicenseStorage()
        val network = FakeNetworkMonitor(true)
        val manager = LicenseManager(storage, server, devId(), network, clock)

        manager.activateKey("VX-ONLINE-3333")
        assertTrue(manager.isAuthorized())

        // User disables internet and returns to foreground (or restarts offline)
        network.online = false
        manager.verifyOnStartupOrResume()
        val lockedOffline = manager.state.value as LicenseGateState.Locked
        assertFalse(manager.isAuthorized())
        assertEquals("Internet connection required.", lockedOffline.errorMessage)
        assertTrue(lockedOffline.canRetryVerify)
        assertTrue(lockedOffline.hasSavedKey) // Encrypted key stays saved for retry

        // New launch while offline still stays strictly locked and keeps saved key
        val coldStartOffline = LicenseManager(storage, server, devId(), network, clock)
        coldStartOffline.verifyOnStartupOrResume()
        val coldLocked = coldStartOffline.state.value as LicenseGateState.Locked
        assertFalse(coldStartOffline.isAuthorized())
        assertEquals("Internet connection required.", coldLocked.errorMessage)
        assertTrue(coldLocked.hasSavedKey)

        // Reconnect internet and retry -> server verifies and unlocks automatically without re-entering key
        network.online = true
        coldStartOffline.verifyOnStartupOrResume()
        assertTrue(coldStartOffline.isAuthorized())
    }

    @Test
    fun exactErrorMessagesShownAndStaleErrorsClearOnRetryOrSuccess() = runBlocking {
        val clock = MutableClock()
        val server = FakeLicenseServer(clock)
        server.db["VX-EXP-4444"] = FakeLicenseServer.Entry()
        server.db["VX-REV-5555"] = FakeLicenseServer.Entry()
        server.db["VX-DEV-6666"] = FakeLicenseServer.Entry()
        val network = FakeNetworkMonitor(true)
        val storage = InMemoryEncryptedLicenseStorage()
        val manager = LicenseManager(storage, server, devId("dev-1"), network, clock)

        // 1. Invalid key
        manager.activateKey("VX-DOES-NOT-EXIST")
        assertEquals("Invalid activation key.", (manager.state.value as LicenseGateState.Locked).errorMessage)
        assertFalse(manager.isAuthorized())

        // 2. Server unavailable (5xx / timeout) — never treated as invalid key
        server.forceServerUnavailable = true
        manager.activateKey("VX-EXP-4444")
        assertEquals(
            "Verification server temporarily unavailable.",
            (manager.state.value as LicenseGateState.Locked).errorMessage
        )
        server.forceServerUnavailable = false

        // 3. Successful activation clears stale errors
        manager.activateKey("VX-EXP-4444")
        assertTrue(manager.isAuthorized())

        // 4. Expired key detected on resume/startup
        clock.wallSec += 86_500L
        manager.verifyOnStartupOrResume()
        assertFalse(manager.isAuthorized())
        assertEquals(
            "Your activation key has expired. Enter another key.",
            (manager.state.value as LicenseGateState.Locked).errorMessage
        )
        assertNull(storage.readActive())

        // 5. Revoked key detected on verification
        manager.activateKey("VX-REV-5555")
        assertTrue(manager.isAuthorized())
        server.db["VX-REV-5555"]!!.revoked = true
        manager.verifyOnStartupOrResume()
        assertFalse(manager.isAuthorized())
        assertEquals(
            "This activation key has been revoked.",
            (manager.state.value as LicenseGateState.Locked).errorMessage
        )
        assertNull(storage.readActive())

        // 6. Device limit reached (another device tries same key)
        manager.activateKey("VX-DEV-6666")
        assertTrue(manager.isAuthorized())
        val secondDeviceManager = LicenseManager(
            InMemoryEncryptedLicenseStorage(),
            server,
            devId("dev-2"),
            network,
            clock
        )
        secondDeviceManager.activateKey("VX-DEV-6666")
        assertFalse(secondDeviceManager.isAuthorized())
        assertEquals(
            "This key is already activated on another device.",
            (secondDeviceManager.state.value as LicenseGateState.Locked).errorMessage
        )
    }

    @Test
    fun temporaryServerOutageWithSavedKeyPreservesKeyAndAllowsRetry() = runBlocking {
        val clock = MutableClock()
        val server = FakeLicenseServer(clock)
        server.db["VX-OUTAGE-8888"] = FakeLicenseServer.Entry()
        val storage = InMemoryEncryptedLicenseStorage()
        val network = FakeNetworkMonitor(true)
        val manager = LicenseManager(storage, server, devId(), network, clock)

        manager.activateKey("VX-OUTAGE-8888")
        assertTrue(manager.isAuthorized())

        server.forceServerUnavailable = true
        manager.verifyOnStartupOrResume()
        val locked = manager.state.value as LicenseGateState.Locked
        assertFalse(manager.isAuthorized())
        assertEquals(VexronLicenseMessages.SERVER_UNAVAILABLE, locked.errorMessage)
        assertTrue(locked.hasSavedKey)
        assertTrue(locked.canRetryVerify)
        assertEquals("VX-OUTAGE-8888", storage.readActive()?.key)

        server.forceServerUnavailable = false
        manager.verifyOnStartupOrResume()
        assertTrue(manager.isAuthorized())
    }

    @Test
    fun integrityTamperCheckBlocksAuthorizationEvenAfterPriorActivation() = runBlocking {
        val clock = MutableClock()
        val server = FakeLicenseServer(clock)
        server.db["VX-INTEG-9999"] = FakeLicenseServer.Entry()
        val storage = InMemoryEncryptedLicenseStorage()
        val network = FakeNetworkMonitor(true)
        val integrity = MutableIntegrityVerifier()
        val manager = LicenseManager(storage, server, devId(), network, clock, integrity)

        manager.activateKey("VX-INTEG-9999")
        assertTrue(manager.isAuthorized())

        integrity.status = IntegrityStatus.Compromised("Unauthorized debuggable modification detected.")
        assertFalse(manager.isAuthorized())
        manager.verifyOnStartupOrResume()
        val locked = manager.state.value as LicenseGateState.Locked
        assertFalse(manager.isAuthorized())
        assertEquals("Unauthorized debuggable modification detected.", locked.errorMessage)
    }

    @Test
    fun concurrentResumeAndStartupVerificationsSerializeCleanlyViaMutex() = runBlocking {
        val clock = MutableClock()
        val server = FakeLicenseServer(clock).apply { artificialDelayMs = 25L }
        server.db["VX-SYNC-7777"] = FakeLicenseServer.Entry()
        val storage = InMemoryEncryptedLicenseStorage()
        val network = FakeNetworkMonitor(true)
        val manager = LicenseManager(storage, server, devId(), network, clock, PassThroughIntegrityVerifier)

        manager.activateKey("VX-SYNC-7777")
        val calls = listOf(
            async { manager.verifyOnStartupOrResume() },
            async { manager.verifyOnStartupOrResume() }
        )
        calls.awaitAll()
        assertTrue(manager.isAuthorized())
        assertEquals(2, server.verifyCallCount)
        assertNotEquals(0L, storage.readActive()?.lastVerifiedWallSec ?: 0L)
    }
}
