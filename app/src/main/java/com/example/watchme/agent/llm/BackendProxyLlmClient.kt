package com.example.watchme.agent.llm

import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID

/**
 * Recommended production LLM client: delegates LLM inference to a backend proxy so
 * private LLM API keys never reside in Android source code or the APK.
 */
class BackendProxyLlmClient(
    private val proxyBaseUrl: String,
    private val model: String,
    private val httpClient: OkHttpClient,
    private val auth: FirebaseAuth? = runCatching { FirebaseAuth.getInstance() }.getOrNull(),
    private val gson: Gson = Gson()
) : LlmService {

    override suspend fun generateTurn(request: LlmTurnRequest): LlmTurnResponse {
        val cleanBase = proxyBaseUrl.trim().trimEnd('/')
        if (cleanBase.isBlank()) {
            throw LlmException(
                "Backend AI proxy URL is not configured.",
                "PROXY_NOT_CONFIGURED"
            )
        }

        val idToken = runCatching { auth?.currentUser?.getIdToken(false)?.await()?.token }.getOrNull()

        return withContext(Dispatchers.IO) {
            val payload = buildProxyPayload(request)
            val reqBuilder = Request.Builder()
                .url("$cleanBase/api/llm/chat")
                .post(gson.toJson(payload).toRequestBody("application/json; charset=utf-8".toMediaType()))

            if (!idToken.isNullOrBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $idToken")
            }

            val raw = try {
                httpClient.newCall(reqBuilder.build()).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val errMsg = runCatching {
                            JsonParser.parseString(body).asJsonObject.get("error")?.asString
                        }.getOrNull() ?: "Backend proxy error (HTTP ${response.code})"
                        throw LlmException(errMsg, "HTTP_${response.code}")
                    }
                    body
                }
            } catch (e: LlmException) {
                throw e
            } catch (e: IOException) {
                throw LlmException(
                    "Could not reach AI backend proxy at $cleanBase: ${e.message}",
                    "NETWORK_ERROR",
                    e
                )
            }

            parseProxyResponse(raw)
        }
    }

    private fun buildProxyPayload(request: LlmTurnRequest): JsonObject {
        return JsonObject().apply {
            addProperty("model", model)
            addProperty("systemPrompt", request.systemPrompt)
            addProperty("temperature", request.temperature)
            add("messages", JsonArray().apply {
                request.messages.forEach { msg ->
                    add(when (msg) {
                        is LlmMessage.User -> JsonObject().apply {
                            addProperty("role", "user")
                            addProperty("text", msg.text)
                        }
                        is LlmMessage.Assistant -> JsonObject().apply {
                            addProperty("role", "assistant")
                            if (!msg.text.isNullOrBlank()) addProperty("text", msg.text)
                            if (msg.rawContent != null) add("rawContent", msg.rawContent)
                            add("toolCalls", JsonArray().apply {
                                msg.toolCalls.forEach { tc ->
                                    add(JsonObject().apply {
                                        addProperty("id", tc.id)
                                        addProperty("name", tc.name)
                                        add("arguments", tc.arguments)
                                    })
                                }
                            })
                        }
                        is LlmMessage.ToolResult -> JsonObject().apply {
                            addProperty("role", "tool")
                            addProperty("callId", msg.callId)
                            addProperty("toolName", msg.toolName)
                            addProperty("resultJson", msg.resultJson)
                        }
                    })
                }
            })
            add("tools", JsonArray().apply {
                request.tools.forEach { decl ->
                    add(JsonObject().apply {
                        addProperty("name", decl.name)
                        addProperty("description", decl.description)
                        add("properties", gson.toJsonTree(decl.properties))
                        add("required", gson.toJsonTree(decl.required))
                    })
                }
            })
        }
    }

    private fun parseProxyResponse(raw: String): LlmTurnResponse {
        val obj = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()
            ?: throw LlmException("Invalid JSON from AI backend proxy", "INVALID_RESPONSE")

        val text = obj.get("text")?.takeIf { it.isJsonPrimitive }?.asString
        val finishReason = obj.get("finishReason")?.takeIf { it.isJsonPrimitive }?.asString
        val rawContent = obj.get("rawAssistantContent")

        val toolCalls = mutableListOf<LlmToolCall>()
        val callsArr = obj.getAsJsonArray("toolCalls") ?: JsonArray()
        for (el in callsArr) {
            if (!el.isJsonObject) continue
            val tcObj = el.asJsonObject
            val id = tcObj.get("id")?.asString ?: UUID.randomUUID().toString()
            val name = tcObj.get("name")?.asString.orEmpty()
            val args = tcObj.get("arguments")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
            if (name.isNotBlank()) {
                toolCalls.add(LlmToolCall(id = id, name = name, arguments = args))
            }
        }

        return LlmTurnResponse(
            text = text?.takeIf { it.isNotBlank() },
            toolCalls = toolCalls,
            rawAssistantContent = rawContent,
            finishReason = finishReason
        )
    }
}
