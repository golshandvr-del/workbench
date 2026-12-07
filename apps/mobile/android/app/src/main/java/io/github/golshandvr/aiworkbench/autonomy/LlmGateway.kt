package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.UUID

/**
 * Multi-provider LLM Gateway (ADR-010).
 *
 * Routes all model inference through a single gateway so workers never access raw
 * credentials, tracks token usage & estimated costs, supports OpenAI-compatible,
 * Anthropic, and Gemini API formats, parses SSE streaming where supported, and
 * classifies/retries transient errors without corrupting project state.
 */
data class LlmImageAttachment(
    val mimeType: String,
    val base64Data: String,
    val displayName: String = "",
)

data class LlmMessage(
    val role: String, // system | user | assistant | tool
    val content: String,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val toolCalls: List<LlmToolCall> = emptyList(),
    val images: List<LlmImageAttachment> = emptyList(),
)

data class LlmToolSpec(
    val name: String,
    val description: String,
    val parametersSchema: Obj,
)

data class LlmToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
    val thoughtSignature: String? = null,
) {
    fun argumentsObj(): Obj = try {
        Json.parseObj(argumentsJson.ifBlank { "{}" })
    } catch (_: Exception) {
        LinkedHashMap()
    }
}

object ProviderUrlNormalizer {
    private val endpointSuffixes = listOf(
        "/chat/completions",
        "/completions",
        "/responses",
        "/messages",
        "/models",
    )

    /** Strips accidental full-endpoint suffixes (e.g. '/chat/completions') so Base URLs work for /models, /auth/key, and chat. */
    fun normalizeBaseUrl(raw: String): String {
        var url = raw.trim().trimEnd('/')
        var changed = true
        while (changed) {
            changed = false
            val lower = url.lowercase(Locale.US)
            for (suffix in endpointSuffixes) {
                if (lower.endsWith(suffix)) {
                    url = url.substring(0, url.length - suffix.length).trimEnd('/')
                    changed = true
                    break
                }
            }
        }
        return url
    }
}

data class LlmRequest(
    val projectId: String,
    val taskId: String = "",
    val agentId: String = "",
    val attemptId: String = "",
    val messages: List<LlmMessage>,
    val tools: List<LlmToolSpec> = emptyList(),
    val jsonMode: Boolean = false,
    val stream: Boolean = false,
    val maxTokensOverride: Int? = null,
    val connectTimeoutMs: Int = 20_000,
    val readTimeoutMs: Int = 90_000,
)

data class LlmResponse(
    val content: String,
    val toolCalls: List<LlmToolCall> = emptyList(),
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val finishReason: String = "stop",
    val latencyMs: Long = 0L,
    val usageRecord: UsageRecord? = null,
)

enum class LlmErrorKind {
    AUTH_FAILED,
    RATE_LIMITED,
    INSUFFICIENT_CREDITS,
    TIMEOUT,
    CONTEXT_LENGTH,
    PROVIDER_OUTAGE,
    NETWORK_ERROR,
    INVALID_RESPONSE,
    CONFIGURATION_ERROR,
}

class LlmException(
    val kind: LlmErrorKind,
    message: String,
    val httpCode: Int = 0,
    val retryable: Boolean = false,
    cause: Throwable? = null,
) : Exception(message, cause)

data class HttpRequestSpec(
    val method: String = "POST",
    val url: String,
    val headers: Map<String, String>,
    val body: String? = null,
    val connectTimeoutMs: Int = 20_000,
    val readTimeoutMs: Int = 90_000,
    val stream: Boolean = false,
)

data class HttpResponseData(
    val statusCode: Int,
    val body: String,
    val streamLines: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
)

interface HttpTransport {
    fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)? = null): HttpResponseData
}

class UrlConnectionHttpTransport : HttpTransport {
    override fun execute(req: HttpRequestSpec, onStreamLine: ((String) -> Unit)?): HttpResponseData {
        val conn = (URL(req.url).openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = req.method
            conn.connectTimeout = req.connectTimeoutMs
            conn.readTimeout = req.readTimeoutMs
            conn.instanceFollowRedirects = false
            for ((k, v) in req.headers) conn.setRequestProperty(k, v)
            if (req.body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(req.body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            if (req.stream && code in 200..299 && stream != null) {
                val lines = ArrayList<String>()
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    var line: String? = reader.readLine()
                    while (line != null) {
                        lines.add(line)
                        onStreamLine?.invoke(line)
                        line = reader.readLine()
                    }
                }
                return HttpResponseData(code, lines.joinToString("\n"), lines, extractHeaders(conn))
            }
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return HttpResponseData(code, body, emptyList(), extractHeaders(conn))
        } catch (e: SocketTimeoutException) {
            throw LlmException(LlmErrorKind.TIMEOUT, "Request timed out: ${e.message}", retryable = true, cause = e)
        } catch (e: IOException) {
            throw LlmException(LlmErrorKind.NETWORK_ERROR, "Network error: ${e.message}", retryable = true, cause = e)
        } finally {
            conn.disconnect()
        }
    }

    private fun extractHeaders(conn: HttpURLConnection): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((k, vals) in conn.headerFields.orEmpty()) {
            if (k != null && !vals.isNullOrEmpty()) out[k.lowercase(Locale.US)] = vals.joinToString(", ")
        }
        return out
    }
}

interface ProviderAdapter {
    fun buildRequest(provider: ProviderConnection, profile: ModelProfile, apiKey: String, req: LlmRequest): HttpRequestSpec
    fun parseResponse(resp: HttpResponseData, streaming: Boolean): LlmResponse
    fun buildTestRequest(provider: ProviderConnection, apiKey: String): HttpRequestSpec
}

class OpenAiCompatibleAdapter : ProviderAdapter {
    private fun endpoint(baseUrl: String, suffix: String): String {
        val b = ProviderUrlNormalizer.normalizeBaseUrl(baseUrl)
        return if (b.endsWith(suffix)) b else "$b$suffix"
    }

    override fun buildRequest(provider: ProviderConnection, profile: ModelProfile, apiKey: String, req: LlmRequest): HttpRequestSpec {
        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/json"
        headers["Accept"] = if (req.stream && provider.capabilities.streaming) "text/event-stream" else "application/json"
        if (apiKey.isNotBlank()) headers["Authorization"] = "Bearer $apiKey"
        headers.putAll(provider.customHeaders)

        val msgs = req.messages.map { m ->
            val contentVal: Any = if (m.images.isNotEmpty() && m.role == "user") {
                val parts = ArrayList<Any?>()
                if (m.content.isNotBlank()) parts.add(linkedMapOf("type" to "text", "text" to m.content))
                for (img in m.images) {
                    parts.add(linkedMapOf(
                        "type" to "image_url",
                        "image_url" to linkedMapOf("url" to "data:${img.mimeType};base64,${img.base64Data}"),
                    ))
                }
                parts
            } else m.content
            val obj: Obj = linkedMapOf("role" to m.role, "content" to contentVal)
            if (m.toolCallId != null) obj["tool_call_id"] = m.toolCallId
            if (m.toolName != null) obj["name"] = m.toolName
            if (m.toolCalls.isNotEmpty()) {
                obj["tool_calls"] = m.toolCalls.map { tc ->
                    linkedMapOf<String, Any?>(
                        "id" to tc.id,
                        "type" to "function",
                        "function" to linkedMapOf("name" to tc.name, "arguments" to tc.argumentsJson),
                    )
                }
            }
            obj
        }

        val payload: Obj = linkedMapOf(
            "model" to profile.modelId,
            "messages" to msgs,
            "temperature" to profile.temperature,
            "max_tokens" to (req.maxTokensOverride ?: profile.maxTokens).toLong(),
            "stream" to (req.stream && provider.capabilities.streaming && profile.capabilities.streaming),
        )
        if (req.tools.isNotEmpty() && provider.capabilities.toolCalling && profile.capabilities.toolCalling) {
            payload["tools"] = req.tools.map { t ->
                linkedMapOf<String, Any?>(
                    "type" to "function",
                    "function" to linkedMapOf(
                        "name" to t.name,
                        "description" to t.description,
                        "parameters" to t.parametersSchema,
                    ),
                )
            }
            payload["tool_choice"] = "auto"
        }
        if (req.jsonMode && provider.capabilities.structuredJson && profile.capabilities.structuredJson && req.tools.isEmpty() && req.messages.none { it.images.isNotEmpty() }) {
            payload["response_format"] = linkedMapOf("type" to "json_object")
        }

        return HttpRequestSpec(
            method = "POST",
            url = endpoint(provider.baseUrl, "/chat/completions"),
            headers = headers,
            body = StrictJson.stringify(payload),
            connectTimeoutMs = req.connectTimeoutMs,
            readTimeoutMs = req.readTimeoutMs,
            stream = payload["stream"] == true,
        )
    }

    override fun parseResponse(resp: HttpResponseData, streaming: Boolean): LlmResponse {
        if (streaming && resp.streamLines.isNotEmpty()) {
            val contentBuf = StringBuilder()
            val toolArgsByIdx = LinkedHashMap<Int, Triple<String, String, StringBuilder>>()
            var finish = "stop"
            var inTok = 0
            var outTok = 0
            for (raw in resp.streamLines) {
                val line = raw.trim()
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]" || data.isEmpty()) continue
                val chunk = try { Json.parseObj(data) } catch (_: Exception) { continue }
                val usage = Json.obj(chunk["usage"])
                if (usage.isNotEmpty()) {
                    inTok = Json.int(usage["prompt_tokens"])
                    outTok = Json.int(usage["completion_tokens"])
                }
                val choice = Json.list(chunk["choices"]).firstOrNull()?.let { Json.obj(it) } ?: continue
                Json.str(choice["finish_reason"]).takeIf { it.isNotEmpty() }?.let { finish = it }
                val delta = Json.obj(choice["delta"])
                contentBuf.append(Json.str(delta["content"]))
                for (tcRaw in Json.list(delta["tool_calls"])) {
                    val tc = Json.obj(tcRaw)
                    val idx = Json.int(tc["index"])
                    val fn = Json.obj(tc["function"])
                    val existing = toolArgsByIdx[idx]
                    val id = Json.str(tc["id"]).ifEmpty { existing?.first ?: "call_$idx" }
                    val name = Json.str(fn["name"]).ifEmpty { existing?.second ?: "" }
                    val sb = existing?.third ?: StringBuilder()
                    sb.append(Json.str(fn["arguments"]))
                    toolArgsByIdx[idx] = Triple(id, name, sb)
                }
            }
            val calls = toolArgsByIdx.values.filter { it.second.isNotEmpty() }.map {
                LlmToolCall(it.first, it.second, it.third.toString())
            }
            return LlmResponse(contentBuf.toString(), calls, inTok, outTok, finish)
        }

        val obj = try { Json.parseObj(resp.body) } catch (e: Exception) {
            throw LlmException(LlmErrorKind.INVALID_RESPONSE, "Invalid JSON from provider: ${e.message}", resp.statusCode, cause = e)
        }
        val choices = Json.list(obj["choices"])
        if (choices.isEmpty()) throw LlmException(LlmErrorKind.INVALID_RESPONSE, "Provider returned no choices", resp.statusCode)
        val first = Json.obj(choices[0])
        val msg = Json.obj(first["message"])
        val content = Json.str(msg["content"])
        val calls = Json.list(msg["tool_calls"]).map { raw ->
            val tc = Json.obj(raw)
            val fn = Json.obj(tc["function"])
            LlmToolCall(
                id = Json.str(tc["id"]).ifEmpty { "call_${UUID.randomUUID().toString().take(8)}" },
                name = Json.str(fn["name"]),
                argumentsJson = Json.str(fn["arguments"]),
            )
        }.filter { it.name.isNotEmpty() }
        val usage = Json.obj(obj["usage"])
        return LlmResponse(
            content = content,
            toolCalls = calls,
            inputTokens = Json.int(usage["prompt_tokens"]),
            outputTokens = Json.int(usage["completion_tokens"]),
            finishReason = Json.str(first["finish_reason"]).ifEmpty { "stop" },
        )
    }

    override fun buildTestRequest(provider: ProviderConnection, apiKey: String): HttpRequestSpec {
        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "application/json"
        if (apiKey.isNotBlank()) headers["Authorization"] = "Bearer $apiKey"
        headers.putAll(provider.customHeaders)
        return HttpRequestSpec(
            method = "GET",
            url = endpoint(provider.baseUrl, "/models"),
            headers = headers,
            connectTimeoutMs = 12_000,
            readTimeoutMs = 15_000,
        )
    }
}

class AnthropicAdapter : ProviderAdapter {
    private fun endpoint(baseUrl: String): String {
        val b = ProviderUrlNormalizer.normalizeBaseUrl(baseUrl)
        return "$b/messages"
    }

    override fun buildRequest(provider: ProviderConnection, profile: ModelProfile, apiKey: String, req: LlmRequest): HttpRequestSpec {
        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/json"
        headers["x-api-key"] = apiKey
        headers["anthropic-version"] = "2023-06-01"
        headers.putAll(provider.customHeaders)

        val systemText = req.messages.filter { it.role == "system" }.joinToString("\n\n") { it.content }
        // Merge consecutive user/tool_result turns so Anthropic never rejects multi-tool turns with HTTP 400
        val nonSystem = ArrayList<Obj>()
        for (m in req.messages.filter { it.role != "system" }) {
            when {
                m.role == "tool" && m.toolCallId != null -> {
                    val block = linkedMapOf<String, Any?>(
                        "type" to "tool_result",
                        "tool_use_id" to m.toolCallId,
                        "content" to m.content,
                    )
                    val last = nonSystem.lastOrNull()
                    if (last != null && last["role"] == "user" && last["content"] is MutableList<*>) {
                        @Suppress("UNCHECKED_CAST")
                        (last["content"] as MutableList<Any?>).add(block)
                    } else {
                        nonSystem.add(linkedMapOf("role" to "user", "content" to mutableListOf<Any?>(block)))
                    }
                }
                m.role == "assistant" && m.toolCalls.isNotEmpty() -> {
                    val blocks = ArrayList<Any?>()
                    if (m.content.isNotBlank()) blocks.add(linkedMapOf("type" to "text", "text" to m.content))
                    for (tc in m.toolCalls) {
                        blocks.add(
                            linkedMapOf<String, Any?>(
                                "type" to "tool_use",
                                "id" to tc.id,
                                "name" to tc.name,
                                "input" to tc.argumentsObj(),
                            ),
                        )
                    }
                    nonSystem.add(linkedMapOf("role" to "assistant", "content" to blocks))
                }
                else -> {
                    val r = if (m.role == "tool") "user" else m.role
                    if (m.images.isNotEmpty() && r == "user") {
                        val blocks = ArrayList<Any?>()
                        if (m.content.isNotBlank()) blocks.add(linkedMapOf("type" to "text", "text" to m.content))
                        for (img in m.images) {
                            blocks.add(linkedMapOf(
                                "type" to "image",
                                "source" to linkedMapOf("type" to "base64", "media_type" to img.mimeType, "data" to img.base64Data),
                            ))
                        }
                        nonSystem.add(linkedMapOf("role" to r, "content" to blocks))
                    } else {
                        nonSystem.add(linkedMapOf("role" to r, "content" to m.content))
                    }
                }
            }
        }
        val payload: Obj = linkedMapOf(
            "model" to profile.modelId,
            "max_tokens" to (req.maxTokensOverride ?: profile.maxTokens).toLong(),
            "temperature" to profile.temperature,
            "messages" to nonSystem,
        )
        if (systemText.isNotBlank()) payload["system"] = systemText
        if (req.tools.isNotEmpty() && provider.capabilities.toolCalling) {
            payload["tools"] = req.tools.map { t ->
                linkedMapOf<String, Any?>(
                    "name" to t.name,
                    "description" to t.description,
                    "input_schema" to t.parametersSchema,
                )
            }
        }
        return HttpRequestSpec("POST", endpoint(provider.baseUrl), headers, StrictJson.stringify(payload), connectTimeoutMs = req.connectTimeoutMs, readTimeoutMs = req.readTimeoutMs, stream = false)
    }

    override fun parseResponse(resp: HttpResponseData, streaming: Boolean): LlmResponse {
        val obj = try { Json.parseObj(resp.body) } catch (e: Exception) {
            throw LlmException(LlmErrorKind.INVALID_RESPONSE, "Invalid Anthropic JSON: ${e.message}", resp.statusCode, cause = e)
        }
        val textParts = ArrayList<String>()
        val calls = ArrayList<LlmToolCall>()
        for (raw in Json.list(obj["content"])) {
            val block = Json.obj(raw)
            when (Json.str(block["type"])) {
                "text" -> textParts.add(Json.str(block["text"]))
                "tool_use" -> calls.add(
                    LlmToolCall(
                        id = Json.str(block["id"]).ifEmpty { "call_${UUID.randomUUID().toString().take(8)}" },
                        name = Json.str(block["name"]),
                        argumentsJson = StrictJson.stringify(block["input"] ?: linkedMapOf<String, Any?>()),
                    ),
                )
            }
        }
        val usage = Json.obj(obj["usage"])
        return LlmResponse(
            content = textParts.joinToString("\n"),
            toolCalls = calls,
            inputTokens = Json.int(usage["input_tokens"]),
            outputTokens = Json.int(usage["output_tokens"]),
            finishReason = Json.str(obj["stop_reason"]).ifEmpty { "end_turn" },
        )
    }

    override fun buildTestRequest(provider: ProviderConnection, apiKey: String): HttpRequestSpec {
        val headers = LinkedHashMap<String, String>()
        headers["x-api-key"] = apiKey
        headers["anthropic-version"] = "2023-06-01"
        headers.putAll(provider.customHeaders)
        val b = ProviderUrlNormalizer.normalizeBaseUrl(provider.baseUrl)
        return HttpRequestSpec("GET", "$b/models", headers, connectTimeoutMs = 12_000, readTimeoutMs = 15_000)
    }
}

class GeminiAdapter : ProviderAdapter {
    override fun buildRequest(provider: ProviderConnection, profile: ModelProfile, apiKey: String, req: LlmRequest): HttpRequestSpec {
        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/json"
        if (apiKey.isNotBlank()) headers["x-goog-api-key"] = apiKey
        headers.putAll(provider.customHeaders)

        val systemText = req.messages.filter { it.role == "system" }.joinToString("\n\n") { it.content }
        // Merge consecutive user/functionResponse turns so Gemini accepts parallel multi-tool worker turns
        val contents = ArrayList<Obj>()
        for (m in req.messages.filter { it.role != "system" }) {
            when {
                m.role == "tool" && !m.toolName.isNullOrBlank() -> {
                    val part = linkedMapOf<String, Any?>(
                        "functionResponse" to linkedMapOf<String, Any?>(
                            "name" to m.toolName,
                            "response" to linkedMapOf<String, Any?>("result" to m.content),
                        ),
                    )
                    val last = contents.lastOrNull()
                    if (last != null && last["role"] == "user" && last["parts"] is MutableList<*>) {
                        @Suppress("UNCHECKED_CAST")
                        (last["parts"] as MutableList<Any?>).add(part)
                    } else {
                        contents.add(linkedMapOf("role" to "user", "parts" to mutableListOf<Any?>(part)))
                    }
                }
                m.role == "assistant" && m.toolCalls.isNotEmpty() -> {
                    val parts = ArrayList<Any?>()
                    if (m.content.isNotBlank()) parts.add(linkedMapOf("text" to m.content))
                    for (tc in m.toolCalls) {
                        val fcPart = linkedMapOf<String, Any?>(
                            "functionCall" to linkedMapOf<String, Any?>(
                                "name" to tc.name,
                                "args" to tc.argumentsObj(),
                            ),
                            "thoughtSignature" to (tc.thoughtSignature?.takeIf { it.isNotBlank() } ?: "skip_thought_signature_validator"),
                        )
                        parts.add(fcPart)
                    }
                    contents.add(linkedMapOf("role" to "model", "parts" to parts))
                }
                else -> {
                    val role = if (m.role == "assistant") "model" else "user"
                    val newParts = mutableListOf<Any?>()
                    if (m.content.isNotBlank() || m.images.isEmpty()) newParts.add(linkedMapOf<String, Any?>("text" to m.content))
                    for (img in m.images) {
                        newParts.add(linkedMapOf<String, Any?>(
                            "inlineData" to linkedMapOf("mimeType" to img.mimeType, "data" to img.base64Data),
                        ))
                    }
                    val last = contents.lastOrNull()
                    if (last != null && last["role"] == role && last["parts"] is MutableList<*>) {
                        @Suppress("UNCHECKED_CAST")
                        (last["parts"] as MutableList<Any?>).addAll(newParts)
                    } else {
                        contents.add(linkedMapOf("role" to role, "parts" to newParts))
                    }
                }
            }
        }
        val genCfg: Obj = linkedMapOf(
            "temperature" to profile.temperature,
            "maxOutputTokens" to (req.maxTokensOverride ?: profile.maxTokens).toLong(),
        )
        if (req.jsonMode && req.tools.isEmpty()) {
            genCfg["responseMimeType"] = "application/json"
        }
        val payload: Obj = linkedMapOf(
            "contents" to contents,
            "generationConfig" to genCfg,
        )
        if (systemText.isNotBlank()) {
            payload["systemInstruction"] = linkedMapOf("parts" to listOf(linkedMapOf("text" to systemText)))
        }
        if (req.tools.isNotEmpty() && provider.capabilities.toolCalling) {
            payload["tools"] = listOf(
                linkedMapOf(
                    "functionDeclarations" to req.tools.map { t ->
                        linkedMapOf<String, Any?>(
                            "name" to t.name,
                            "description" to t.description,
                            "parameters" to t.parametersSchema,
                        )
                    },
                ),
            )
        }
        val b = ProviderUrlNormalizer.normalizeBaseUrl(provider.baseUrl)
        val cleanModel = profile.modelId.trim().removePrefix("models/")
        val url = "$b/models/$cleanModel:generateContent"
        return HttpRequestSpec("POST", url, headers, StrictJson.stringify(payload), connectTimeoutMs = req.connectTimeoutMs, readTimeoutMs = req.readTimeoutMs, stream = false)
    }

    override fun parseResponse(resp: HttpResponseData, streaming: Boolean): LlmResponse {
        val obj = try { Json.parseObj(resp.body) } catch (e: Exception) {
            throw LlmException(LlmErrorKind.INVALID_RESPONSE, "Invalid Gemini JSON: ${e.message}", resp.statusCode, cause = e)
        }
        val cand = Json.list(obj["candidates"]).firstOrNull()?.let { Json.obj(it) }
            ?: throw LlmException(LlmErrorKind.INVALID_RESPONSE, "Gemini returned no candidates", resp.statusCode)
        val parts = Json.list(Json.obj(cand["content"])["parts"])
        val textParts = ArrayList<String>()
        val calls = ArrayList<LlmToolCall>()
        for (raw in parts) {
            val part = Json.obj(raw)
            val txt = Json.str(part["text"])
            if (txt.isNotEmpty()) textParts.add(txt)
            val fc = part["functionCall"] as? Map<*, *>
            if (fc != null) {
                val fcObj = Json.obj(fc)
                val sig = Json.str(part["thoughtSignature"]).ifEmpty { Json.str(part["thought_signature"]) }.ifEmpty { null }
                calls.add(
                    LlmToolCall(
                        id = "call_${UUID.randomUUID().toString().take(8)}",
                        name = Json.str(fcObj["name"]),
                        argumentsJson = StrictJson.stringify(fcObj["args"] ?: linkedMapOf<String, Any?>()),
                        thoughtSignature = sig,
                    ),
                )
            }
        }
        val meta = Json.obj(obj["usageMetadata"])
        return LlmResponse(
            content = textParts.joinToString("\n"),
            toolCalls = calls,
            inputTokens = Json.int(meta["promptTokenCount"]),
            outputTokens = Json.int(meta["candidatesTokenCount"]),
            finishReason = Json.str(cand["finishReason"]).ifEmpty { "STOP" },
        )
    }

    override fun buildTestRequest(provider: ProviderConnection, apiKey: String): HttpRequestSpec {
        val headers = LinkedHashMap<String, String>()
        if (apiKey.isNotBlank()) headers["x-goog-api-key"] = apiKey
        headers.putAll(provider.customHeaders)
        val b = ProviderUrlNormalizer.normalizeBaseUrl(provider.baseUrl)
        return HttpRequestSpec("GET", "$b/models", headers, connectTimeoutMs = 12_000, readTimeoutMs = 15_000)
    }
}

class LlmGateway(
    private val secrets: SecretStore,
    private val transport: HttpTransport = UrlConnectionHttpTransport(),
    private val maxRetries: Int = 2,
    private val sleepFn: (Long) -> Unit = { Thread.sleep(it) },
    private val onUsageRecorded: ((UsageRecord) -> Unit)? = null,
    private val onQuotaUpdated: ((String, ProviderQuotaStatus) -> Unit)? = null,
) {
    private val adapters: Map<ApiFormat, ProviderAdapter> = mapOf(
        ApiFormat.OPENAI_COMPATIBLE to OpenAiCompatibleAdapter(),
        ApiFormat.ANTHROPIC to AnthropicAdapter(),
        ApiFormat.GEMINI to GeminiAdapter(),
    )

    fun complete(
        provider: ProviderConnection,
        profile: ModelProfile,
        request: LlmRequest,
        onStreamChunk: ((String) -> Unit)? = null,
    ): LlmResponse {
        if (!provider.enabled) throw LlmException(LlmErrorKind.CONFIGURATION_ERROR, "Provider '${provider.name}' is disabled")
        if (!profile.enabled) throw LlmException(LlmErrorKind.CONFIGURATION_ERROR, "Model profile '${profile.displayName}' is disabled")
        val apiKey = secrets.get(provider.id) ?: ""
        val adapter = adapters.getValue(provider.format)
        val httpReq = adapter.buildRequest(provider, profile, apiKey, request)

        var attempt = 0
        var lastErr: LlmException? = null
        while (attempt <= maxRetries) {
            val t0 = System.currentTimeMillis()
            try {
                val resp = transport.execute(httpReq) { line ->
                    if (onStreamChunk != null && line.trim().startsWith("data:")) {
                        val data = line.trim().removePrefix("data:").trim()
                        if (data.isNotEmpty() && data != "[DONE]") {
                            runCatching {
                                val chunk = Json.parseObj(data)
                                val delta = Json.obj(Json.obj(Json.list(chunk["choices"]).firstOrNull())["delta"])
                                val text = Json.str(delta["content"])
                                if (text.isNotEmpty()) onStreamChunk(text)
                            }
                        }
                    }
                }
                val elapsed = System.currentTimeMillis() - t0
                if (resp.statusCode !in 200..299) {
                    val nextQuota = QuotaParser.mergeFromResponse(provider.quota, resp.headers, resp.body, resp.statusCode)
                    onQuotaUpdated?.invoke(provider.id, nextQuota)
                    val err = classifyHttpError(resp.statusCode, resp.body)
                    recordUsage(request, provider, profile, 0, 0, elapsed, false, err.kind.name)
                    if (err.retryable && attempt < maxRetries) {
                        lastErr = err
                        sleepFn(300L * (1L shl attempt))
                        attempt++
                        continue
                    }
                    throw err
                }
                val parsed = adapter.parseResponse(resp, httpReq.stream)
                val cost = (parsed.inputTokens / 1000.0) * profile.costPer1kInputUsd +
                    (parsed.outputTokens / 1000.0) * profile.costPer1kOutputUsd
                val usage = UsageRecord(
                    id = "USG-${UUID.randomUUID().toString().take(8)}",
                    timestamp = State.nowUtc(),
                    projectId = request.projectId,
                    taskId = request.taskId,
                    agentId = request.agentId,
                    attemptId = request.attemptId,
                    providerId = provider.id,
                    modelProfileId = profile.id,
                    inputTokens = parsed.inputTokens,
                    outputTokens = parsed.outputTokens,
                    estimatedCostUsd = cost,
                    latencyMs = elapsed,
                    success = true,
                )
                val nextQuota = QuotaParser.mergeFromResponse(provider.quota, resp.headers, resp.body, resp.statusCode, parsed.inputTokens + parsed.outputTokens)
                onQuotaUpdated?.invoke(provider.id, nextQuota)
                onUsageRecorded?.invoke(usage)
                return parsed.copy(latencyMs = elapsed, usageRecord = usage)
            } catch (e: LlmException) {
                val elapsed = System.currentTimeMillis() - t0
                val safeMsg = LogRedactor.redact(e.message ?: e.kind.name, secrets.allSecretValues())
                val safeErr = LlmException(e.kind, safeMsg, e.httpCode, e.retryable, e.cause)
                if (e.httpCode == 0) recordUsage(request, provider, profile, 0, 0, elapsed, false, e.kind.name)
                if (safeErr.retryable && attempt < maxRetries) {
                    lastErr = safeErr
                    sleepFn(300L * (1L shl attempt))
                    attempt++
                    continue
                }
                throw safeErr
            }
        }
        throw lastErr ?: LlmException(LlmErrorKind.PROVIDER_OUTAGE, "Provider call failed after retries")
    }

    /**
     * Executes an LLM request with automatic multi-provider failover.
     * If a provider hits HTTP 429 / 402 / 5xx / timeout / network outage, immediately
     * switches to the next healthy candidate in priority order without losing work.
     */
    fun completeWithFailover(
        candidates: List<Pair<ProviderConnection, ModelProfile>>,
        request: LlmRequest,
        onStreamChunk: ((String) -> Unit)? = null,
        onFailover: ((from: ProviderConnection, to: ProviderConnection, reason: String) -> Unit)? = null,
    ): Pair<LlmResponse, Pair<ProviderConnection, ModelProfile>> {
        if (candidates.isEmpty()) {
            throw LlmException(LlmErrorKind.CONFIGURATION_ERROR, "No enabled API provider / model profile configured")
        }
        var lastError: LlmException? = null
        for (idx in candidates.indices) {
            val (prov, prof) = candidates[idx]
            try {
                val resp = complete(prov, prof, request, onStreamChunk)
                return resp to (prov to prof)
            } catch (e: LlmException) {
                lastError = e
                val canFailover = e.kind in setOf(
                    LlmErrorKind.RATE_LIMITED,
                    LlmErrorKind.INSUFFICIENT_CREDITS,
                    LlmErrorKind.PROVIDER_OUTAGE,
                    LlmErrorKind.TIMEOUT,
                    LlmErrorKind.NETWORK_ERROR,
                    LlmErrorKind.AUTH_FAILED,
                    LlmErrorKind.INVALID_RESPONSE,
                )
                if (canFailover && idx + 1 < candidates.size) {
                    val nextProv = candidates[idx + 1].first
                    onFailover?.invoke(prov, nextProv, e.message?.take(140) ?: e.kind.name)
                    continue
                }
                throw e
            }
        }
        throw lastError ?: LlmException(LlmErrorKind.PROVIDER_OUTAGE, "All configured API providers failed")
    }

    /** Probes live quota / credit balance (supports OpenRouter `/auth/key` and standard rate-limit headers). */
    fun probeQuota(provider: ProviderConnection): ProviderQuotaStatus {
        val apiKey = secrets.get(provider.id) ?: ""
        var quota = provider.quota
        if (provider.baseUrl.contains("openrouter.ai", ignoreCase = true) && apiKey.isNotBlank()) {
            runCatching {
                val base = ProviderUrlNormalizer.normalizeBaseUrl(provider.baseUrl)
                val headers = LinkedHashMap<String, String>().apply {
                    put("Authorization", "Bearer $apiKey")
                    put("Accept", "application/json")
                    putAll(provider.customHeaders)
                }
                val resp = transport.execute(HttpRequestSpec("GET", "$base/auth/key", headers, connectTimeoutMs = 10_000, readTimeoutMs = 12_000))
                if (resp.statusCode in 200..299) {
                    quota = QuotaParser.mergeFromOpenRouterKey(quota, resp.body)
                    quota = QuotaParser.mergeFromResponse(quota, resp.headers, resp.body, resp.statusCode)
                }
            }
        }
        onQuotaUpdated?.invoke(provider.id, quota)
        return quota
    }

    data class ConnectionTestResult(val ok: Boolean, val message: String, val discoveredModels: List<String> = emptyList())

    fun testConnection(provider: ProviderConnection): ConnectionTestResult {
        return try {
            val apiKey = secrets.get(provider.id) ?: ""
            val adapter = adapters.getValue(provider.format)
            val req = adapter.buildTestRequest(provider, apiKey)
            val resp = transport.execute(req)
            if (resp.statusCode in 200..299) {
                val models = parseDiscoveredModels(resp.body)
                ConnectionTestResult(true, "Connected (HTTP ${resp.statusCode}, ${models.size} model(s) visible)", models)
            } else {
                val err = classifyHttpError(resp.statusCode, resp.body)
                ConnectionTestResult(false, err.message ?: "HTTP ${resp.statusCode}")
            }
        } catch (e: Exception) {
            ConnectionTestResult(false, LogRedactor.redact(e.message ?: e.javaClass.simpleName, secrets.allSecretValues()))
        }
    }

    private fun parseDiscoveredModels(body: String): List<String> = try {
        val obj = Json.parseObj(body)
        val dataList = Json.list(obj["data"]).ifEmpty { Json.list(obj["models"]) }
        dataList.mapNotNull { raw ->
            val m = Json.obj(raw)
            Json.str(m["id"]).ifEmpty { Json.str(m["name"]).removePrefix("models/") }.ifEmpty { null }
        }.take(50)
    } catch (_: Exception) {
        emptyList()
    }

    private fun classifyHttpError(code: Int, rawBody: String): LlmException {
        val body = LogRedactor.redact(rawBody.take(400), secrets.allSecretValues())
        val lower = body.lowercase(Locale.US)
        return when {
            code == 401 || code == 403 -> LlmException(LlmErrorKind.AUTH_FAILED, "Authentication failed (HTTP $code): $body", code, false)
            code == 402 -> LlmException(LlmErrorKind.INSUFFICIENT_CREDITS, "Insufficient credits (HTTP 402): $body", code, false)
            code == 429 -> LlmException(LlmErrorKind.RATE_LIMITED, "Rate limit exceeded (HTTP 429): $body", code, retryable = !QuotaParser.isDailyOrHardQuota429(rawBody))
            code == 400 && (lower.contains("context") || lower.contains("token") || lower.contains("too long")) ->
                LlmException(LlmErrorKind.CONTEXT_LENGTH, "Context length exceeded (HTTP 400): $body", code, false)
            code >= 500 -> LlmException(LlmErrorKind.PROVIDER_OUTAGE, "Provider outage (HTTP $code): $body", code, true)
            else -> LlmException(LlmErrorKind.INVALID_RESPONSE, "HTTP $code: $body", code, false)
        }
    }

    private fun recordUsage(
        req: LlmRequest,
        provider: ProviderConnection,
        profile: ModelProfile,
        inTok: Int,
        outTok: Int,
        latencyMs: Long,
        success: Boolean,
        errorCode: String,
    ) {
        onUsageRecorded?.invoke(
            UsageRecord(
                id = "USG-${UUID.randomUUID().toString().take(8)}",
                timestamp = State.nowUtc(),
                projectId = req.projectId,
                taskId = req.taskId,
                agentId = req.agentId,
                attemptId = req.attemptId,
                providerId = provider.id,
                modelProfileId = profile.id,
                inputTokens = inTok,
                outputTokens = outTok,
                estimatedCostUsd = 0.0,
                latencyMs = latencyMs,
                success = success,
                errorCode = errorCode,
            ),
        )
    }
}
