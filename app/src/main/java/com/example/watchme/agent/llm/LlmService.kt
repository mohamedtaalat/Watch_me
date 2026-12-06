package com.example.watchme.agent.llm

import com.example.watchme.agent.tools.ToolDeclaration
import com.google.gson.JsonElement
import com.google.gson.JsonObject

sealed interface LlmMessage {
    data class User(val text: String) : LlmMessage
    data class Assistant(
        val text: String? = null,
        val toolCalls: List<LlmToolCall> = emptyList(),
        val rawContent: JsonElement? = null
    ) : LlmMessage
    data class ToolResult(
        val callId: String,
        val toolName: String,
        val resultJson: String
    ) : LlmMessage
}

data class LlmToolCall(
    val id: String,
    val name: String,
    val arguments: JsonObject
)

data class LlmTurnRequest(
    val systemPrompt: String,
    val messages: List<LlmMessage>,
    val tools: List<ToolDeclaration>,
    val temperature: Double = 0.2
)

data class LlmTurnResponse(
    val text: String? = null,
    val toolCalls: List<LlmToolCall> = emptyList(),
    val rawAssistantContent: JsonElement? = null,
    val finishReason: String? = null
)

class LlmException(
    message: String,
    val code: String = "LLM_ERROR",
    cause: Throwable? = null
) : Exception(message, cause)

interface LlmService {
    suspend fun generateTurn(request: LlmTurnRequest): LlmTurnResponse
}
