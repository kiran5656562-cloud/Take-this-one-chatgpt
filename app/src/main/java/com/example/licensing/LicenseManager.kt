package com.example.licensing

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date

const val DEFAULT_LICENSE_BASE_URL = "https://shadow-chess-license.shadowchesskeys.workers.dev"
const val TELEGRAM_BOT_USERNAME = "@ShadowChessKeyBot"
const val TELEGRAM_BOT_URL = "https://t.me/ShadowChessKeyBot"

sealed interface DeviceIdentityResult {
    data class Available(val hashedDeviceId: String) : DeviceIdentityResult
    data class Unavailable(val reason: String) : DeviceIdentityResult
}

interface DeviceIdentityProvider {
    fun getDeviceIdentity(): DeviceIdentityResult
}

class AndroidDeviceIdentityProvider(context: Context) : DeviceIdentityProvider {
    private val appContext = context.applicationContext

    @SuppressLint("HardwareIds")
    override fun getDeviceIdentity(): DeviceIdentityResult {
        val rawId = runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()?.trim()

        if (rawId.isNullOrEmpty()) {
            return DeviceIdentityResult.Unavailable(
                "Android device identifier is unavailable for this user profile."
            )
        }
        return DeviceIdentityResult.Available(sha256Hex("shadow-chess-android-id-v1:$rawId"))
    }
}

fun sha256Hex(input: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    val sb = StringBuilder(digest.size * 2)
    for (b in digest) {
        sb.append(((b.toInt() ushr 4) and 0xF).toString(16))
        sb.append((b.toInt() and 0xF).toString(16))
    }
    return sb.toString()
}

data class CachedLicenseRecord(
    val key: String,
    val deviceHash: String?,
    val expiresAtSec: Long,
    val serverNowAtVerifySec: Long,
    val lastVerifiedWallSec: Long,
    val lastVerifiedElapsedMs: Long
)

interface LicenseStorage {
    fun readActive(): CachedLicenseRecord?
    fun writeActive(record: CachedLicenseRecord)
    fun clearActive(expiredAtSec: Long? = null)
    fun readLastExpiredAt(): Long?
}

class SharedPreferencesLicenseStorage(context: Context) : LicenseStorage {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readActive(): CachedLicenseRecord? {
        val key = prefs.getString(KEY_LICENSE, null)?.takeIf { it.isNotBlank() } ?: return null
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
        if (expiresAt <= 0L) return null
        return CachedLicenseRecord(
            key = key,
            deviceHash = prefs.getString(KEY_DEVICE_HASH, null)?.takeIf { it.isNotBlank() },
            expiresAtSec = expiresAt,
            serverNowAtVerifySec = prefs.getLong(KEY_SERVER_NOW, 0L),
            lastVerifiedWallSec = prefs.getLong(KEY_VERIFIED_WALL, 0L),
            lastVerifiedElapsedMs = prefs.getLong(KEY_VERIFIED_ELAPSED, 0L)
        )
    }

    override fun writeActive(record: CachedLicenseRecord) {
        prefs.edit()
            .remove(LEGACY_KEY_UUID_DEVICE_ID)
            .remove(KEY_LAST_EXPIRED_AT)
            .putString(KEY_LICENSE, record.key)
            .putString(KEY_DEVICE_HASH, record.deviceHash)
            .putLong(KEY_EXPIRES_AT, record.expiresAtSec)
            .putLong(KEY_SERVER_NOW, record.serverNowAtVerifySec)
            .putLong(KEY_VERIFIED_WALL, record.lastVerifiedWallSec)
            .putLong(KEY_VERIFIED_ELAPSED, record.lastVerifiedElapsedMs)
            .apply()
    }

    override fun clearActive(expiredAtSec: Long?) {
        val editor = prefs.edit()
            .remove(LEGACY_KEY_UUID_DEVICE_ID)
            .remove(KEY_LICENSE)
            .remove(KEY_DEVICE_HASH)
            .remove(KEY_EXPIRES_AT)
            .remove(KEY_SERVER_NOW)
            .remove(KEY_VERIFIED_WALL)
            .remove(KEY_VERIFIED_ELAPSED)
        if (expiredAtSec != null && expiredAtSec > 0L) {
            editor.putLong(KEY_LAST_EXPIRED_AT, expiredAtSec)
        }
        editor.apply()
    }

    override fun readLastExpiredAt(): Long? {
        val v = prefs.getLong(KEY_LAST_EXPIRED_AT, 0L)
        return if (v > 0L) v else null
    }

    companion object {
        private const val PREFS_NAME = "shadow_chess_license"
        private const val LEGACY_KEY_UUID_DEVICE_ID = "device_id"
        private const val KEY_LICENSE = "key"
        private const val KEY_DEVICE_HASH = "device_hash"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_SERVER_NOW = "server_now_at_verify"
        private const val KEY_VERIFIED_WALL = "last_verified_wall"
        private const val KEY_VERIFIED_ELAPSED = "last_verified_elapsed"
        private const val KEY_LAST_EXPIRED_AT = "last_expired_at"
    }
}

interface LicenseClock {
    fun wallTimeSeconds(): Long
    fun elapsedRealtimeMillis(): Long
}

object SystemLicenseClock : LicenseClock {
    override fun wallTimeSeconds(): Long = System.currentTimeMillis() / 1000L
    override fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()
}

sealed interface LicenseApiResponse {
    data class Success(
        val expiresAtSec: Long,
        val serverTimeSec: Long,
        val activatedAtSec: Long? = null
    ) : LicenseApiResponse

    data class Rejected(
        val code: String,
        val message: String,
        val expiredAtSec: Long? = null
    ) : LicenseApiResponse

    data class Outage(val message: String) : LicenseApiResponse
}

interface LicenseApiClient {
    suspend fun activate(key: String, deviceHash: String): LicenseApiResponse
    suspend fun verify(key: String, deviceHash: String): LicenseApiResponse
}

class HttpLicenseApiClient(
    private val baseUrl: String = DEFAULT_LICENSE_BASE_URL
) : LicenseApiClient {

    init {
        require(baseUrl.startsWith("https://")) {
            "License verification must use HTTPS."
        }
    }

    override suspend fun activate(key: String, deviceHash: String): LicenseApiResponse =
        postJson("/api/activate", key, deviceHash)

    override suspend fun verify(key: String, deviceHash: String): LicenseApiResponse =
        postJson("/api/verify", key, deviceHash)

    private suspend fun postJson(path: String, key: String, deviceHash: String): LicenseApiResponse =
        withContext(Dispatchers.IO) {
            val endpoint = URL("$baseUrl$path")
            if (!endpoint.protocol.equals("https", ignoreCase = true)) {
                return@withContext LicenseApiResponse.Rejected(
                    code = "INSECURE_TRANSPORT",
                    message = "Secure HTTPS connection required."
                )
            }

            var connection: HttpURLConnection? = null
            try {
                connection = (endpoint.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 12_000
                    readTimeout = 12_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                }
                val payload = JSONObject()
                    .put("key", key)
                    .put("deviceId", deviceHash)
                    .toString()
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val rawBody = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

                if (status >= 500) {
                    return@withContext LicenseApiResponse.Outage(
                        "License server is temporarily unavailable (HTTP $status)."
                    )
                }

                val json = runCatching { JSONObject(rawBody) }.getOrNull()
                    ?: return@withContext LicenseApiResponse.Outage("Unexpected response from license server.")

                if (status in 200..299 && json.optBoolean("ok", false)) {
                    val expiresAt = json.optLong("expiresAt", 0L)
                    val serverTime = json.optLong("serverTime", System.currentTimeMillis() / 1000L)
                    val activatedAt = json.optLong("activatedAt", 0L).takeIf { it > 0L }
                    if (expiresAt <= 0L) {
                        return@withContext LicenseApiResponse.Outage("Missing expiry timestamp from server.")
                    }
                    if (expiresAt <= serverTime) {
                        return@withContext LicenseApiResponse.Rejected(
                            code = "EXPIRED",
                            message = "This activation key has expired.",
                            expiredAtSec = expiresAt
                        )
                    }
                    LicenseApiResponse.Success(
                        expiresAtSec = expiresAt,
                        serverTimeSec = serverTime,
                        activatedAtSec = activatedAt
                    )
                } else {
                    val code = json.optString("code", "REJECTED")
                    val errorMsg = json.optString("error").ifBlank {
                        "Activation rejected. Verify your key and device status."
                    }
                    val expiredAt = json.optLong("expiresAt", 0L).takeIf { it > 0L }
                    LicenseApiResponse.Rejected(
                        code = code,
                        message = errorMsg,
                        expiredAtSec = expiredAt
                    )
                }
            } catch (_: IOException) {
                LicenseApiResponse.Outage("Network unavailable. Check your internet connection.")
            } catch (t: Throwable) {
                LicenseApiResponse.Outage(t.message ?: "Network verification error.")
            } finally {
                connection?.disconnect()
            }
        }
}

sealed interface LicenseGateState {
    data class Checking(val message: String = "Verifying license...") : LicenseGateState

    data class Locked(
        val errorMessage: String? = null,
        val expiryInfo: String? = null,
        val canRetryVerify: Boolean = false,
        val isSubmitting: Boolean = false
    ) : LicenseGateState

    data class Activated(
        val expiresAtSec: Long,
        val lastVerifiedWallSec: Long,
        val offlineWarning: String? = null,
        val justActivatedMessage: String? = null
    ) : LicenseGateState
}

class LicenseManager(
    private val storage: LicenseStorage,
    private val apiClient: LicenseApiClient,
    private val deviceIdentityProvider: DeviceIdentityProvider,
    private val clock: LicenseClock = SystemLicenseClock
) {
    private val _state = MutableStateFlow<LicenseGateState>(LicenseGateState.Checking())
    val state: StateFlow<LicenseGateState> = _state.asStateFlow()

    suspend fun verifyOnStartupOrResume(forceNetwork: Boolean = true) {
        val cached = storage.readActive()
        if (cached == null) {
            val expiredNote = storage.readLastExpiredAt()?.let { formatExpiredNote(it) }
            _state.value = LicenseGateState.Locked(
                errorMessage = null,
                expiryInfo = expiredNote,
                canRetryVerify = false
            )
            return
        }

        val currentState = _state.value
        if (!forceNetwork && currentState is LicenseGateState.Activated) {
            val sinceLastVerify = clock.wallTimeSeconds() - cached.lastVerifiedWallSec
            if (sinceLastVerify in 0 until MIN_RESUME_REVERIFY_SECONDS &&
                evaluateOfflineGrace(cached) is GraceEvaluation.WithinGrace
            ) {
                return
            }
        }

        val identity = deviceIdentityProvider.getDeviceIdentity()
        if (identity is DeviceIdentityResult.Unavailable) {
            _state.value = LicenseGateState.Locked(
                errorMessage = identity.reason,
                expiryInfo = formatExpiryNote(cached.expiresAtSec, clock.wallTimeSeconds()),
                canRetryVerify = false
            )
            return
        }
        val deviceHash = (identity as DeviceIdentityResult.Available).hashedDeviceId

        if (cached.deviceHash != null && cached.deviceHash != deviceHash) {
            storage.clearActive()
            _state.value = LicenseGateState.Locked(
                errorMessage = "Device identity changed for this profile. Activate a key for this device.",
                expiryInfo = null
            )
            return
        }

        when (val resp = apiClient.verify(cached.key, deviceHash)) {
            is LicenseApiResponse.Success -> {
                val nowWall = clock.wallTimeSeconds()
                val updated = CachedLicenseRecord(
                    key = cached.key,
                    deviceHash = deviceHash,
                    expiresAtSec = resp.expiresAtSec,
                    serverNowAtVerifySec = resp.serverTimeSec,
                    lastVerifiedWallSec = nowWall,
                    lastVerifiedElapsedMs = clock.elapsedRealtimeMillis()
                )
                storage.writeActive(updated)
                _state.value = LicenseGateState.Activated(
                    expiresAtSec = resp.expiresAtSec,
                    lastVerifiedWallSec = nowWall
                )
            }

            is LicenseApiResponse.Rejected -> {
                val expiredStamp = resp.expiredAtSec ?: if (resp.code == "EXPIRED") cached.expiresAtSec else null
                storage.clearActive(expiredAtSec = expiredStamp)
                _state.value = LicenseGateState.Locked(
                    errorMessage = resp.message,
                    expiryInfo = expiredStamp?.let { formatExpiredNote(it) },
                    canRetryVerify = false
                )
            }

            is LicenseApiResponse.Outage -> {
                when (val grace = evaluateOfflineGrace(cached)) {
                    is GraceEvaluation.WithinGrace -> {
                        _state.value = LicenseGateState.Activated(
                            expiresAtSec = cached.expiresAtSec,
                            lastVerifiedWallSec = cached.lastVerifiedWallSec,
                            offlineWarning = "Offline grace active • will re-verify when connected"
                        )
                    }

                    is GraceEvaluation.Expired -> {
                        storage.clearActive(expiredAtSec = cached.expiresAtSec)
                        _state.value = LicenseGateState.Locked(
                            errorMessage = grace.reason,
                            expiryInfo = formatExpiredNote(cached.expiresAtSec),
                            canRetryVerify = false
                        )
                    }

                    is GraceEvaluation.GraceExhausted -> {
                        _state.value = LicenseGateState.Locked(
                            errorMessage = grace.reason,
                            expiryInfo = formatExpiryNote(cached.expiresAtSec, clock.wallTimeSeconds()),
                            canRetryVerify = true
                        )
                    }
                }
            }
        }
    }

    suspend fun activateKey(rawKey: String) {
        val cleanKey = rawKey.trim().uppercase()
        if (cleanKey.isBlank()) {
            _state.value = LicenseGateState.Locked(
                errorMessage = "Please enter your activation key from $TELEGRAM_BOT_USERNAME."
            )
            return
        }

        val prevExpiryInfo = (_state.value as? LicenseGateState.Locked)?.expiryInfo
        _state.value = LicenseGateState.Locked(
            errorMessage = null,
            expiryInfo = prevExpiryInfo,
            isSubmitting = true
        )

        val identity = deviceIdentityProvider.getDeviceIdentity()
        if (identity is DeviceIdentityResult.Unavailable) {
            _state.value = LicenseGateState.Locked(
                errorMessage = identity.reason,
                expiryInfo = prevExpiryInfo,
                isSubmitting = false
            )
            return
        }
        val deviceHash = (identity as DeviceIdentityResult.Available).hashedDeviceId

        when (val resp = apiClient.activate(cleanKey, deviceHash)) {
            is LicenseApiResponse.Success -> {
                val nowWall = clock.wallTimeSeconds()
                val record = CachedLicenseRecord(
                    key = cleanKey,
                    deviceHash = deviceHash,
                    expiresAtSec = resp.expiresAtSec,
                    serverNowAtVerifySec = resp.serverTimeSec,
                    lastVerifiedWallSec = nowWall,
                    lastVerifiedElapsedMs = clock.elapsedRealtimeMillis()
                )
                storage.writeActive(record)
                _state.value = LicenseGateState.Activated(
                    expiresAtSec = resp.expiresAtSec,
                    lastVerifiedWallSec = nowWall,
                    justActivatedMessage = "Activated! ${formatExpiryNote(resp.expiresAtSec, resp.serverTimeSec)}"
                )
            }

            is LicenseApiResponse.Rejected -> {
                if (resp.code == "EXPIRED" || resp.code == "REVOKED" || resp.code == "DEVICE_MISMATCH") {
                    storage.clearActive(expiredAtSec = resp.expiredAtSec)
                }
                _state.value = LicenseGateState.Locked(
                    errorMessage = resp.message,
                    expiryInfo = resp.expiredAtSec?.let { formatExpiredNote(it) } ?: prevExpiryInfo,
                    isSubmitting = false
                )
            }

            is LicenseApiResponse.Outage -> {
                _state.value = LicenseGateState.Locked(
                    errorMessage = resp.message,
                    expiryInfo = prevExpiryInfo,
                    isSubmitting = false
                )
            }
        }
    }

    fun acknowledgeActivationBanner() {
        val current = _state.value
        if (current is LicenseGateState.Activated && current.justActivatedMessage != null) {
            _state.value = current.copy(justActivatedMessage = null)
        }
    }

    fun isCurrentlyPermittedOffline(): Boolean {
        val cached = storage.readActive() ?: return false
        val identity = deviceIdentityProvider.getDeviceIdentity()
        if (identity is DeviceIdentityResult.Unavailable) return false
        val deviceHash = (identity as DeviceIdentityResult.Available).hashedDeviceId
        if (cached.deviceHash != null && cached.deviceHash != deviceHash) return false
        return evaluateOfflineGrace(cached) is GraceEvaluation.WithinGrace
    }

    private sealed interface GraceEvaluation {
        data object WithinGrace : GraceEvaluation
        data class Expired(val reason: String) : GraceEvaluation
        data class GraceExhausted(val reason: String) : GraceEvaluation
    }

    private fun evaluateOfflineGrace(cached: CachedLicenseRecord): GraceEvaluation {
        val nowWall = clock.wallTimeSeconds()
        val nowElapsedMs = clock.elapsedRealtimeMillis()

        if (nowWall >= cached.expiresAtSec) {
            return GraceEvaluation.Expired("Your 24-hour activation key has expired.")
        }

        val wallDeltaSec = nowWall - cached.lastVerifiedWallSec
        if (wallDeltaSec < -60L) {
            return GraceEvaluation.GraceExhausted(
                "System clock change detected. Reconnect to verify your license."
            )
        }

        val serverRemainingAtVerify = (cached.expiresAtSec - cached.serverNowAtVerifySec).coerceAtLeast(0L)
        val sameBoot = cached.lastVerifiedElapsedMs > 0L && nowElapsedMs >= cached.lastVerifiedElapsedMs

        if (sameBoot && cached.serverNowAtVerifySec > 0L) {
            val monotonicElapsedSec = (nowElapsedMs - cached.lastVerifiedElapsedMs) / 1000L
            if (monotonicElapsedSec >= serverRemainingAtVerify) {
                return GraceEvaluation.Expired("Your 24-hour activation key has expired.")
            }
            if (monotonicElapsedSec > OFFLINE_GRACE_SECONDS) {
                return GraceEvaluation.GraceExhausted(
                    "Temporary offline grace period ended. Connect to the internet to verify your key."
                )
            }
        } else {
            // Across device reboot or missing monotonic anchor, allow bounded post-verify grace only
            if (wallDeltaSec > REBOOT_OFFLINE_GRACE_SECONDS) {
                return GraceEvaluation.GraceExhausted(
                    "Reconnect to verify your activation after restarting the device."
                )
            }
        }

        if (wallDeltaSec > OFFLINE_GRACE_SECONDS) {
            return GraceEvaluation.GraceExhausted(
                "Temporary offline grace period ended. Connect to the internet to verify your key."
            )
        }

        return GraceEvaluation.WithinGrace
    }

    companion object {
        const val OFFLINE_GRACE_SECONDS = 4L * 3600L
        const val REBOOT_OFFLINE_GRACE_SECONDS = 1800L
        const val PERIODIC_VERIFY_INTERVAL_MS = 15L * 60_000L
        const val MIN_RESUME_REVERIFY_SECONDS = 5L * 60L

        fun formatExpiryNote(expiresAtSec: Long, nowSec: Long): String {
            val formatted = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(expiresAtSec * 1000L))
            val remSec = (expiresAtSec - nowSec).coerceAtLeast(0L)
            val hours = remSec / 3600L
            val mins = (remSec % 3600L) / 60L
            return "Expires $formatted (${hours}h ${mins}m left)"
        }

        fun formatExpiredNote(expiredAtSec: Long): String {
            val formatted = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(expiredAtSec * 1000L))
            return "Last key expired on $formatted"
        }

        fun createDefault(context: Context): LicenseManager {
            val appCtx = context.applicationContext
            return LicenseManager(
                storage = SharedPreferencesLicenseStorage(appCtx),
                apiClient = HttpLicenseApiClient(DEFAULT_LICENSE_BASE_URL),
                deviceIdentityProvider = AndroidDeviceIdentityProvider(appCtx)
            )
        }
    }
}
