package com.example

import com.example.licensing.CachedLicenseRecord
import com.example.licensing.DeviceIdentityProvider
import com.example.licensing.DeviceIdentityResult
import com.example.licensing.LicenseApiClient
import com.example.licensing.LicenseApiResponse
import com.example.licensing.LicenseClock
import com.example.licensing.LicenseGateState
import com.example.licensing.LicenseManager
import com.example.licensing.LicenseStorage
import com.example.licensing.sha256Hex
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryLicenseStorage : LicenseStorage {
    var active: CachedLicenseRecord? = null
    var lastExpired: Long? = null

    override fun readActive(): CachedLicenseRecord? = active

    override fun writeActive(record: CachedLicenseRecord) {
        active = record
        lastExpired = null
    }

    override fun clearActive(expiredAtSec: Long?) {
        active = null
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

private class FakeLicenseServer(private val clock: MutableClock) : LicenseApiClient {
    data class Entry(
        val issuedAt: Long = 0L,
        var activatedAt: Long? = null,
        var expiresAt: Long? = null,
        var boundDeviceHash: String? = null,
        var revoked: Boolean = false
    )

    val db = mutableMapOf<String, Entry>()

    override suspend fun activate(key: String, deviceHash: String): LicenseApiResponse {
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
            return LicenseApiResponse.Rejected("DEVICE_MISMATCH", "Key is bound to another device.")
        }
        if (entry.expiresAt!! <= now) {
            return LicenseApiResponse.Rejected("EXPIRED", "Key expired.", entry.expiresAt)
        }
        return LicenseApiResponse.Success(entry.expiresAt!!, now, entry.activatedAt)
    }

    var forceOutage = false

    override suspend fun verify(key: String, deviceHash: String): LicenseApiResponse {
        if (forceOutage) return LicenseApiResponse.Outage("Network unavailable")
        val entry = db[key] ?: return LicenseApiResponse.Rejected("INVALID_KEY", "Invalid activation key.")
        if (entry.revoked) return LicenseApiResponse.Rejected("REVOKED", "This activation key has been revoked.")
        if (entry.activatedAt == null) return LicenseApiResponse.Rejected("NOT_ACTIVATED", "Key not activated.")
        if (entry.boundDeviceHash != deviceHash) {
            return LicenseApiResponse.Rejected("DEVICE_MISMATCH", "Key is bound to another device.")
        }
        val now = clock.wallSec
        if (entry.expiresAt!! <= now) {
            return LicenseApiResponse.Rejected("EXPIRED", "Key expired.", entry.expiresAt)
        }
        return LicenseApiResponse.Success(entry.expiresAt!!, now, entry.activatedAt)
    }
}

class LicenseManagerTest {

    @Test
    fun deviceIdHashIsDeterministicAndHandlesUnavailableSafely() = runBlocking {
        val hashA1 = sha256Hex("shadow-chess-android-id-v1:abc123")
        val hashA2 = sha256Hex("shadow-chess-android-id-v1:abc123")
        val hashB = sha256Hex("shadow-chess-android-id-v1:xyz999")
        assertEquals(64, hashA1.length)
        assertEquals(hashA1, hashA2)
        assertNotEquals(hashA1, hashB)

        val clock = MutableClock()
        val server = FakeLicenseServer(clock)
        server.db["SC-TEST-1111"] = FakeLicenseServer.Entry()
        val storage = InMemoryLicenseStorage()
        val idProvider = StaticDeviceIdentityProvider(
            DeviceIdentityResult.Unavailable("ANDROID_ID unavailable")
        )
        val manager = LicenseManager(storage, server, idProvider, clock)

        manager.activateKey("SC-TEST-1111")
        val state = manager.state.value as LicenseGateState.Locked
        assertEquals("ANDROID_ID unavailable", state.errorMessage)
        assertNull(storage.active)
    }

    @Test
    fun activationBindsSingleDeviceSurvivesReinstallAndRejectsSecondDevice() = runBlocking {
        val clock = MutableClock()
        val server = FakeLicenseServer(clock)
        server.db["SC-KEY1-AAAA"] = FakeLicenseServer.Entry()

        val deviceAHash = sha256Hex("shadow-chess-android-id-v1:device-a")
        val deviceBHash = sha256Hex("shadow-chess-android-id-v1:device-b")

        // Device A activates key
        val storageA = InMemoryLicenseStorage()
        val managerA = LicenseManager(
            storageA,
            server,
            StaticDeviceIdentityProvider(DeviceIdentityResult.Available(deviceAHash)),
            clock
        )
        managerA.activateKey("sc-key1-aaaa")
        assertTrue(managerA.state.value is LicenseGateState.Activated)
        assertEquals(deviceAHash, storageA.active?.deviceHash)

        // Device B attempts to activate the same key -> rejected!
        val storageB = InMemoryLicenseStorage()
        val managerB = LicenseManager(
            storageB,
            server,
            StaticDeviceIdentityProvider(DeviceIdentityResult.Available(deviceBHash)),
            clock
        )
        managerB.activateKey("SC-KEY1-AAAA")
        val bState = managerB.state.value as LicenseGateState.Locked
        assertTrue(bState.errorMessage!!.contains("another device", ignoreCase = true))
        assertNull(storageB.active)

        // Reinstall on Device A (wiped local storage, same ANDROID_ID hash) 2h later -> keeps original 24h expiry!
        clock.wallSec += 7200L
        val reinstalledManagerA = LicenseManager(
            InMemoryLicenseStorage(),
            server,
            StaticDeviceIdentityProvider(DeviceIdentityResult.Available(deviceAHash)),
            clock
        )
        reinstalledManagerA.activateKey("SC-KEY1-AAAA")
        val rState = reinstalledManagerA.state.value as LicenseGateState.Activated
        assertEquals(1_700_000_000L + 86_400L, rState.expiresAtSec)
    }

    @Test
    fun periodicVerificationCatchesExpiryRevocationAndLimitsOfflineGrace() = runBlocking {
        val clock = MutableClock()
        val server = FakeLicenseServer(clock)
        server.db["SC-KEY2-BBBB"] = FakeLicenseServer.Entry()

        val devHash = sha256Hex("shadow-chess-android-id-v1:device-a")
        val storage = InMemoryLicenseStorage()
        val manager = LicenseManager(
            storage,
            server,
            StaticDeviceIdentityProvider(DeviceIdentityResult.Available(devHash)),
            clock
        )

        manager.activateKey("SC-KEY2-BBBB")
        assertTrue(manager.state.value is LicenseGateState.Activated)

        // Temporary outage 1h later -> stays active with offline grace
        server.forceOutage = true
        clock.wallSec += 3600L
        clock.elapsedMs += 3600_000L
        manager.verifyOnStartupOrResume(forceNetwork = true)
        val offlineState = manager.state.value as LicenseGateState.Activated
        assertNotNull(offlineState.offlineWarning)
        assertTrue(manager.isCurrentlyPermittedOffline())

        // Outage continues past 4h grace window -> locks out and requires re-verification
        clock.wallSec += 4L * 3600L
        clock.elapsedMs += 4L * 3600_000L
        manager.verifyOnStartupOrResume(forceNetwork = true)
        val exhaustedState = manager.state.value as LicenseGateState.Locked
        assertTrue(exhaustedState.canRetryVerify)
        assertFalse(manager.isCurrentlyPermittedOffline())

        // Network returns, but admin revoked key -> permanently rejected & storage cleared
        server.forceOutage = false
        server.db["SC-KEY2-BBBB"]!!.revoked = true
        manager.verifyOnStartupOrResume(forceNetwork = true)
        val revokedState = manager.state.value as LicenseGateState.Locked
        assertTrue(revokedState.errorMessage!!.contains("revoked", ignoreCase = true))
        assertNull(storage.active)
    }
}
