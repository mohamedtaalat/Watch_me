package com.example.watchme.agent.tools

import com.example.watchme.model.MovieInfo
import com.example.watchme.model.WatchProvidersInfo
import com.google.gson.JsonObject

data class ToolPropertySpec(
    val type: String, // "string", "integer", "number", "boolean", "array"
    val description: String,
    val itemType: String? = null,
    val enumValues: List<String>? = null
)

data class ToolDeclaration(
    val name: String,
    val description: String,
    val properties: Map<String, ToolPropertySpec>,
    val required: List<String> = emptyList()
)

data class ToolExecutionResult(
    val success: Boolean,
    val payloadJson: String,
    val progressLabel: String,
    val summary: String,
    val discoveredMovies: List<MovieInfo> = emptyList(),
    val discoveredProviders: WatchProvidersInfo? = null
)

interface AgentTool {
    val declaration: ToolDeclaration
    fun progressLabel(args: JsonObject): String
    suspend fun execute(args: JsonObject): ToolExecutionResult
}
