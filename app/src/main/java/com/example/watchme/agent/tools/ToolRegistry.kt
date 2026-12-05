package com.example.watchme.agent.tools

import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.withTimeout

/**
 * Central registry that exposes tool schemas to the LLM and validates/dispatches tool calls.
 */
class ToolRegistry(
    tools: List<AgentTool>,
    private val toolTimeoutMs: Long = 25_000L
) {
    private val toolMap: Map<String, AgentTool> = tools.associateBy { it.declaration.name }
    private val gson = Gson()

    fun declarations(): List<ToolDeclaration> = toolMap.values.map { it.declaration }

    fun progressLabelFor(toolName: String, args: JsonObject): String {
        val tool = toolMap[toolName] ?: return "Running $toolName..."
        return runCatching { tool.progressLabel(args) }.getOrElse { "Running $toolName..." }
    }

    suspend fun execute(toolName: String, args: JsonObject): ToolExecutionResult {
        val tool = toolMap[toolName]
            ?: return ToolExecutionResult(
                success = false,
                payloadJson = errorJson("UNKNOWN_TOOL", "Tool '$toolName' is not registered."),
                progressLabel = "Unknown tool: $toolName",
                summary = "Unknown tool '$toolName'"
            )

        // Validate required parameters before executing tool
        val missing = tool.declaration.required.filter { req ->
            !args.has(req) || args.get(req).isJsonNull ||
                (args.get(req).isJsonPrimitive && args.get(req).asJsonPrimitive.isString && args.get(req).asString.isBlank())
        }
        if (missing.isNotEmpty()) {
            val msg = "Missing required argument(s) for $toolName: ${missing.joinToString(", ")}"
            return ToolExecutionResult(
                success = false,
                payloadJson = errorJson("INVALID_ARGUMENTS", msg),
                progressLabel = tool.progressLabel(args),
                summary = msg
            )
        }

        return try {
            withTimeout(toolTimeoutMs) {
                tool.execute(args)
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            val msg = "Tool '$toolName' timed out after ${toolTimeoutMs / 1000}s"
            ToolExecutionResult(
                success = false,
                payloadJson = errorJson("TIMEOUT", msg),
                progressLabel = tool.progressLabel(args),
                summary = msg
            )
        } catch (e: Exception) {
            val msg = e.message ?: "Unexpected error executing $toolName"
            ToolExecutionResult(
                success = false,
                payloadJson = errorJson("TOOL_EXECUTION_ERROR", msg),
                progressLabel = tool.progressLabel(args),
                summary = msg
            )
        }
    }

    private fun errorJson(code: String, message: String): String {
        return gson.toJson(mapOf("error" to mapOf("code" to code, "message" to message)))
    }
}
