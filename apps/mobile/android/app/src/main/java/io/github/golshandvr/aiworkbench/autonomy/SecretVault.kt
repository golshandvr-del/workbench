package io.github.golshandvr.aiworkbench.autonomy

import java.util.concurrent.ConcurrentHashMap

/**
 * Abstraction for secure provider API key storage.
 *
 * On Android devices, [AndroidSecretVault] backs this with AES-256-GCM encryption
 * using a non-exportable key in Android Keystore.
 *
 * Security disclosure: BYOK API keys stored on an Android client are protected at rest
 * by Android Keystore, never logged, and never injected into worker prompts. However,
 * because API calls originate directly from the phone, a rooted device with runtime
 * memory inspection could still observe decrypted keys during an active HTTPS request.
 */
interface SecretStore {
    fun put(secretId: String, secretValue: String)
    fun get(secretId: String): String?
    fun has(secretId: String): Boolean
    fun remove(secretId: String)
    fun allSecretValues(): Collection<String>
}

class InMemorySecretStore : SecretStore {
    private val map = ConcurrentHashMap<String, String>()

    override fun put(secretId: String, secretValue: String) {
        val v = secretValue.trim()
        require(secretId.isNotBlank()) { "secretId required" }
        require(v.isNotEmpty()) { "secret value cannot be empty" }
        map[secretId] = v
    }

    override fun get(secretId: String): String? = map[secretId]
    override fun has(secretId: String): Boolean = map.containsKey(secretId)
    override fun remove(secretId: String) { map.remove(secretId) }
    override fun allSecretValues(): Collection<String> = map.values.toList()
}

/**
 * Redacts API keys and bearer tokens before any text is written to logs, events,
 * error messages, or worker prompts.
 */
object LogRedactor {
    private val PATTERNS = listOf(
        Regex("""sk-[A-Za-z0-9_\-]{12,}"""),
        Regex("""ghp_[A-Za-z0-9]{16,}"""),
        Regex("""github_pat_[A-Za-z0-9_]{16,}"""),
        Regex("""AIza[0-9A-Za-z_\-]{20,}"""),
        Regex("""(?i)(Bearer\s+)[A-Za-z0-9._\-]{12,}"""),
        Regex("""(?i)(x-api-key["':=\s]+)[A-Za-z0-9._\-]{10,}"""),
    )

    fun redact(text: String, extraSecrets: Collection<String> = emptyList()): String {
        var out = text
        for (secret in extraSecrets) {
            if (secret.length >= 6) {
                out = out.replace(secret, "[REDACTED_KEY]")
            }
        }
        for (re in PATTERNS) {
            out = re.replace(out) { m ->
                if (m.groupValues.size > 1 && m.groupValues[1].isNotEmpty()) {
                    m.groupValues[1] + "[REDACTED_KEY]"
                } else {
                    "[REDACTED_KEY]"
                }
            }
        }
        return out
    }
}
