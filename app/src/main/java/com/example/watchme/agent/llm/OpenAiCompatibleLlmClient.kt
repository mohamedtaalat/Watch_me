package com.example.watchme.agent.llm

import com.example.watchme.agent.tools.ToolDeclaration
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID

/**
 * OpenAI-compatible Chat Completions client supporting native `tools` and `tool_calls`.
 */
class OpenAiCompatibleLlmClient(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val httpClient: OkHttpClient,
    private val gson: Gson = Gson()
) : LlmService {

    override suspend fun generateTurn(request: LlmTurnRequest): LlmTurnResponse = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            throw LlmException("API key is missing for OpenAI-compatible provider.", "MISSING_API_KEY")
        }
        val cleanBase = baseUrl.trim().trimEnd('/')
        val url = if (cleanBase.endsWith("/chat/completions")) cleanBase else "$cleanBase/chat/completions"

        val bodyJson = buildPayload(request)
        val httpRequest = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(gson.toJson(bodyJson).toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val rawResponse = try {
            httpClient.newCall(httpRequest).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errMsg = extractError(body) ?: "LLM API error (HTTP ${response.code})"
                    throw LlmException(errMsg, "HTTP_${response.code}")
                }
                body
            }
        } catch (e: LlmException) {
            throw e
        } catch (e: IOException) {
            throw LlmException("Network error contacting LLM API: ${e.message}", "NETWORK_ERROR", e)
        }

        parseResponse(rawResponse)
    }

    private fun buildPayload(request: LlmTurnRequest): JsonObject {
        val root = JsonObject()
        root.addProperty("model", model)
        root.addProperty("temperature", request.temperature)

        val messagesArray = JsonArray()
        messagesArray.add(JsonObject().apply {
            addProperty("role", "system")
            addProperty("content", request.systemPrompt)
        })

        for (msg in request.messages) {
            when (msg) {
                is LlmMessage.User -> {
                    messagesArray.add(JsonObject().apply {
                        addProperty("role", "user")
                        addProperty("content", msg.text)
                    })
                }
                is LlmMessage.Assistant -> {
                    messagesArray.add(JsonObject().apply {
                        addProperty("role", "assistant")
                        if (!msg.text.isNullOrBlank()) {
                            addProperty("content", msg.text)
                        } else {
                            add("content", com.google.gson.JsonNull.INSTANCE)
                        }
                        if (msg.toolCalls.isNotEmpty()) {
                            add("tool_calls", JsonArray().apply {
                                msg.toolCalls.forEach { tc ->
                                    add(JsonObject().apply {
                                        addProperty("id", tc.id)
                                        addProperty("type", "function")
                                        add("function", JsonObject().apply {
                                            addProperty("name", tc.name)
                                            addProperty("arguments", gson.toJson(tc.arguments))
                                        })
                                    })
                                }
                            })
                        }
                    })
                }
                is LlmMessage.ToolResult -> {
                    messagesArray.add(JsonObject().apply {
                        addProperty("role", "tool")
                        addProperty("tool_call_id", msg.callId)
                        addProperty("name", msg.toolName)
                        addProperty("content", msg.resultJson)
                    })
                }
            }
        }
        root.add("messages", messagesArray)

        if (request.tools.isNotEmpty()) {
            root.add("tools", JsonArray().apply {
                request.tools.forEach { decl -> add(decl.toOpenAiTool()) }
            })
            root.addProperty("tool_choice", "auto")
        }

        return root
    }

    private fun ToolDeclaration.toOpenAiTool(): JsonObject {
        val propsObj = JsonObject()
        properties.forEach { (key, spec) ->
            propsObj.add(key, JsonObject().apply {
                addProperty("type", spec.type.lowercase())
                addProperty("description", spec.description)
                if (spec.type.equals("array", ignoreCase = true) && !spec.itemType.isNullOrBlank()) {
                    add("items", JsonObject().apply { addProperty("type", spec.itemType.lowercase()) })
                }
                if (!spec.enumValues.isNullOrEmpty()) {
                    add("enum", JsonArray().apply { spec.enumValues.forEach { add(it) } })
                }
            })
        }

        return JsonObject().apply {
            addProperty("type", "function")
            add("function", JsonObject().apply {
                addProperty("name", name)
                addProperty("description", description)
                add("parameters", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", propsObj)
                    if (required.isNotEmpty()) {
                        add("required", JsonArray().apply { required.forEach { add(it) } })
                    }
                })
            })
        }
    }

    private fun parseResponse(raw: String): LlmTurnResponse {
        val json = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()
            ?: throw LlmException("Invalid JSON response from LLM", "INVALID_RESPONSE")

        val choice = json.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject
            ?: throw LlmException("LLM returned no choices", "EMPTY_RESPONSE")

        val finishReason = choice.get("finish_reason")?.takeIf { it.isJsonPrimitive }?.asString
        val message = choice.getAsJsonObject("message")
            ?: return LlmTurnResponse(finishReason = finishReason)

        val text = message.get("content")?.takeIf { it.isJsonPrimitive }?.asString
        val toolCalls = mutableListOf<LlmToolCall>()
        val rawCalls = message.getAsJsonArray("tool_calls") ?: JsonArray()
        for (el in rawCalls) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val id = obj.get("id")?.asString ?: UUID.randomUUID().toString()
            val fn = obj.getAsJsonObject("function") ?: continue
            val name = fn.get("name")?.asString.orEmpty()
            val argsRaw = fn.get("arguments")?.asString ?: "{}"
            val argsObj = runCatching { JsonParser.parseString(argsRaw).asJsonObject }.getOrDefault(JsonObject())
            if (name.isNotBlank()) {
                toolCalls.add(LlmToolCall(id = id, name = name, arguments = argsObj))
            }
        }

        return LlmTurnResponse(
            text = text?.takeIf { it.isNotBlank() },
            toolCalls = toolCalls,
            finishReason = finishReason
        )
    }

    private fun extractError(raw: String): String? = runCatching {
        JsonParser.parseString(raw).asJsonObject.getAsJsonObject("error")?.get("message")?.asString
    }.getOrNull()
}
