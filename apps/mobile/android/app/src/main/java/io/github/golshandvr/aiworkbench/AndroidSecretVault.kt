package io.github.golshandvr.aiworkbench

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.golshandvr.aiworkbench.autonomy.SecretStore
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore-backed [SecretStore] (ADR-010).
 *
 * Uses a non-exportable AES-256-GCM key stored in AndroidKeyStore. Each provider
 * API key is encrypted with a fresh 12-byte IV and stored as ciphertext only in
 * private SharedPreferences. Never logged or included in project JSON/bundles.
 */
class AndroidSecretVault(context: Context) : SecretStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun masterKey(): SecretKey = synchronized(KEY_LOCK) {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return@synchronized it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        gen.generateKey()
    }

    override fun put(secretId: String, secretValue: String) {
        val id = secretId.trim()
        val v = secretValue.trim()
        require(id.isNotEmpty()) { "secretId required" }
        require(v.isNotEmpty()) { "API key cannot be empty" }
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, masterKey()) }
        val blob = cipher.iv + cipher.doFinal(v.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(PREF_PREFIX + id, Base64.encodeToString(blob, Base64.NO_WRAP)).apply()
    }

    override fun get(secretId: String): String? {
        val b64 = prefs.getString(PREF_PREFIX + secretId.trim(), null) ?: return null
        return try {
            val blob = Base64.decode(b64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORM).apply {
                init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, blob, 0, 12))
            }
            String(cipher.doFinal(blob, 12, blob.size - 12), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    override fun has(secretId: String): Boolean = !get(secretId).isNullOrBlank()

    override fun remove(secretId: String) {
        prefs.edit().remove(PREF_PREFIX + secretId.trim()).apply()
    }

    override fun allSecretValues(): Collection<String> {
        val out = ArrayList<String>()
        for (k in prefs.all.keys) {
            if (k.startsWith(PREF_PREFIX)) {
                get(k.removePrefix(PREF_PREFIX))?.let { out.add(it) }
            }
        }
        return out
    }

    companion object {
        private val KEY_LOCK = Any()
        private const val PREFS_NAME = "aiwb_provider_secrets"
        private const val KEY_ALIAS = "aiwb-provider-master-v1"
        private const val PREF_PREFIX = "k_"
        private const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
