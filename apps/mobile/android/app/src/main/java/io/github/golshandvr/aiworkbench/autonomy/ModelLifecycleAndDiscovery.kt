package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.util.UUID

/**
 * Provider Connection Editing, Dependency-Aware Deletion, Automatic Model Discovery,
 * Free-Model Classification, and Structured Model Testing Framework (v4.9.0).
 *
 * Strictly separates provider-advertised metadata from experimentally verified test results.
 */
enum class PricingTier(val wire: String, val label: String) {
    FREE("free", "Free"),
    PAID("paid", "Paid"),
    FREE_TIER_LIMITED("free_tier_limited", "Free Tier / Limited"),
    UNKNOWN("unknown", "Unknown Pricing"),
    UNAVAILABLE("unavailable", "Unavailable"),
    ;

    companion object {
        fun parse(raw: String): PricingTier = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: UNKNOWN
    }
}

enum class CatalogAvailability(val wire: String) {
    AVAILABLE("available"),
    STALE("stale"),
    UNAVAILABLE("unavailable"),
    ;

    companion object {
        fun parse(raw: String): CatalogAvailability = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: AVAILABLE
    }
}

data class DiscoveredModel(
    val providerId: String,
    val modelId: String,
    val displayName: String,
    val endpointUrl: String,
    val contextWindow: Int = 0,
    val maxOutputTokens: Int = 0,
    val pricingTier: PricingTier = PricingTier.UNKNOWN,
    val inputPricePerMillionUsd: Double? = null,
    val outputPricePerMillionUsd: Double? = null,
    val pricingSource: String = "unverified",
    val freeConfidence: KnowledgeConfidence = KnowledgeConfidence.LOW,
    val knownLimits: String = "",
    val advertisedVision: CapabilityState = CapabilityState.UNKNOWN,
    val advertisedToolCalling: CapabilityState = CapabilityState.UNKNOWN,
    val advertisedStructuredOutput: CapabilityState = CapabilityState.UNKNOWN,
    val availability: CatalogAvailability = CatalogAvailability.AVAILABLE,
    val accessTested: Boolean = false,
    val discoveredAt: String = State.nowUtc(),
    val lastRefreshedAt: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "provider_id" to providerId,
        "model_id" to modelId,
        "display_name" to displayName,
        "endpoint_url" to endpointUrl,
        "context_window" to contextWindow.toLong(),
        "max_output_tokens" to maxOutputTokens.toLong(),
        "pricing_tier" to pricingTier.wire,
        "input_price_per_million_usd" to inputPricePerMillionUsd,
        "output_price_per_million_usd" to outputPricePerMillionUsd,
        "pricing_source" to pricingSource,
        "free_confidence" to freeConfidence.wire,
        "known_limits" to knownLimits,
        "advertised_vision" to advertisedVision.wire,
        "advertised_tool_calling" to advertisedToolCalling.wire,
        "advertised_structured_output" to advertisedStructuredOutput.wire,
        "availability" to availability.wire,
        "access_tested" to accessTested,
        "discovered_at" to discoveredAt,
        "last_refreshed_at" to lastRefreshedAt,
    )

    companion object {
        fun fromMap(m: Obj): DiscoveredModel = DiscoveredModel(
            providerId = Json.str(m["provider_id"]),
            modelId = Json.str(m["model_id"]),
            displayName = Json.str(m["display_name"]).ifEmpty { Json.str(m["model_id"]) },
            endpointUrl = Json.str(m["endpoint_url"]),
            contextWindow = Json.int(m["context_window"]),
            maxOutputTokens = Json.int(m["max_output_tokens"]),
            pricingTier = PricingTier.parse(Json.str(m["pricing_tier"])),
            inputPricePerMillionUsd = (m["input_price_per_million_usd"] as? Number)?.toDouble(),
            outputPricePerMillionUsd = (m["output_price_per_million_usd"] as? Number)?.toDouble(),
            pricingSource = Json.str(m["pricing_source"]).ifEmpty { "unverified" },
            freeConfidence = KnowledgeConfidence.parse(Json.str(m["free_confidence"])),
            knownLimits = Json.str(m["known_limits"]),
            advertisedVision = CapabilityState.parse(Json.str(m["advertised_vision"])),
            advertisedToolCalling = CapabilityState.parse(Json.str(m["advertised_tool_calling"])),
            advertisedStructuredOutput = CapabilityState.parse(Json.str(m["advertised_structured_output"])),
            availability = CatalogAvailability.parse(Json.str(m["availability"])),
            accessTested = (m["access_tested"] as? Boolean) ?: false,
            discoveredAt = Json.str(m["discovered_at"]),
            lastRefreshedAt = Json.str(m["last_refreshed_at"]),
        )
    }
}

data class DiscoveryResult(
    val ok: Boolean,
    val providerId: String,
    val discovered: List<DiscoveredModel> = emptyList(),
    val supportsDiscoveryEndpoint: Boolean = true,
    val message: String = "",
    val errorClass: ModelTestErrorClass = ModelTestErrorClass.NONE,
)

interface ProviderDiscoveryAdapter {
    fun supports(format: ApiFormat): Boolean
    fun discover(provider: ProviderConnection, apiKey: String, transport: HttpTransport): DiscoveryResult
}

class OpenAiCompatibleDiscoveryAdapter : ProviderDiscoveryAdapter {
    override fun supports(format: ApiFormat): Boolean = format == ApiFormat.OPENAI_COMPATIBLE

    override fun discover(provider: ProviderConnection, apiKey: String, transport: HttpTransport): DiscoveryResult {
        val base = ProviderUrlNormalizer.normalizeBaseUrl(provider.baseUrl)
        val headers = LinkedHashMap<String, String>().apply {
            if (apiKey.isNotBlank()) put("Authorization", "Bearer $apiKey")
            put("Accept", "application/json")
            putAll(provider.customHeaders)
        }
        return try {
            val resp = transport.execute(HttpRequestSpec("GET", "$base/models", headers, connectTimeoutMs = 12_000, readTimeoutMs = 15_000))
            if (resp.statusCode !in 200..299) {
                return DiscoveryResult(
                    ok = false,
                    providerId = provider.id,
                    message = "Model catalog endpoint returned HTTP ${resp.statusCode}: ${LogRedactor.redact(resp.body.take(180))}",
                    errorClass = ModelErrorClassifier.classifyHttp(resp.statusCode, resp.body),
                )
            }
            val parsed = Json.parseObj(resp.body)
            val dataList = Json.list(parsed["data"]).ifEmpty { Json.list(parsed["models"]) }
            val models = dataList.mapNotNull { item ->
                val obj = Json.obj(item)
                val id = Json.str(obj["id"]).ifEmpty { Json.str(obj["name"]) }
                if (id.isEmpty()) return@mapNotNull null
                val display = Json.str(obj["name"]).ifEmpty { id }
                val ctx = Json.int(obj["context_length"]).takeIf { it > 0 } ?: Json.int(obj["context_window"])
                val pricingObj = Json.obj(obj["pricing"])
                val promptPrice = pricingObj["prompt"]?.toString()?.trim()?.toDoubleOrNull()?.let { it * 1_000_000.0 }
                val compPrice = pricingObj["completion"]?.toString()?.trim()?.toDoubleOrNull()?.let { it * 1_000_000.0 }

                val (tier, conf, limits, src) = classifyPricing(id, provider.baseUrl, promptPrice, compPrice)
                val arch = Json.obj(obj["architecture"])
                val modality = Json.str(arch["modality"]).lowercase(Locale.US)
                val advVision = if (modality.contains("image")) CapabilityState.SUPPORTED else CapabilityState.UNKNOWN
                val supportedParams = Json.strs(obj["supported_parameters"]).map { it.lowercase(Locale.US) }
                val advTools = if ("tools" in supportedParams) CapabilityState.SUPPORTED else CapabilityState.UNKNOWN
                val advJson = if ("response_format" in supportedParams || "structured_outputs" in supportedParams) CapabilityState.SUPPORTED else CapabilityState.UNKNOWN

                DiscoveredModel(
                    providerId = provider.id,
                    modelId = id,
                    displayName = display,
                    endpointUrl = provider.baseUrl,
                    contextWindow = ctx,
                    pricingTier = tier,
                    inputPricePerMillionUsd = promptPrice,
                    outputPricePerMillionUsd = compPrice,
                    pricingSource = src,
                    freeConfidence = conf,
                    knownLimits = limits,
                    advertisedVision = advVision,
                    advertisedToolCalling = advTools,
                    advertisedStructuredOutput = advJson,
                    availability = CatalogAvailability.AVAILABLE,
                )
            }
            DiscoveryResult(
                ok = true,
                providerId = provider.id,
                discovered = models,
                message = "Discovered ${models.size} model(s) from ${provider.name}. Select which models to register.",
            )
        } catch (e: Exception) {
            DiscoveryResult(
                ok = false,
                providerId = provider.id,
                message = LogRedactor.redact(e.message ?: e.javaClass.simpleName),
                errorClass = if (e is LlmException) ModelErrorClassifier.fromLlmException(e) else ModelTestErrorClass.PROVIDER_UNAVAILABLE,
            )
        }
    }

    private data class PricingMeta(val tier: PricingTier, val conf: KnowledgeConfidence, val limits: String, val source: String)

    private fun classifyPricing(id: String, baseUrl: String, inPrice: Double?, outPrice: Double?): PricingMeta {
        val lowerId = id.lowercase(Locale.US)
        val lowerUrl = baseUrl.lowercase(Locale.US)
        if (lowerUrl.contains("127.0.0.1") || lowerUrl.contains("localhost") || lowerUrl.contains("192.168.") || lowerUrl.contains("11434")) {
            return PricingMeta(PricingTier.FREE, KnowledgeConfidence.HIGH, "Local runtime (limited by device/LAN hardware)", "local_endpoint")
        }
        if (inPrice != null && outPrice != null) {
            return if (inPrice == 0.0 && outPrice == 0.0) {
                PricingMeta(
                    PricingTier.FREE_TIER_LIMITED,
                    KnowledgeConfidence.HIGH,
                    "Zero advertised token price; subject to provider rate limits and daily quotas.",
                    "provider_catalog_pricing",
                )
            } else {
                PricingMeta(PricingTier.PAID, KnowledgeConfidence.HIGH, "Paid per-token pricing advertised by provider.", "provider_catalog_pricing")
            }
        }
        if (lowerId.endsWith(":free") || lowerId.contains("-free")) {
            return PricingMeta(
                PricingTier.FREE_TIER_LIMITED,
                KnowledgeConfidence.MEDIUM,
                "Advertised free variant; rate limits and account eligibility may apply.",
                "model_id_suffix",
            )
        }
        return PricingMeta(PricingTier.UNKNOWN, KnowledgeConfidence.LOW, "Pricing not advertised by provider endpoint.", "unverified")
    }
}

class GeminiDiscoveryAdapter : ProviderDiscoveryAdapter {
    override fun supports(format: ApiFormat): Boolean = format == ApiFormat.GEMINI

    override fun discover(provider: ProviderConnection, apiKey: String, transport: HttpTransport): DiscoveryResult {
        val base = ProviderUrlNormalizer.normalizeBaseUrl(provider.baseUrl)
        val url = if (apiKey.isNotBlank()) "$base/models?key=$apiKey" else "$base/models"
        return try {
            val resp = transport.execute(HttpRequestSpec("GET", url, mapOf("Accept" to "application/json"), connectTimeoutMs = 12_000, readTimeoutMs = 15_000))
            if (resp.statusCode !in 200..299) {
                return DiscoveryResult(
                    ok = false,
                    providerId = provider.id,
                    message = "Gemini catalog returned HTTP ${resp.statusCode}",
                    errorClass = ModelErrorClassifier.classifyHttp(resp.statusCode, resp.body),
                )
            }
            val parsed = Json.parseObj(resp.body)
            val models = Json.list(parsed["models"]).mapNotNull { item ->
                val obj = Json.obj(item)
                val methods = Json.strs(obj["supportedGenerationMethods"])
                if ("generateContent" !in methods) return@mapNotNull null
                val rawName = Json.str(obj["name"]).removePrefix("models/")
                if (rawName.isEmpty()) return@mapNotNull null
                val display = Json.str(obj["displayName"]).ifEmpty { rawName }
                val ctx = Json.int(obj["inputTokenLimit"])
                val maxOut = Json.int(obj["outputTokenLimit"])
                DiscoveredModel(
                    providerId = provider.id,
                    modelId = rawName,
                    displayName = display,
                    endpointUrl = provider.baseUrl,
                    contextWindow = ctx,
                    maxOutputTokens = maxOut,
                    pricingTier = PricingTier.FREE_TIER_LIMITED,
                    pricingSource = "gemini_api_tier",
                    freeConfidence = KnowledgeConfidence.MEDIUM,
                    knownLimits = "Google AI Studio offers a rate-limited free tier on eligible accounts; paid billing lifts limits.",
                    availability = CatalogAvailability.AVAILABLE,
                )
            }
            DiscoveryResult(true, provider.id, models, true, "Discovered ${models.size} Gemini model(s).")
        } catch (e: Exception) {
            DiscoveryResult(false, provider.id, message = LogRedactor.redact(e.message ?: e.javaClass.simpleName), errorClass = ModelTestErrorClass.PROVIDER_UNAVAILABLE)
        }
    }
}

class AnthropicDiscoveryAdapter : ProviderDiscoveryAdapter {
    override fun supports(format: ApiFormat): Boolean = format == ApiFormat.ANTHROPIC

    override fun discover(provider: ProviderConnection, apiKey: String, transport: HttpTransport): DiscoveryResult {
        val base = ProviderUrlNormalizer.normalizeBaseUrl(provider.baseUrl)
        val headers = LinkedHashMap<String, String>().apply {
            if (apiKey.isNotBlank()) put("x-api-key", apiKey)
            put("anthropic-version", "2023-06-01")
            put("Accept", "application/json")
        }
        return try {
            val resp = transport.execute(HttpRequestSpec("GET", "$base/models", headers, connectTimeoutMs = 12_000, readTimeoutMs = 15_000))
            if (resp.statusCode !in 200..299) {
                return DiscoveryResult(
                    ok = false,
                    providerId = provider.id,
                    supportsDiscoveryEndpoint = resp.statusCode != 404,
                    message = "Anthropic /models returned HTTP ${resp.statusCode}. You can register models manually.",
                    errorClass = ModelErrorClassifier.classifyHttp(resp.statusCode, resp.body),
                )
            }
            val parsed = Json.parseObj(resp.body)
            val models = Json.list(parsed["data"]).mapNotNull { item ->
                val obj = Json.obj(item)
                val id = Json.str(obj["id"])
                if (id.isEmpty()) return@mapNotNull null
                DiscoveredModel(
                    providerId = provider.id,
                    modelId = id,
                    displayName = Json.str(obj["display_name"]).ifEmpty { id },
                    endpointUrl = provider.baseUrl,
                    pricingTier = PricingTier.PAID,
                    pricingSource = "anthropic_api",
                    freeConfidence = KnowledgeConfidence.HIGH,
                    availability = CatalogAvailability.AVAILABLE,
                )
            }
            DiscoveryResult(true, provider.id, models, true, "Discovered ${models.size} Anthropic model(s).")
        } catch (e: Exception) {
            DiscoveryResult(false, provider.id, supportsDiscoveryEndpoint = false, message = LogRedactor.redact(e.message ?: e.javaClass.simpleName), errorClass = ModelTestErrorClass.PROVIDER_UNAVAILABLE)
        }
    }
}

class ModelCatalogStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<DiscoveredModel> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["models"]).map { DiscoveredModel.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    /**
     * Merges a fresh catalog refresh for [providerId] while preserving historical models:
     * models that disappeared from the remote list are marked STALE instead of deleted.
     */
    fun mergeRefresh(providerId: String, fresh: List<DiscoveredModel>): List<DiscoveredModel> = synchronized(lock) {
        val existing = loadAll()
        val freshIds = fresh.map { it.modelId }.toSet()
        val otherProviders = existing.filter { it.providerId != providerId }
        val staleOld = existing
            .filter { it.providerId == providerId && it.modelId !in freshIds }
            .map { it.copy(availability = CatalogAvailability.STALE, lastRefreshedAt = State.nowUtc()) }
        val merged = otherProviders + fresh + staleOld
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "models" to merged.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
        merged
    }

    fun filter(
        providerId: String? = null,
        freeOnly: Boolean = false,
        visionOnly: Boolean = false,
        toolCallingOnly: Boolean = false,
        minContext: Int = 0,
        verifiedOnly: Boolean = false,
    ): List<DiscoveredModel> = loadAll().filter { m ->
        (providerId == null || m.providerId == providerId) &&
            (!freeOnly || m.pricingTier in setOf(PricingTier.FREE, PricingTier.FREE_TIER_LIMITED)) &&
            (!visionOnly || m.advertisedVision == CapabilityState.SUPPORTED) &&
            (!toolCallingOnly || m.advertisedToolCalling == CapabilityState.SUPPORTED) &&
            (minContext <= 0 || m.contextWindow >= minContext) &&
            (!verifiedOnly || m.accessTested)
    }
}

object ModelDiscoveryService {
    private val adapters: List<ProviderDiscoveryAdapter> = listOf(
        OpenAiCompatibleDiscoveryAdapter(),
        GeminiDiscoveryAdapter(),
        AnthropicDiscoveryAdapter(),
    )

    fun discover(provider: ProviderConnection, secrets: SecretStore, transport: HttpTransport = UrlConnectionHttpTransport()): DiscoveryResult {
        val adapter = adapters.firstOrNull { it.supports(provider.format) }
            ?: return DiscoveryResult(false, provider.id, supportsDiscoveryEndpoint = false, message = "No discovery adapter for ${provider.format.wire}; register models manually.")
        val key = secrets.get(provider.id).orEmpty()
        return adapter.discover(provider, key, transport)
    }
}

// --- Structured Model Connection & Capability Testing ---

enum class ModelTestKind(val wire: String) {
    CONNECTIVITY("connectivity"),
    TEXT_GENERATION("text_generation"),
    TOOL_CALLING("tool_calling"),
    STRUCTURED_OUTPUT("structured_output"),
    VISION_INPUT("vision_input"),
    STREAMING("streaming"),
    ;

    companion object {
        fun parse(raw: String): ModelTestKind = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: TEXT_GENERATION
    }
}

enum class ModelTestStatus(val wire: String) {
    PASSED("passed"),
    FAILED("failed"),
    UNSUPPORTED("unsupported"),
    NOT_TESTED("not_tested"),
    INCONCLUSIVE("inconclusive"),
    ;

    companion object {
        fun parse(raw: String): ModelTestStatus = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: NOT_TESTED
    }
}

enum class ModelTestErrorClass(val wire: String) {
    NONE("none"),
    AUTH_ERROR("auth_error"),
    PERMISSION_DENIED("permission_denied"),
    MODEL_NOT_FOUND("model_not_found"),
    INVALID_ENDPOINT("invalid_endpoint"),
    INVALID_REQUEST("invalid_request"),
    RATE_LIMITED("rate_limited"),
    INSUFFICIENT_CREDITS("insufficient_credits"),
    PROVIDER_UNAVAILABLE("provider_unavailable"),
    UNSUPPORTED_FEATURE("unsupported_feature"),
    CONTEXT_LIMIT("context_limit"),
    TIMEOUT("timeout"),
    UNKNOWN("unknown"),
    ;

    companion object {
        fun parse(raw: String): ModelTestErrorClass = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: UNKNOWN
    }
}

object ModelErrorClassifier {
    fun classifyHttp(code: Int, rawBody: String): ModelTestErrorClass {
        val lower = rawBody.lowercase(Locale.US)
        return when {
            code == 401 -> ModelTestErrorClass.AUTH_ERROR
            code == 403 -> ModelTestErrorClass.PERMISSION_DENIED
            code == 404 && (lower.contains("model") || lower.contains("not found")) -> ModelTestErrorClass.MODEL_NOT_FOUND
            code == 404 -> ModelTestErrorClass.INVALID_ENDPOINT
            code == 402 -> ModelTestErrorClass.INSUFFICIENT_CREDITS
            code == 429 -> ModelTestErrorClass.RATE_LIMITED
            code == 400 && (lower.contains("tool") || lower.contains("function") || lower.contains("unsupported")) -> ModelTestErrorClass.UNSUPPORTED_FEATURE
            code == 400 && (lower.contains("context") || lower.contains("token")) -> ModelTestErrorClass.CONTEXT_LIMIT
            code == 400 -> ModelTestErrorClass.INVALID_REQUEST
            code >= 500 -> ModelTestErrorClass.PROVIDER_UNAVAILABLE
            else -> ModelTestErrorClass.UNKNOWN
        }
    }

    fun fromLlmException(e: LlmException): ModelTestErrorClass {
        if (e.httpCode > 0) return classifyHttp(e.httpCode, e.message.orEmpty())
        val lower = e.message.orEmpty().lowercase(Locale.US)
        return when (e.kind) {
            LlmErrorKind.AUTH_FAILED -> ModelTestErrorClass.AUTH_ERROR
            LlmErrorKind.RATE_LIMITED -> ModelTestErrorClass.RATE_LIMITED
            LlmErrorKind.INSUFFICIENT_CREDITS -> ModelTestErrorClass.INSUFFICIENT_CREDITS
            LlmErrorKind.TIMEOUT -> ModelTestErrorClass.TIMEOUT
            LlmErrorKind.CONTEXT_LENGTH -> ModelTestErrorClass.CONTEXT_LIMIT
            LlmErrorKind.PROVIDER_OUTAGE, LlmErrorKind.NETWORK_ERROR -> ModelTestErrorClass.PROVIDER_UNAVAILABLE
            LlmErrorKind.CONFIGURATION_ERROR -> ModelTestErrorClass.INVALID_ENDPOINT
            LlmErrorKind.INVALID_RESPONSE -> if (lower.contains("model")) ModelTestErrorClass.MODEL_NOT_FOUND else ModelTestErrorClass.UNKNOWN
        }
    }
}

data class ModelTestReport(
    val id: String = "MTR-${UUID.randomUUID().toString().take(8)}",
    val providerId: String,
    val modelProfileId: String,
    val modelId: String,
    val endpointUrl: String,
    val testKind: ModelTestKind,
    val status: ModelTestStatus,
    val errorClass: ModelTestErrorClass = ModelTestErrorClass.NONE,
    val durationMs: Long = 0L,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val estimatedCostUsd: Double = 0.0,
    val evidence: String = "",
    val confidence: KnowledgeConfidence = KnowledgeConfidence.VERIFIED,
    val timestamp: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "provider_id" to providerId,
        "model_profile_id" to modelProfileId,
        "model_id" to modelId,
        "endpoint_url" to endpointUrl,
        "test_kind" to testKind.wire,
        "status" to status.wire,
        "error_class" to errorClass.wire,
        "duration_ms" to durationMs,
        "input_tokens" to inputTokens.toLong(),
        "output_tokens" to outputTokens.toLong(),
        "estimated_cost_usd" to estimatedCostUsd,
        "evidence" to evidence,
        "confidence" to confidence.wire,
        "timestamp" to timestamp,
    )

    companion object {
        fun fromMap(m: Obj): ModelTestReport = ModelTestReport(
            id = Json.str(m["id"]),
            providerId = Json.str(m["provider_id"]),
            modelProfileId = Json.str(m["model_profile_id"]),
            modelId = Json.str(m["model_id"]),
            endpointUrl = Json.str(m["endpoint_url"]),
            testKind = ModelTestKind.parse(Json.str(m["test_kind"])),
            status = ModelTestStatus.parse(Json.str(m["status"])),
            errorClass = ModelTestErrorClass.parse(Json.str(m["error_class"])),
            durationMs = (m["duration_ms"] as? Number)?.toLong() ?: 0L,
            inputTokens = Json.int(m["input_tokens"]),
            outputTokens = Json.int(m["output_tokens"]),
            estimatedCostUsd = (m["estimated_cost_usd"] as? Number)?.toDouble() ?: 0.0,
            evidence = Json.str(m["evidence"]),
            confidence = KnowledgeConfidence.parse(Json.str(m["confidence"])),
            timestamp = Json.str(m["timestamp"]),
        )
    }
}

class ModelTestStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<ModelTestReport> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["reports"]).map { ModelTestReport.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    fun record(report: ModelTestReport): ModelTestReport = synchronized(lock) {
        val next = (loadAll() + report).takeLast(300)
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "reports" to next.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
        report
    }

    fun latestForProfile(modelProfileId: String): List<ModelTestReport> =
        loadAll().filter { it.modelProfileId == modelProfileId }.takeLast(10)
}

object ModelTestRunner {
    /** Lightweight low-token text generation probe (minimizes cost). */
    fun runBasicTextTest(
        provider: ProviderConnection,
        profile: ModelProfile,
        gateway: LlmGateway,
        testStore: ModelTestStore? = null,
        capabilityStore: CapabilityRegistryStore? = null,
    ): ModelTestReport {
        val t0 = System.currentTimeMillis()
        val report = try {
            val resp = gateway.complete(
                provider = provider,
                profile = profile.copy(maxTokens = 32),
                request = LlmRequest(
                    projectId = "model-test",
                    agentId = "model-tester",
                    messages = listOf(LlmMessage("user", "Reply with exactly: OK")),
                    connectTimeoutMs = 10_000,
                    readTimeoutMs = 15_000,
                ),
            )
            val elapsed = System.currentTimeMillis() - t0
            val ok = resp.content.isNotBlank()
            capabilityStore?.let { cs ->
                val prev = cs.lookup(provider.id, profile.modelId, provider.baseUrl)
                    ?: ModelCapabilityProfile(provider.id, profile.modelId, provider.baseUrl)
                cs.upsert(prev.copy(textIO = if (ok) CapabilityState.SUPPORTED else CapabilityState.UNKNOWN, verificationSource = "probed"))
            }
            ModelTestReport(
                providerId = provider.id,
                modelProfileId = profile.id,
                modelId = profile.modelId,
                endpointUrl = provider.baseUrl,
                testKind = ModelTestKind.TEXT_GENERATION,
                status = if (ok) ModelTestStatus.PASSED else ModelTestStatus.INCONCLUSIVE,
                durationMs = elapsed,
                inputTokens = resp.inputTokens,
                outputTokens = resp.outputTokens,
                estimatedCostUsd = resp.usageRecord?.estimatedCostUsd ?: 0.0,
                evidence = "Received ${resp.content.length} char(s) in ${elapsed}ms",
            )
        } catch (e: LlmException) {
            val elapsed = System.currentTimeMillis() - t0
            val errCls = ModelErrorClassifier.fromLlmException(e)
            ModelTestReport(
                providerId = provider.id,
                modelProfileId = profile.id,
                modelId = profile.modelId,
                endpointUrl = provider.baseUrl,
                testKind = ModelTestKind.TEXT_GENERATION,
                status = if (errCls == ModelTestErrorClass.UNSUPPORTED_FEATURE) ModelTestStatus.UNSUPPORTED else ModelTestStatus.FAILED,
                errorClass = errCls,
                durationMs = elapsed,
                evidence = if (errCls == ModelTestErrorClass.MODEL_NOT_FOUND) "Model '${profile.modelId}' was not found on ${provider.name} (HTTP 404). Tap 'Discover Available Models' to pick a valid model ID. Raw: ${LogRedactor.redact(e.message.orEmpty().take(120))}" else LogRedactor.redact(e.message.orEmpty().take(200)),
            )
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - t0
            ModelTestReport(
                providerId = provider.id,
                modelProfileId = profile.id,
                modelId = profile.modelId,
                endpointUrl = provider.baseUrl,
                testKind = ModelTestKind.TEXT_GENERATION,
                status = ModelTestStatus.FAILED,
                errorClass = ModelTestErrorClass.UNKNOWN,
                durationMs = elapsed,
                evidence = LogRedactor.redact(e.message ?: e.javaClass.simpleName),
            )
        }
        testStore?.record(report)
        return report
    }
}

// --- Dependency-Aware Editing & Deletion Check ---

data class DependencyImpact(
    val dependentModelProfileIds: List<String> = emptyList(),
    val dependentAgentIds: List<String> = emptyList(),
    val isDefaultManager: Boolean = false,
    val activeMissionIds: List<String> = emptyList(),
) {
    val hasActiveDependencies: Boolean
        get() = dependentModelProfileIds.isNotEmpty() || dependentAgentIds.isNotEmpty() || isDefaultManager || activeMissionIds.isNotEmpty()

    fun summary(): String = buildString {
        if (dependentModelProfileIds.isNotEmpty()) append("${dependentModelProfileIds.size} model profile(s); ")
        if (dependentAgentIds.isNotEmpty()) append("${dependentAgentIds.size} worker template(s); ")
        if (isDefaultManager) append("default Project Manager model; ")
        if (activeMissionIds.isNotEmpty()) append("${activeMissionIds.size} active mission(s); ")
    }.trim().trimEnd(';')
}

object ConfigDependencyChecker {
    fun checkProviderDeletion(
        providerId: String,
        config: GlobalAutonomyConfig,
        activeMissions: List<MissionState> = emptyList(),
    ): DependencyImpact {
        val models = config.modelProfiles.filter { it.providerId == providerId }
        val modelIds = models.map { it.id }.toSet()
        val agents = config.agentTemplates.filter { it.modelProfileId in modelIds }.map { it.id }
        val isPm = config.defaultManagerProfileId in modelIds
        val missions = activeMissions.filter { it.status == MissionStatus.ACTIVE && it.lastWorkerModelId in models.map { m -> m.modelId } }.map { it.missionId }
        return DependencyImpact(models.map { it.id }, agents, isPm, missions)
    }

    fun checkModelDeletion(
        modelProfileId: String,
        config: GlobalAutonomyConfig,
        activeMissions: List<MissionState> = emptyList(),
    ): DependencyImpact {
        val prof = config.modelProfiles.firstOrNull { it.id == modelProfileId }
        val agents = config.agentTemplates.filter { it.modelProfileId == modelProfileId }.map { it.id }
        val isPm = config.defaultManagerProfileId == modelProfileId
        val missions = activeMissions.filter { it.status == MissionStatus.ACTIVE && prof != null && it.lastWorkerModelId == prof.modelId }.map { it.missionId }
        return DependencyImpact(emptyList(), agents, isPm, missions)
    }
}
