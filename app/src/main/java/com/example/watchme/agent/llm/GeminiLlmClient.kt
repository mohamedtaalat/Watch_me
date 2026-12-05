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
 * Google Gemini REST client using native `functionDeclarations`, `functionCall`, and `functionResponse`.
 */
class GeminiLlmClient(
    private val apiKey: String,
    private val model: String,
    private val httpClient: OkHttpClient,
    private val gson: Gson = Gson()
) : LlmService {

    override suspend fun generateTurn(request: LlmTurnRequest): LlmTurnResponse = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            throw LlmException("Gemini API key is missing.", "MISSING_API_KEY")
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val bodyJson = buildGeminiPayload(request)
        val httpRequest = Request.Builder()
            .url(url)
            .post(gson.toJson(bodyJson).toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val responseText = try {
            httpClient.newCall(httpRequest).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errMsg = extractApiError(raw) ?: "Gemini API error (HTTP ${response.code})"
                    throw LlmException(errMsg, "HTTP_${response.code}")
                }
                raw
            }
        } catch (e: LlmException) {
            throw e
        } catch (e: IOException) {
            throw LlmException("Network error contacting Gemini API: ${e.message}", "NETWORK_ERROR", e)
        }

        parseGeminiResponse(responseText)
    }

    private fun buildGeminiPayload(request: LlmTurnRequest): JsonObject {
        val root = JsonObject()

        root.add("systemInstruction", JsonObject().apply {
            add("parts", JsonArray().apply {
                add(JsonObject().apply { addProperty("text", request.systemPrompt) })
            })
        })

        val contents = JsonArray()
        for (msg in request.messages) {
            when (msg) {
                is LlmMessage.User -> {
                    contents.add(JsonObject().apply {
                        addProperty("role", "user")
                        add("parts", JsonArray().apply {
                            add(JsonObject().apply { addProperty("text", msg.text) })
                        })
                    })
                }
                is LlmMessage.Assistant -> {
                    if (msg.rawContent != null && msg.rawContent.isJsonObject) {
                        contents.add(msg.rawContent.asJsonObject)
                    } else {
                        contents.add(JsonObject().apply {
                            addProperty("role", "model")
                            add("parts", JsonArray().apply {
                                if (!msg.text.isNullOrBlank()) {
                                    add(JsonObject().apply { addProperty("text", msg.text) })
                                }
                                msg.toolCalls.forEach { tc ->
                                    add(JsonObject().apply {
                                        add("functionCall", JsonObject().apply {
                                            addProperty("name", tc.name)
                                            add("args", tc.arguments)
                                        })
                                    })
                                }
                            })
                        })
                    }
                }
                is LlmMessage.ToolResult -> {
                    // Gemini accepts functionResponse inside a 'user' turn
                    val parsedResult = runCatching { JsonParser.parseString(msg.resultJson) }
                        .getOrNull()
                        ?.takeIf { it.isJsonObject }
                        ?.asJsonObject
                        ?: JsonObject().apply { addProperty("result", msg.resultJson) }

                    contents.add(JsonObject().apply {
                        addProperty("role", "user")
                        add("parts", JsonArray().apply {
                            add(JsonObject().apply {
                                add("functionResponse", JsonObject().apply {
                                    addProperty("name", msg.toolName)
                                    add("response", JsonObject().apply {
                                        add("content", parsedResult)
                                    })
                                })
                            })
                        })
                    })
                }
            }
        }
        root.add("contents", contents)

        if (request.tools.isNotEmpty()) {
            root.add("tools", JsonArray().apply {
                add(JsonObject().apply {
                    add("functionDeclarations", JsonArray().apply {
                        request.tools.forEach { decl -> add(decl.toGeminiDeclaration()) }
                    })
                })
            })
        }

        root.add("generationConfig", JsonObject().apply {
            addProperty("temperature", request.temperature)
        })

        return root
    }

    private fun ToolDeclaration.toGeminiDeclaration(): JsonObject {
        val propsObj = JsonObject()
        properties.forEach { (key, spec) ->
            propsObj.add(key, JsonObject().apply {
                addProperty("type", spec.type.uppercase())
                addProperty("description", spec.description)
                if (spec.type.equals("array", ignoreCase = true) && !spec.itemType.isNullOrBlank()) {
                    add("items", JsonObject().apply {
                        addProperty("type", spec.itemType.uppercase())
                    })
                }
                if (!spec.enumValues.isNullOrEmpty()) {
                    add("enum", JsonArray().apply { spec.enumValues.forEach { add(it) } })
                }
            })
        }

        return JsonObject().apply {
            addProperty("name", name)
            addProperty("description", description)
            add("parameters", JsonObject().apply {
                addProperty("type", "OBJECT")
                add("properties", propsObj)
                if (required.isNotEmpty()) {
                    add("required", JsonArray().apply { required.forEach { add(it) } })
                }
            })
        }
    }

    private fun parseGeminiResponse(raw: String): LlmTurnResponse {
        val json = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()
            ?: throw LlmException("Invalid JSON response from Gemini API", "INVALID_RESPONSE")

        val candidate = json.getAsJsonArray("candidates")?.firstOrNull()?.asJsonObject
            ?: throw LlmException("Gemini returned no candidates", "EMPTY_RESPONSE")

        val finishReason = candidate.get("finishReason")?.takeIf { it.isJsonPrimitive }?.asString
        val content = candidate.getAsJsonObject("content")
            ?: return LlmTurnResponse(text = null, finishReason = finishReason)

        val parts = content.getAsJsonArray("parts") ?: JsonArray()
        val textSegments = mutableListOf<String>()
        val toolCalls = mutableListOf<LlmToolCall>()

        for (partEl in parts) {
            if (!partEl.isJsonObject) continue
            val part = partEl.asJsonObject
            if (part.has("text") && !part.get("text").isJsonNull) {
                textSegments.add(part.get("text").asString)
            }
            if (part.has("functionCall") && part.get("functionCall").isJsonObject) {
                val fc = part.getAsJsonObject("functionCall")
                val name = fc.get("name")?.asString.orEmpty()
                val args = fc.get("args")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
                if (name.isNotBlank()) {
                    toolCalls.add(LlmToolCall(id = UUID.randomUUID().toString(), name = name, arguments = args))
                }
            }
        }

        return LlmTurnResponse(
            text = textSegments.joinToString("\n").takeIf { it.isNotBlank() },
            toolCalls = toolCalls,
            rawAssistantContent = content,
            finishReason = finishReason
        )
    }

    private fun extractApiError(raw: String): String? {
        return runCatching {
            JsonParser.parseString(raw).asJsonObject
                .getAsJsonObject("error")
                ?.get("message")?.asString
        }.getOrNull()
    }
}
