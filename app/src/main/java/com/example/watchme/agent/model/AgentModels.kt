package com.example.watchme.agent.model

import com.example.watchme.model.MovieInfo
import com.example.watchme.model.WatchProvidersInfo
import java.util.UUID

enum class ChatRole {
    USER,
    ASSISTANT,
    ERROR
}

data class RecommendedMovie(
    val movie: MovieInfo,
    val reason: String,
    val isInWatchlist: Boolean = false
)

data class ToolExecutionRecord(
    val toolName: String,
    val summary: String,
    val success: Boolean
)

data class AgentProgressEvent(
    val statusText: String,
    val toolName: String? = null
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: ChatRole,
    val text: String,
    val recommendations: List<RecommendedMovie> = emptyList(),
    val watchProviders: List<WatchProvidersInfo> = emptyList(),
    val toolTrace: List<ToolExecutionRecord> = emptyList(),
    val failedUserPrompt: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)
