package com.example.licensing

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.KeyStore
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

const val DEFAULT_LICENSE_BASE_URL = "https://shadow-chess-license.shadowchesskeys.workers.dev"
const val TELEGRAM_BOT_USERNAME = "@ShadowChessKeyBot"
const val TELEGRAM_BOT_URL = "https://t.me/ShadowChessKeyBot"

object VexronLicenseMessages {
    const val INVALID_KEY = "Invalid activation key."
    const val EXPIRED_KEY = "Your activation key has expired. Enter another key."
    const val REVOKED_KEY = "This activation key has been revoked."
    const val NO_INTERNET = "Internet connection required."
    const val SERVER_UNAVAILABLE = "Verification server temporarily unavailable."
    const val DEVICE_LIMIT_REACHED = "This key is already activated on another device."
    const val ACTIVATION_SUCCESS = "Activation successful. Welcome to Vexron."
}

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

interface SecretCipher {
    fun encrypt(plaintext: String): String?
    fun decrypt(ciphertext: String): String?
}

/**
 * Encrypts saved activation keys using an AES-256-GCM key protected by the Android Keystore.
 */
class AndroidKeystoreSecretCipher(
    private val keyAlias: String = KEY_ALIAS
) : SecretCipher {

    override fun encrypt(plaintext: String): String? = runCatching {
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(1 + iv.size + encrypted.size)
        packed[0] = iv.size.toByte()
        System.arraycopy(iv, 0, packed, 1, iv.size)
        System.arraycopy(encrypted, 0, packed, 1 + iv.size, encrypted.size)
        PREFIX_V1 + Base64.encodeToString(packed, Base64.NO_WRAP)
    }.getOrNull()

    override fun decrypt(ciphertext: String): String? = runCatching {
        if (!ciphertext.startsWith(PREFIX_V1)) return null
        val packed = Base64.decode(ciphertext.removePrefix(PREFIX_V1), Base64.NO_WRAP)
        if (packed.size < 2) return null
        val ivLen = packed[0].toInt() and 0xFF
        if (ivLen <= 0 || packed.size <= 1 + ivLen) return null
        val iv = packed.copyOfRange(1, 1 + ivLen)
        val encrypted = packed.copyOfRange(1 + ivLen, packed.size)
        val secretKey = getExistingSecretKey() ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }.getOrNull()

    private fun getExistingSecretKey(): SecretKey? {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        return (ks.getKey(keyAlias, null) as? SecretKey)
    }

    private fun getOrCreateSecretKey(): SecretKey {
        getExistingSecretKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "vexron_license_aes_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFIX_V1 = "v1:"
    }
}

interface NetworkAvailabilityProvider {
    val isOnlineFlow: StateFlow<Boolean>
    fun isOnline(): Boolean
    fun release() {}
}

class AndroidNetworkMonitor(context: Context) : NetworkAvailabilityProvider {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _isOnlineFlow = MutableStateFlow(computeOnline())
    override val isOnlineFlow: StateFlow<Boolean> = _isOnlineFlow.asStateFlow()

    private var callbackRegistered = false
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _isOnlineFlow.value = computeOnline()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            _isOnlineFlow.value = computeOnline()
        }

        override fun onLost(network: Network) {
            _isOnlineFlow.value = computeOnline()
        }

        override fun onUnavailable() {
            _isOnlineFlow.value = computeOnline()
        }
    }

    init {
        val cm = connectivityManager
        if (cm != null) {
            runCatching {
                val req = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(req, callback)
                callbackRegistered = true
            }
        }
    }

    override fun isOnline(): Boolean {
        val online = computeOnline()
        _isOnlineFlow.value = online
        return online
    }

    private fun computeOnline(): Boolean {
        val cm = connectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return hasInternet && isValidated
    }

    override fun release() {
        if (callbackRegistered) {
            runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
            callbackRegistered = false
        }
    }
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

class SharedPreferencesLicenseStorage(
    context: Context,
    private val cipher: SecretCipher = AndroidKeystoreSecretCipher()
) : LicenseStorage {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readActive(): CachedLicenseRecord? {
        val encryptedKey = prefs.getString(KEY_LICENSE_ENC, null)?.takeIf { it.isNotBlank() }
        val resolvedKey = if (encryptedKey != null) {
            cipher.decrypt(encryptedKey)?.takeIf { it.isNotBlank() }
        } else {
            // Migrate legacy plaintext key seamlessly into Keystore-encrypted storage
            val legacyPlain = prefs.getString(LEGACY_KEY_LICENSE_PLAIN, null)?.takeIf { it.isNotBlank() }
            if (legacyPlain != null) {
                val encrypted = cipher.encrypt(legacyPlain)
                if (encrypted != null) {
                    prefs.edit()
                        .putString(KEY_LICENSE_ENC, encrypted)
                        .remove(LEGACY_KEY_LICENSE_PLAIN)
                        .apply()
                }
                legacyPlain
            } else {
                null
            }
        }

        if (resolvedKey == null) return null
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
        if (expiresAt <= 0L) return null
        return CachedLicenseRecord(
            key = resolvedKey,
            deviceHash = prefs.getString(KEY_DEVICE_HASH, null)?.takeIf { it.isNotBlank() },
            expiresAtSec = expiresAt,
            serverNowAtVerifySec = prefs.getLong(KEY_SERVER_NOW, 0L),
            lastVerifiedWallSec = prefs.getLong(KEY_VERIFIED_WALL, 0L),
            lastVerifiedElapsedMs = prefs.getLong(KEY_VERIFIED_ELAPSED, 0L)
        )
    }

    override fun writeActive(record: CachedLicenseRecord) {
        val encryptedKey = cipher.encrypt(record.key) ?: return
        prefs.edit()
            .remove(LEGACY_KEY_UUID_DEVICE_ID)
            .remove(LEGACY_KEY_LICENSE_PLAIN)
            .remove(KEY_LAST_EXPIRED_AT)
            .putString(KEY_LICENSE_ENC, encryptedKey)
            .putString(KEY_DEVICE_HASH, record.deviceHash)
            .putLong(KEY_EXPIRES_AT, record.expiresAtSec)
            .putLong(KEY_SERVER_NOW, record.serverNowAtVerifySec)
            .putLong(KEY_VERIFIED_WALL, record.lastVerifiedWallSec)
            .putLong(KEY_VERIFIED_ELAPSED, record.lastVerifiedElapsedMs)
            .commit()
    }

    override fun clearActive(expiredAtSec: Long?) {
        val editor = prefs.edit()
            .remove(LEGACY_KEY_UUID_DEVICE_ID)
            .remove(LEGACY_KEY_LICENSE_PLAIN)
            .remove(KEY_LICENSE_ENC)
            .remove(KEY_DEVICE_HASH)
            .remove(KEY_EXPIRES_AT)
            .remove(KEY_SERVER_NOW)
            .remove(KEY_VERIFIED_WALL)
            .remove(KEY_VERIFIED_ELAPSED)
        if (expiredAtSec != null && expiredAtSec > 0L) {
            editor.putLong(KEY_LAST_EXPIRED_AT, expiredAtSec)
        }
        editor.commit()
    }

    override fun readLastExpiredAt(): Long? {
        val v = prefs.getLong(KEY_LAST_EXPIRED_AT, 0L)
        return if (v > 0L) v else null
    }

    companion object {
        private const val PREFS_NAME = "shadow_chess_license"
        private const val LEGACY_KEY_UUID_DEVICE_ID = "device_id"
        private const val LEGACY_KEY_LICENSE_PLAIN = "key"
        private const val KEY_LICENSE_ENC = "key_enc"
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

    data class Outage(
        val message: String,
        val isNoInternet: Boolean = false
    ) : LicenseApiResponse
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
                        message = VexronLicenseMessages.SERVER_UNAVAILABLE,
                        isNoInternet = false
                    )
                }

                val json = runCatching { JSONObject(rawBody) }.getOrNull()
                    ?: return@withContext LicenseApiResponse.Outage(
                        message = VexronLicenseMessages.SERVER_UNAVAILABLE,
                        isNoInternet = false
                    )

                if (status in 200..299 && json.optBoolean("ok", false)) {
                    val expiresAt = json.optLong("expiresAt", 0L)
                    val serverTime = json.optLong("serverTime", System.currentTimeMillis() / 1000L)
                    val activatedAt = json.optLong("activatedAt", 0L).takeIf { it > 0L }
                    if (expiresAt <= 0L) {
                        return@withContext LicenseApiResponse.Outage(
                            message = VexronLicenseMessages.SERVER_UNAVAILABLE,
                            isNoInternet = false
                        )
                    }
                    if (expiresAt <= serverTime) {
                        return@withContext LicenseApiResponse.Rejected(
                            code = "EXPIRED",
                            message = VexronLicenseMessages.EXPIRED_KEY,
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
                        VexronLicenseMessages.INVALID_KEY
                    }
                    val expiredAt = json.optLong("expiresAt", 0L).takeIf { it > 0L }
                    LicenseApiResponse.Rejected(
                        code = code,
                        message = errorMsg,
                        expiredAtSec = expiredAt
                    )
                }
            } catch (_: UnknownHostException) {
                LicenseApiResponse.Outage(
                    message = VexronLicenseMessages.NO_INTERNET,
                    isNoInternet = true
                )
            } catch (_: ConnectException) {
                LicenseApiResponse.Outage(
                    message = VexronLicenseMessages.NO_INTERNET,
                    isNoInternet = true
                )
            } catch (_: SocketTimeoutException) {
                LicenseApiResponse.Outage(
                    message = VexronLicenseMessages.SERVER_UNAVAILABLE,
                    isNoInternet = false
                )
            } catch (_: IOException) {
                LicenseApiResponse.Outage(
                    message = VexronLicenseMessages.SERVER_UNAVAILABLE,
                    isNoInternet = false
                )
            } catch (_: Throwable) {
                LicenseApiResponse.Outage(
                    message = VexronLicenseMessages.SERVER_UNAVAILABLE,
                    isNoInternet = false
                )
            } finally {
                connection?.disconnect()
            }
        }
}

sealed interface LicenseGateState {
    data class Checking(val message: String = "Verifying your Vexron license...") : LicenseGateState

    data class Locked(
        val errorMessage: String? = null,
        val expiryInfo: String? = null,
        val canRetryVerify: Boolean = false,
        val isSubmitting: Boolean = false,
        val hasSavedKey: Boolean = false
    ) : LicenseGateState

    data class Activated(
        val expiresAtSec: Long,
        val lastVerifiedWallSec: Long,
        val justActivatedMessage: String? = null
    ) : LicenseGateState
}

class LicenseManager(
    private val storage: LicenseStorage,
    private val apiClient: LicenseApiClient,
    private val deviceIdentityProvider: DeviceIdentityProvider,
    private val networkAvailabilityProvider: NetworkAvailabilityProvider,
    private val clock: LicenseClock = SystemLicenseClock,
    private val integrityVerifier: IntegrityVerifier = PassThroughIntegrityVerifier
) {
    private val _state = MutableStateFlow<LicenseGateState>(LicenseGateState.Checking())
    val state: StateFlow<LicenseGateState> = _state.asStateFlow()

    val isOnlineFlow: StateFlow<Boolean> = networkAvailabilityProvider.isOnlineFlow

    private val verifyMutex = Mutex()

    /**
     * In-memory authorization check backed strictly by live server confirmation and
     * runtime integrity verification. Cached timestamps or offline state never grant access.
     */
    fun isAuthorized(): Boolean =
        integrityVerifier.verify().isTrusted && _state.value is LicenseGateState.Activated

    /**
     * Mandatory online verification executed on app startup and every foreground return.
     * Clears stale errors first, waits for server confirmation, and preserves encrypted saved keys
     * across temporary network/server outages.
     */
    suspend fun verifyOnStartupOrResume(showCheckingWhenLocked: Boolean = true) {
        verifyMutex.withLock {
            val integrity = integrityVerifier.verify()
            if (integrity is IntegrityStatus.Compromised) {
                _state.value = LicenseGateState.Locked(
                    errorMessage = integrity.reason,
                    expiryInfo = null,
                    canRetryVerify = false,
                    hasSavedKey = false
                )
                return
            }

            val cached = storage.readActive()
            if (cached == null) {
                val expiredNote = storage.readLastExpiredAt()?.let { formatExpiredNote(it) }
                _state.value = LicenseGateState.Locked(
                    errorMessage = null,
                    expiryInfo = expiredNote,
                    canRetryVerify = false,
                    hasSavedKey = false
                )
                return
            }

            if (showCheckingWhenLocked && _state.value !is LicenseGateState.Activated) {
                _state.value = LicenseGateState.Checking("Verifying saved Vexron license...")
            }

            if (!networkAvailabilityProvider.isOnline()) {
                _state.value = LicenseGateState.Locked(
                    errorMessage = VexronLicenseMessages.NO_INTERNET,
                    expiryInfo = formatExpiryNote(cached.expiresAtSec, clock.wallTimeSeconds()),
                    canRetryVerify = true,
                    hasSavedKey = true
                )
                return
            }

            val identity = deviceIdentityProvider.getDeviceIdentity()
            if (identity is DeviceIdentityResult.Unavailable) {
                _state.value = LicenseGateState.Locked(
                    errorMessage = identity.reason,
                    expiryInfo = formatExpiryNote(cached.expiresAtSec, clock.wallTimeSeconds()),
                    canRetryVerify = false,
                    hasSavedKey = true
                )
                return
            }
            val deviceHash = (identity as DeviceIdentityResult.Available).hashedDeviceId

            if (cached.deviceHash != null && cached.deviceHash != deviceHash) {
                storage.clearActive()
                _state.value = LicenseGateState.Locked(
                    errorMessage = VexronLicenseMessages.DEVICE_LIMIT_REACHED,
                    expiryInfo = null,
                    canRetryVerify = false,
                    hasSavedKey = false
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
                    val previousWelcome = (_state.value as? LicenseGateState.Activated)?.justActivatedMessage
                    _state.value = LicenseGateState.Activated(
                        expiresAtSec = resp.expiresAtSec,
                        lastVerifiedWallSec = nowWall,
                        justActivatedMessage = previousWelcome
                    )
                }

                is LicenseApiResponse.Rejected -> {
                    val expiredStamp = resp.expiredAtSec ?: if (resp.code == "EXPIRED") cached.expiresAtSec else null
                    storage.clearActive(expiredAtSec = expiredStamp)
                    _state.value = LicenseGateState.Locked(
                        errorMessage = mapRejectionMessage(resp.code, resp.message),
                        expiryInfo = expiredStamp?.let { formatExpiredNote(it) },
                        canRetryVerify = false,
                        hasSavedKey = false
                    )
                }

                is LicenseApiResponse.Outage -> {
                    val msg = if (resp.isNoInternet || !networkAvailabilityProvider.isOnline()) {
                        VexronLicenseMessages.NO_INTERNET
                    } else {
                        VexronLicenseMessages.SERVER_UNAVAILABLE
                    }
                    _state.value = LicenseGateState.Locked(
                        errorMessage = msg,
                        expiryInfo = formatExpiryNote(cached.expiresAtSec, clock.wallTimeSeconds()),
                        canRetryVerify = true,
                        hasSavedKey = true
                    )
                }
            }
        }
    }

    suspend fun activateKey(rawKey: String) {
        verifyMutex.withLock {
            val integrity = integrityVerifier.verify()
            if (integrity is IntegrityStatus.Compromised) {
                _state.value = LicenseGateState.Locked(
                    errorMessage = integrity.reason,
                    expiryInfo = null,
                    canRetryVerify = false,
                    hasSavedKey = false
                )
                return
            }

            val cleanKey = rawKey.trim().uppercase()
            val prevLocked = _state.value as? LicenseGateState.Locked
            val prevExpiryInfo = prevLocked?.expiryInfo
            val hasSaved = storage.readActive() != null

            if (cleanKey.isBlank()) {
                _state.value = LicenseGateState.Locked(
                    errorMessage = VexronLicenseMessages.INVALID_KEY,
                    expiryInfo = prevExpiryInfo,
                    canRetryVerify = hasSaved,
                    hasSavedKey = hasSaved
                )
                return
            }

            if (!networkAvailabilityProvider.isOnline()) {
                _state.value = LicenseGateState.Locked(
                    errorMessage = VexronLicenseMessages.NO_INTERNET,
                    expiryInfo = prevExpiryInfo,
                    canRetryVerify = hasSaved,
                    isSubmitting = false,
                    hasSavedKey = hasSaved
                )
                return
            }

            _state.value = LicenseGateState.Locked(
                errorMessage = null,
                expiryInfo = prevExpiryInfo,
                canRetryVerify = false,
                isSubmitting = true,
                hasSavedKey = hasSaved
            )

            val identity = deviceIdentityProvider.getDeviceIdentity()
            if (identity is DeviceIdentityResult.Unavailable) {
                _state.value = LicenseGateState.Locked(
                    errorMessage = identity.reason,
                    expiryInfo = prevExpiryInfo,
                    canRetryVerify = hasSaved,
                    isSubmitting = false,
                    hasSavedKey = hasSaved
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
                        justActivatedMessage = VexronLicenseMessages.ACTIVATION_SUCCESS
                    )
                }

                is LicenseApiResponse.Rejected -> {
                    val mappedMessage = mapRejectionMessage(resp.code, resp.message)
                    if (resp.code == "EXPIRED" || resp.code == "REVOKED" || resp.code == "DEVICE_MISMATCH") {
                        storage.clearActive(expiredAtSec = resp.expiredAtSec)
                    }
                    val stillHasSaved = storage.readActive() != null
                    _state.value = LicenseGateState.Locked(
                        errorMessage = mappedMessage,
                        expiryInfo = resp.expiredAtSec?.let { formatExpiredNote(it) } ?: prevExpiryInfo,
                        canRetryVerify = stillHasSaved,
                        isSubmitting = false,
                        hasSavedKey = stillHasSaved
                    )
                }

                is LicenseApiResponse.Outage -> {
                    val msg = if (resp.isNoInternet || !networkAvailabilityProvider.isOnline()) {
                        VexronLicenseMessages.NO_INTERNET
                    } else {
                        VexronLicenseMessages.SERVER_UNAVAILABLE
                    }
                    _state.value = LicenseGateState.Locked(
                        errorMessage = msg,
                        expiryInfo = prevExpiryInfo,
                        canRetryVerify = hasSaved,
                        isSubmitting = false,
                        hasSavedKey = hasSaved
                    )
                }
            }
        }
    }

    fun acknowledgeActivationBanner() {
        val current = _state.value
        if (current is LicenseGateState.Activated && current.justActivatedMessage != null) {
            _state.value = current.copy(justActivatedMessage = null)
        }
    }

    fun release() {
        networkAvailabilityProvider.release()
    }

    private fun mapRejectionMessage(code: String, serverMessage: String): String = when (code.uppercase()) {
        "INVALID_KEY", "NOT_FOUND", "NOT_ACTIVATED" -> VexronLicenseMessages.INVALID_KEY
        "EXPIRED" -> VexronLicenseMessages.EXPIRED_KEY
        "REVOKED" -> VexronLicenseMessages.REVOKED_KEY
        "DEVICE_MISMATCH", "DEVICE_LIMIT_REACHED" -> VexronLicenseMessages.DEVICE_LIMIT_REACHED
        else -> serverMessage.ifBlank { VexronLicenseMessages.INVALID_KEY }
    }

    companion object {
        const val PERIODIC_VERIFY_INTERVAL_MS = 10L * 60_000L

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
                deviceIdentityProvider = AndroidDeviceIdentityProvider(appCtx),
                networkAvailabilityProvider = AndroidNetworkMonitor(appCtx),
                integrityVerifier = AndroidAppIntegrityChecker(appCtx)
            )
        }
    }
}
