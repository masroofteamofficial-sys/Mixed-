package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class ExchangeCredentialStatus(
    val spotDemoConfigured: Boolean = false,
    val spotApiKeyMasked: String = "",
    val futuresDemoConfigured: Boolean = false,
    val futuresApiKeyMasked: String = "",
    val spotLiveConfigured: Boolean = false,
    val spotLiveApiKeyMasked: String = "",
    val futuresLiveConfigured: Boolean = false,
    val futuresLiveApiKeyMasked: String = "",
    val ipRestrictedConfirmed: Boolean = false,
    val liveIpRestrictedConfirmed: Boolean = false,
    val liveWithdrawalsDisabledConfirmed: Boolean = false,
    val withdrawalDisabledConfirmed: Boolean = true,
    val demoAdapterVendor: String = "BINANCE",
    val liveAdapterVendor: String = "BINANCE",
    val demoCustomEndpoint: String = "",
    val liveCustomEndpoint: String = "",
    val demoPassphraseConfigured: Boolean = false,
    val livePassphraseConfigured: Boolean = false
)

data class DecryptedApiPair(
    val apiKey: String,
    val apiSecret: String,
    val passphrase: String? = null
)

/**
 * Encrypts Binance Demo & Live credentials in strictly separated per-user slots using Android KeyStore AES-256-GCM.
 * Each authenticated userId maps to an isolated KeyStore alias and SharedPreferences file so users never share local keys.
 * Secrets are never written to Firestore, logs, analytics, or UI state, and Demo/Live keys are never mixed.
 */
class SecretVault(
    context: Context,
    userId: String
) {
    init {
        require(userId.isNotBlank()) { "Authenticated userId is required for vault isolation." }
    }

    private val appContext = context.applicationContext
    private val userScopeHash = sha256Short(userId.trim())
    internal val prefsName: String = "${PREFS_PREFIX}$userScopeHash"
    private val keyAlias: String = "${KEY_ALIAS_PREFIX}$userScopeHash"
    private val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encryptString(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val buffer = ByteBuffer.allocate(4 + iv.size + encrypted.size)
        buffer.putInt(iv.size)
        buffer.put(iv)
        buffer.put(encrypted)
        return Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
    }

    private fun decryptString(cipherTextBase64: String?): String? {
        if (cipherTextBase64.isNullOrBlank()) return null
        return try {
            val raw = Base64.decode(cipherTextBase64, Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(raw)
            val ivSize = buffer.int
            if (ivSize !in 12..16) return null
            val iv = ByteArray(ivSize)
            buffer.get(iv)
            val encrypted = ByteArray(buffer.remaining())
            buffer.get(encrypted)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun saveSpotDemoCredentials(
        apiKey: String,
        apiSecret: String,
        ipRestricted: Boolean,
        passphrase: String = "",
        adapterVendor: String = "BINANCE",
        customEndpoint: String = ""
    ) {
        val cleanKey = apiKey.trim()
        val cleanSecret = apiSecret.trim()
        val cleanEndpoint = customEndpoint.trim()
        require(cleanKey.length >= 8 && cleanSecret.length >= 8) {
            "API Key and Secret must each be at least 8 characters."
        }
        require(isValidEndpointForEnv(cleanEndpoint, isLive = false)) {
            "Demo adapter endpoint cannot point to Live production URLs."
        }
        val editor = prefs.edit()
            .putString(KEY_SPOT_API, encryptString(cleanKey))
            .putString(KEY_SPOT_SECRET, encryptString(cleanSecret))
            .putString(KEY_SPOT_MASK, maskKey(cleanKey))
            .putBoolean(KEY_IP_RESTRICTED, ipRestricted)
            .putString(KEY_DEMO_ADAPTER_VENDOR, adapterVendor)
            .putString(KEY_DEMO_CUSTOM_ENDPOINT, cleanEndpoint)
        if (passphrase.trim().isNotEmpty()) {
            editor.putString(KEY_DEMO_PASSPHRASE, encryptString(passphrase.trim()))
        } else {
            editor.remove(KEY_DEMO_PASSPHRASE)
        }
        editor.apply()
    }

    fun saveFuturesDemoCredentials(
        apiKey: String,
        apiSecret: String,
        ipRestricted: Boolean,
        passphrase: String = "",
        adapterVendor: String = "BINANCE",
        customEndpoint: String = ""
    ) {
        val cleanKey = apiKey.trim()
        val cleanSecret = apiSecret.trim()
        val cleanEndpoint = customEndpoint.trim()
        require(cleanKey.length >= 8 && cleanSecret.length >= 8) {
            "API Key and Secret must each be at least 8 characters."
        }
        require(isValidEndpointForEnv(cleanEndpoint, isLive = false)) {
            "Demo adapter endpoint cannot point to Live production URLs."
        }
        val editor = prefs.edit()
            .putString(KEY_FUTURES_API, encryptString(cleanKey))
            .putString(KEY_FUTURES_SECRET, encryptString(cleanSecret))
            .putString(KEY_FUTURES_MASK, maskKey(cleanKey))
            .putBoolean(KEY_IP_RESTRICTED, ipRestricted)
            .putString(KEY_DEMO_ADAPTER_VENDOR, adapterVendor)
            .putString(KEY_DEMO_CUSTOM_ENDPOINT, cleanEndpoint)
        if (passphrase.trim().isNotEmpty()) {
            editor.putString(KEY_DEMO_PASSPHRASE, encryptString(passphrase.trim()))
        } else {
            editor.remove(KEY_DEMO_PASSPHRASE)
        }
        editor.apply()
    }

    fun saveSpotLiveCredentials(
        apiKey: String,
        apiSecret: String,
        ipRestricted: Boolean,
        withdrawalsDisabled: Boolean,
        passphrase: String = "",
        adapterVendor: String = "BINANCE",
        customEndpoint: String = ""
    ) {
        val cleanKey = apiKey.trim()
        val cleanSecret = apiSecret.trim()
        val cleanEndpoint = customEndpoint.trim()
        require(cleanKey.length >= 8 && cleanSecret.length >= 8) {
            "Live API Key and Secret must each be at least 8 characters."
        }
        require(isValidEndpointForEnv(cleanEndpoint, isLive = true)) {
            "Live adapter endpoint cannot point to Demo or Testnet URLs."
        }
        val editor = prefs.edit()
            .putString(KEY_SPOT_LIVE_API, encryptString(cleanKey))
            .putString(KEY_SPOT_LIVE_SECRET, encryptString(cleanSecret))
            .putString(KEY_SPOT_LIVE_MASK, maskKey(cleanKey))
            .putBoolean(KEY_LIVE_IP_RESTRICTED, ipRestricted)
            .putBoolean(KEY_LIVE_WITHDRAWALS_DISABLED, withdrawalsDisabled)
            .putString(KEY_LIVE_ADAPTER_VENDOR, adapterVendor)
            .putString(KEY_LIVE_CUSTOM_ENDPOINT, cleanEndpoint)
        if (passphrase.trim().isNotEmpty()) {
            editor.putString(KEY_LIVE_PASSPHRASE, encryptString(passphrase.trim()))
        } else {
            editor.remove(KEY_LIVE_PASSPHRASE)
        }
        editor.apply()
    }

    fun saveFuturesLiveCredentials(
        apiKey: String,
        apiSecret: String,
        ipRestricted: Boolean,
        withdrawalsDisabled: Boolean,
        passphrase: String = "",
        adapterVendor: String = "BINANCE",
        customEndpoint: String = ""
    ) {
        val cleanKey = apiKey.trim()
        val cleanSecret = apiSecret.trim()
        val cleanEndpoint = customEndpoint.trim()
        require(cleanKey.length >= 8 && cleanSecret.length >= 8) {
            "Live API Key and Secret must each be at least 8 characters."
        }
        require(isValidEndpointForEnv(cleanEndpoint, isLive = true)) {
            "Live adapter endpoint cannot point to Demo or Testnet URLs."
        }
        val editor = prefs.edit()
            .putString(KEY_FUTURES_LIVE_API, encryptString(cleanKey))
            .putString(KEY_FUTURES_LIVE_SECRET, encryptString(cleanSecret))
            .putString(KEY_FUTURES_LIVE_MASK, maskKey(cleanKey))
            .putBoolean(KEY_LIVE_IP_RESTRICTED, ipRestricted)
            .putBoolean(KEY_LIVE_WITHDRAWALS_DISABLED, withdrawalsDisabled)
            .putString(KEY_LIVE_ADAPTER_VENDOR, adapterVendor)
            .putString(KEY_LIVE_CUSTOM_ENDPOINT, cleanEndpoint)
        if (passphrase.trim().isNotEmpty()) {
            editor.putString(KEY_LIVE_PASSPHRASE, encryptString(passphrase.trim()))
        } else {
            editor.remove(KEY_LIVE_PASSPHRASE)
        }
        editor.apply()
    }

    fun saveLiveSafetyFlags(ipRestricted: Boolean, withdrawalsDisabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_LIVE_IP_RESTRICTED, ipRestricted)
            .putBoolean(KEY_LIVE_WITHDRAWALS_DISABLED, withdrawalsDisabled)
            .apply()
    }

    fun getSpotDemoCredentials(): DecryptedApiPair? {
        val k = decryptString(prefs.getString(KEY_SPOT_API, null))
        val s = decryptString(prefs.getString(KEY_SPOT_SECRET, null))
        val p = decryptString(prefs.getString(KEY_DEMO_PASSPHRASE, null))
        return if (!k.isNullOrBlank() && !s.isNullOrBlank()) DecryptedApiPair(k, s, p) else null
    }

    fun getFuturesDemoCredentials(): DecryptedApiPair? {
        val k = decryptString(prefs.getString(KEY_FUTURES_API, null))
        val s = decryptString(prefs.getString(KEY_FUTURES_SECRET, null))
        val p = decryptString(prefs.getString(KEY_DEMO_PASSPHRASE, null))
        return if (!k.isNullOrBlank() && !s.isNullOrBlank()) DecryptedApiPair(k, s, p) else null
    }

    fun getSpotLiveCredentials(): DecryptedApiPair? {
        val k = decryptString(prefs.getString(KEY_SPOT_LIVE_API, null))
        val s = decryptString(prefs.getString(KEY_SPOT_LIVE_SECRET, null))
        val p = decryptString(prefs.getString(KEY_LIVE_PASSPHRASE, null))
        return if (!k.isNullOrBlank() && !s.isNullOrBlank()) DecryptedApiPair(k, s, p) else null
    }

    fun getFuturesLiveCredentials(): DecryptedApiPair? {
        val k = decryptString(prefs.getString(KEY_FUTURES_LIVE_API, null))
        val s = decryptString(prefs.getString(KEY_FUTURES_LIVE_SECRET, null))
        val p = decryptString(prefs.getString(KEY_LIVE_PASSPHRASE, null))
        return if (!k.isNullOrBlank() && !s.isNullOrBlank()) DecryptedApiPair(k, s, p) else null
    }

    fun clearSpotDemoCredentials() {
        prefs.edit()
            .remove(KEY_SPOT_API)
            .remove(KEY_SPOT_SECRET)
            .remove(KEY_SPOT_MASK)
            .apply()
    }

    fun clearFuturesDemoCredentials() {
        prefs.edit()
            .remove(KEY_FUTURES_API)
            .remove(KEY_FUTURES_SECRET)
            .remove(KEY_FUTURES_MASK)
            .apply()
    }

    fun clearSpotLiveCredentials() {
        prefs.edit()
            .remove(KEY_SPOT_LIVE_API)
            .remove(KEY_SPOT_LIVE_SECRET)
            .remove(KEY_SPOT_LIVE_MASK)
            .apply()
    }

    fun clearFuturesLiveCredentials() {
        prefs.edit()
            .remove(KEY_FUTURES_LIVE_API)
            .remove(KEY_FUTURES_LIVE_SECRET)
            .remove(KEY_FUTURES_LIVE_MASK)
            .apply()
    }

    fun getStatus(): ExchangeCredentialStatus {
        val spotMask = prefs.getString(KEY_SPOT_MASK, "").orEmpty()
        val futuresMask = prefs.getString(KEY_FUTURES_MASK, "").orEmpty()
        val spotLiveMask = prefs.getString(KEY_SPOT_LIVE_MASK, "").orEmpty()
        val futuresLiveMask = prefs.getString(KEY_FUTURES_LIVE_MASK, "").orEmpty()
        return ExchangeCredentialStatus(
            spotDemoConfigured = spotMask.isNotEmpty() && getSpotDemoCredentials() != null,
            spotApiKeyMasked = spotMask,
            futuresDemoConfigured = futuresMask.isNotEmpty() && getFuturesDemoCredentials() != null,
            futuresApiKeyMasked = futuresMask,
            spotLiveConfigured = spotLiveMask.isNotEmpty() && getSpotLiveCredentials() != null,
            spotLiveApiKeyMasked = spotLiveMask,
            futuresLiveConfigured = futuresLiveMask.isNotEmpty() && getFuturesLiveCredentials() != null,
            futuresLiveApiKeyMasked = futuresLiveMask,
            ipRestrictedConfirmed = prefs.getBoolean(KEY_IP_RESTRICTED, false),
            liveIpRestrictedConfirmed = prefs.getBoolean(KEY_LIVE_IP_RESTRICTED, false),
            liveWithdrawalsDisabledConfirmed = prefs.getBoolean(KEY_LIVE_WITHDRAWALS_DISABLED, false),
            withdrawalDisabledConfirmed = true,
            demoAdapterVendor = prefs.getString(KEY_DEMO_ADAPTER_VENDOR, "BINANCE").orEmpty().ifBlank { "BINANCE" },
            liveAdapterVendor = prefs.getString(KEY_LIVE_ADAPTER_VENDOR, "BINANCE").orEmpty().ifBlank { "BINANCE" },
            demoCustomEndpoint = prefs.getString(KEY_DEMO_CUSTOM_ENDPOINT, "").orEmpty(),
            liveCustomEndpoint = prefs.getString(KEY_LIVE_CUSTOM_ENDPOINT, "").orEmpty(),
            demoPassphraseConfigured = !prefs.getString(KEY_DEMO_PASSPHRASE, null).isNullOrBlank(),
            livePassphraseConfigured = !prefs.getString(KEY_LIVE_PASSPHRASE, null).isNullOrBlank()
        )
    }

    fun clearAllCredentials() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS_PREFIX = "mixmasti_binance_aes_key_"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_PREFIX = "mixmasti_encrypted_vault_"
        private const val KEY_SPOT_API = "spot_api_enc"
        private const val KEY_SPOT_SECRET = "spot_secret_enc"
        private const val KEY_SPOT_MASK = "spot_mask"
        private const val KEY_FUTURES_API = "futures_api_enc"
        private const val KEY_FUTURES_SECRET = "futures_secret_enc"
        private const val KEY_FUTURES_MASK = "futures_mask"
        private const val KEY_SPOT_LIVE_API = "spot_live_api_enc"
        private const val KEY_SPOT_LIVE_SECRET = "spot_live_secret_enc"
        private const val KEY_SPOT_LIVE_MASK = "spot_live_mask"
        private const val KEY_FUTURES_LIVE_API = "futures_live_api_enc"
        private const val KEY_FUTURES_LIVE_SECRET = "futures_live_secret_enc"
        private const val KEY_FUTURES_LIVE_MASK = "futures_live_mask"
        private const val KEY_IP_RESTRICTED = "ip_restricted"
        private const val KEY_LIVE_IP_RESTRICTED = "live_ip_restricted"
        private const val KEY_LIVE_WITHDRAWALS_DISABLED = "live_withdrawals_disabled"
        private const val KEY_DEMO_PASSPHRASE = "demo_passphrase_enc"
        private const val KEY_LIVE_PASSPHRASE = "live_passphrase_enc"
        private const val KEY_DEMO_ADAPTER_VENDOR = "demo_adapter_vendor"
        private const val KEY_LIVE_ADAPTER_VENDOR = "live_adapter_vendor"
        private const val KEY_DEMO_CUSTOM_ENDPOINT = "demo_custom_endpoint"
        private const val KEY_LIVE_CUSTOM_ENDPOINT = "live_custom_endpoint"

        fun isValidEndpointForEnv(endpointUrl: String, isLive: Boolean): Boolean {
            val clean = endpointUrl.trim().lowercase()
            if (clean.isEmpty()) return true
            if (!clean.startsWith("https://")) return false
            return if (isLive) {
                !clean.contains("demo") && !clean.contains("testnet")
            } else {
                !clean.contains("://api.binance.com") && !clean.contains("://fapi.binance.com")
            }
        }

        internal fun sha256Short(raw: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
            return digest.take(12).joinToString("") { "%02x".format(it) }
        }

        fun maskKey(key: String): String {
            if (key.length <= 8) return "****"
            return "${key.take(4)}••••••••${key.takeLast(4)}"
        }

        fun redactSecrets(raw: String): String {
            return raw
                .replace(Regex("(signature=)[A-Za-z0-9]+"), "$1[REDACTED]")
                .replace(Regex("(X-MBX-APIKEY[:=]\\s*)[A-Za-z0-9]+"), "$1[REDACTED]")
        }
    }
}
