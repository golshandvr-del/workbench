package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.util.UUID

/**
 * Centralized Model & Tool Capability Registry, Asynchronous Human Assistance Queue
 * (including full Image Generation Request workflow with binary format validation),
 * and Notification Preferences (v4.8.0).
 */
enum class CapabilityState(val wire: String) {
    SUPPORTED("supported"),
    UNSUPPORTED("unsupported"),
    UNKNOWN("unknown"),
    ;

    companion object {
        fun parse(raw: String): CapabilityState = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: UNKNOWN
    }
}

enum class CapabilityKey(val wire: String) {
    TEXT_IO("text_io"),
    VISION_INPUT("vision_input"),
    IMAGE_GENERATION("image_generation"),
    FILE_INPUT("file_input"),
    STRUCTURED_OUTPUT("structured_output"),
    TOOL_CALLING("tool_calling"),
    STREAMING("streaming"),
}

data class ModelCapabilityProfile(
    val providerId: String,
    val modelId: String,
    val endpointUrl: String,
    val textIO: CapabilityState = CapabilityState.SUPPORTED,
    val visionInput: CapabilityState = CapabilityState.UNKNOWN,
    val imageGeneration: CapabilityState = CapabilityState.UNKNOWN,
    val fileInput: CapabilityState = CapabilityState.UNKNOWN,
    val structuredOutput: CapabilityState = CapabilityState.UNKNOWN,
    val toolCalling: CapabilityState = CapabilityState.UNKNOWN,
    val streaming: CapabilityState = CapabilityState.UNKNOWN,
    val contextWindowTokens: Int = 0, // 0 = unknown
    val verificationSource: String = "declared", // declared | probed | runtime_observed
    val verifiedAt: String = State.nowUtc(),
) {
    fun stateOf(key: CapabilityKey): CapabilityState = when (key) {
        CapabilityKey.TEXT_IO -> textIO
        CapabilityKey.VISION_INPUT -> visionInput
        CapabilityKey.IMAGE_GENERATION -> imageGeneration
        CapabilityKey.FILE_INPUT -> fileInput
        CapabilityKey.STRUCTURED_OUTPUT -> structuredOutput
        CapabilityKey.TOOL_CALLING -> toolCalling
        CapabilityKey.STREAMING -> streaming
    }

    fun toMap(): Obj = linkedMapOf(
        "provider_id" to providerId,
        "model_id" to modelId,
        "endpoint_url" to endpointUrl,
        "text_io" to textIO.wire,
        "vision_input" to visionInput.wire,
        "image_generation" to imageGeneration.wire,
        "file_input" to fileInput.wire,
        "structured_output" to structuredOutput.wire,
        "tool_calling" to toolCalling.wire,
        "streaming" to streaming.wire,
        "context_window_tokens" to contextWindowTokens.toLong(),
        "verification_source" to verificationSource,
        "verified_at" to verifiedAt,
    )

    companion object {
        fun fromMap(m: Obj): ModelCapabilityProfile = ModelCapabilityProfile(
            providerId = Json.str(m["provider_id"]),
            modelId = Json.str(m["model_id"]),
            endpointUrl = Json.str(m["endpoint_url"]),
            textIO = CapabilityState.parse(Json.str(m["text_io"])),
            visionInput = CapabilityState.parse(Json.str(m["vision_input"])),
            imageGeneration = CapabilityState.parse(Json.str(m["image_generation"])),
            fileInput = CapabilityState.parse(Json.str(m["file_input"])),
            structuredOutput = CapabilityState.parse(Json.str(m["structured_output"])),
            toolCalling = CapabilityState.parse(Json.str(m["tool_calling"])),
            streaming = CapabilityState.parse(Json.str(m["streaming"])),
            contextWindowTokens = Json.int(m["context_window_tokens"]),
            verificationSource = Json.str(m["verification_source"]).ifEmpty { "declared" },
            verifiedAt = Json.str(m["verified_at"]),
        )
    }
}

class CapabilityRegistryStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<ModelCapabilityProfile> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["capabilities"]).map { ModelCapabilityProfile.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    fun lookup(providerId: String, modelId: String, endpointUrl: String): ModelCapabilityProfile? =
        loadAll().firstOrNull { it.providerId == providerId && it.modelId == modelId && it.endpointUrl == endpointUrl }

    fun upsert(profile: ModelCapabilityProfile): ModelCapabilityProfile = synchronized(lock) {
        val all = loadAll()
        val stamped = profile.copy(verifiedAt = State.nowUtc())
        val next = if (all.any { it.providerId == stamped.providerId && it.modelId == stamped.modelId && it.endpointUrl == stamped.endpointUrl }) {
            all.map {
                if (it.providerId == stamped.providerId && it.modelId == stamped.modelId && it.endpointUrl == stamped.endpointUrl) stamped else it
            }
        } else {
            all + stamped
        }
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "capabilities" to next.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
        stamped
    }
}

object CapabilityRouter {
    /**
     * Selects compatible (ProviderConnection, ModelProfile) candidates for a required capability.
     * Refuses models explicitly marked UNSUPPORTED; prefers explicitly SUPPORTED over UNKNOWN.
     */
    fun selectForCapability(
        config: GlobalAutonomyConfig,
        registry: List<ModelCapabilityProfile>,
        required: CapabilityKey,
        requireExplicitSupport: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): List<Pair<ProviderConnection, ModelProfile>> {
        val base = ProviderRouter.buildCandidates(config, config.defaultManagerProfileId, nowMs)
        val capMap = registry.associateBy { Triple(it.providerId, it.modelId, it.endpointUrl) }

        val supported = ArrayList<Pair<ProviderConnection, ModelProfile>>()
        val unknown = ArrayList<Pair<ProviderConnection, ModelProfile>>()
        for (pair in base) {
            val (prov, prof) = pair
            val state = capMap[Triple(prov.id, prof.modelId, prov.baseUrl)]?.stateOf(required) ?: CapabilityState.UNKNOWN
            when (state) {
                CapabilityState.SUPPORTED -> supported.add(pair)
                CapabilityState.UNKNOWN -> if (!requireExplicitSupport) unknown.add(pair)
                CapabilityState.UNSUPPORTED -> Unit // never route to explicitly unsupported model
            }
        }
        return supported + unknown
    }
}

// --- Asynchronous Human Assistance Queue ---

enum class AssistanceCategory(val wire: String, val label: String) {
    IMAGE_GENERATION("image_generation", "Image Generation"),
    DESIGN_DECISION("design_decision", "Design Decision"),
    ARCHITECTURAL_APPROVAL("architectural_approval", "Architectural Approval"),
    MISSING_INFO("missing_info", "Missing Project Info"),
    API_CREDENTIAL("api_credential", "API Credential Setup"),
    PERMISSION_APPROVAL("permission_approval", "Permission Approval"),
    DEPENDENCY_APPROVAL("dependency_approval", "Dependency Approval"),
    PUBLISHING_APPROVAL("publishing_approval", "Publishing Approval"),
    OTHER("other", "Human Assistance"),
    ;

    companion object {
        fun parse(raw: String): AssistanceCategory = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: OTHER
    }
}

enum class AssistancePriority(val wire: String, val blockingByDefault: Boolean) {
    P0("P0", true),
    P1("P1", false),
    P2("P2", false),
    P3("P3", false),
    ;

    companion object {
        fun parse(raw: String): AssistancePriority = entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) } ?: P1
    }
}

enum class AssistanceStatus(val wire: String) {
    PENDING("pending"),
    RESOLVED("resolved"),
    DISMISSED("dismissed"),
    ;

    companion object {
        fun parse(raw: String): AssistanceStatus = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: PENDING
    }
}

data class HumanAssistanceRequest(
    val id: String = "REQ-${UUID.randomUUID().toString().take(8)}",
    val projectId: String,
    val missionId: String = "",
    val category: AssistanceCategory,
    val priority: AssistancePriority = AssistancePriority.P1,
    val title: String,
    val description: String,
    val preparedInstructions: String = "",
    val canContinueWithoutResponse: Boolean = !priority.blockingByDefault,
    val suggestedFallback: String = "",
    val expectedImpactOfDelay: String = "",
    val targetAssetPath: String = "",
    val requiredDimensions: String = "",
    val requiredFormat: String = "",
    val status: AssistanceStatus = AssistanceStatus.PENDING,
    val responseText: String = "",
    val suppliedArtifactPath: String = "",
    val createdAt: String = State.nowUtc(),
    val resolvedAt: String = "",
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "project_id" to projectId,
        "mission_id" to missionId,
        "category" to category.wire,
        "priority" to priority.wire,
        "title" to title,
        "description" to description,
        "prepared_instructions" to preparedInstructions,
        "can_continue_without_response" to canContinueWithoutResponse,
        "suggested_fallback" to suggestedFallback,
        "expected_impact_of_delay" to expectedImpactOfDelay,
        "target_asset_path" to targetAssetPath,
        "required_dimensions" to requiredDimensions,
        "required_format" to requiredFormat,
        "status" to status.wire,
        "response_text" to responseText,
        "supplied_artifact_path" to suppliedArtifactPath,
        "created_at" to createdAt,
        "resolved_at" to resolvedAt,
    )

    companion object {
        fun fromMap(m: Obj): HumanAssistanceRequest = HumanAssistanceRequest(
            id = Json.str(m["id"]),
            projectId = Json.str(m["project_id"]),
            missionId = Json.str(m["mission_id"]),
            category = AssistanceCategory.parse(Json.str(m["category"])),
            priority = AssistancePriority.parse(Json.str(m["priority"])),
            title = Json.str(m["title"]),
            description = Json.str(m["description"]),
            preparedInstructions = Json.str(m["prepared_instructions"]),
            canContinueWithoutResponse = (m["can_continue_without_response"] as? Boolean) ?: true,
            suggestedFallback = Json.str(m["suggested_fallback"]),
            expectedImpactOfDelay = Json.str(m["expected_impact_of_delay"]),
            targetAssetPath = Json.str(m["target_asset_path"]),
            requiredDimensions = Json.str(m["required_dimensions"]),
            requiredFormat = Json.str(m["required_format"]),
            status = AssistanceStatus.parse(Json.str(m["status"])),
            responseText = Json.str(m["response_text"]),
            suppliedArtifactPath = Json.str(m["supplied_artifact_path"]),
            createdAt = Json.str(m["created_at"]),
            resolvedAt = Json.str(m["resolved_at"]),
        )
    }
}

class HumanAssistanceQueueStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<HumanAssistanceRequest> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["requests"]).map { HumanAssistanceRequest.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    private fun saveAll(items: List<HumanAssistanceRequest>) {
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "requests" to items.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
    }

    fun enqueue(req: HumanAssistanceRequest): HumanAssistanceRequest = synchronized(lock) {
        val all = loadAll()
        saveAll(all + req)
        req
    }

    fun pending(): List<HumanAssistanceRequest> =
        loadAll().filter { it.status == AssistanceStatus.PENDING }
            .sortedWith(compareBy<HumanAssistanceRequest> { it.priority.ordinal }.thenBy { it.createdAt })

    fun blockingPending(): List<HumanAssistanceRequest> =
        pending().filter { it.priority == AssistancePriority.P0 || !it.canContinueWithoutResponse }

    fun resolve(requestId: String, responseText: String, suppliedArtifactPath: String = ""): HumanAssistanceRequest = synchronized(lock) {
        val all = loadAll()
        val target = all.firstOrNull { it.id == requestId }
            ?: throw IllegalArgumentException("Assistance request '$requestId' not found")
        val resolved = target.copy(
            status = AssistanceStatus.RESOLVED,
            responseText = responseText,
            suppliedArtifactPath = suppliedArtifactPath,
            resolvedAt = State.nowUtc(),
        )
        saveAll(all.map { if (it.id == requestId) resolved else it })
        resolved
    }

    /** Creates a non-blocking P1 image generation request with a ready-to-paste prompt and placeholder fallback. */
    fun enqueueImageRequest(
        projectId: String,
        missionId: String,
        assetPath: String,
        prompt: String,
        dimensions: String = "512x512",
        format: String = "PNG",
        transparentBackground: Boolean = false,
        style: String = "clean flat vector",
    ): HumanAssistanceRequest {
        val fullPrompt = buildString {
            append(prompt)
            append(" | Dimensions: $dimensions | Format: $format | Style: $style")
            if (transparentBackground) append(" | Transparent background required")
        }
        return enqueue(
            HumanAssistanceRequest(
                projectId = projectId,
                missionId = missionId,
                category = AssistanceCategory.IMAGE_GENERATION,
                priority = AssistancePriority.P1,
                title = "Image asset needed: $assetPath",
                description = "No authorized image-generation model is configured. Generate this asset externally and attach it when convenient.",
                preparedInstructions = fullPrompt,
                canContinueWithoutResponse = true,
                suggestedFallback = "Use a neutral placeholder drawable until the final image is attached.",
                expectedImpactOfDelay = "Non-blocking: coding continues using placeholder.",
                targetAssetPath = assetPath,
                requiredDimensions = dimensions,
                requiredFormat = format,
            ),
        )
    }

    /** Validates image file magic bytes (PNG / JPEG / WEBP) before resolving an image assistance request. */
    fun attachAndValidateImage(requestId: String, imageFile: File): Pair<Boolean, String> {
        if (!imageFile.isFile || imageFile.length() < 12L) {
            return false to "Image file does not exist or is too small (${imageFile.length()} bytes)."
        }
        val header = ByteArray(12)
        imageFile.inputStream().use { it.read(header) }
        val isPng = header[0] == 0x89.toByte() && header[1] == 0x50.toByte() && header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        val isJpg = header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
        val isWebp = header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() && header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        if (!isPng && !isJpg && !isWebp) {
            return false to "Unsupported or invalid image binary header (expected PNG, JPEG, or WEBP)."
        }
        val detected = when {
            isPng -> "PNG"
            isJpg -> "JPEG"
            else -> "WEBP"
        }
        resolve(requestId, "Validated $detected image (${imageFile.length()} bytes)", imageFile.absolutePath)
        return true to "Validated $detected image and resolved request $requestId."
    }

    fun pendingBatchSummary(): String {
        val list = pending()
        if (list.isEmpty()) return "No pending human assistance requests."
        val p0 = list.count { it.priority == AssistancePriority.P0 }
        val nonBlock = list.size - p0
        return "${list.size} pending request(s): $p0 blocking (P0), $nonBlock non-blocking (P1–P3)."
    }
}

data class NotificationPreferences(
    val notifyMissionCompleted: Boolean = true,
    val notifyFailuresAndRegressions: Boolean = true,
    val notifyBlockingApprovals: Boolean = true,
    val batchNonBlockingAssistance: Boolean = true,
    val notifyQuotaWarnings: Boolean = true,
)
