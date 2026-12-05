package com.example.watchme.agent

import com.example.watchme.agent.llm.LlmException
import com.example.watchme.agent.llm.LlmMessage
import com.example.watchme.agent.llm.LlmService
import com.example.watchme.agent.llm.LlmTurnRequest
import com.example.watchme.agent.model.AgentProgressEvent
import com.example.watchme.agent.model.RecommendedMovie
import com.example.watchme.agent.model.ToolExecutionRecord
import com.example.watchme.agent.tools.ToolRegistry
import com.example.watchme.data.WatchlistRepository
import com.example.watchme.model.MovieInfo
import com.example.watchme.model.WatchProvidersInfo
import com.google.gson.JsonParser
import java.util.concurrent.ConcurrentHashMap

data class AgentOutcome(
    val message: String,
    val recommendations: List<RecommendedMovie> = emptyList(),
    val watchProviders: List<WatchProvidersInfo> = emptyList(),
    val toolTrace: List<ToolExecutionRecord> = emptyList()
)

/**
 * Genuine tool-calling AI Agent Orchestrator.
 * Executes a multi-step native function-calling loop, enforces real API grounding
 * (rejecting hallucinated movies), tracks live execution progress, and manages watchlist state.
 */
class MovieAssistantAgent(
    private val llmServiceProvider: () -> LlmService?,
    private val toolRegistry: ToolRegistry,
    private val watchlistRepository: WatchlistRepository
) {
    private val conversationHistory = mutableListOf<LlmMessage>()
    private val retrievedMoviesById = ConcurrentHashMap<String, MovieInfo>()

    fun clearConversation() {
        conversationHistory.clear()
        retrievedMoviesById.clear()
    }

    suspend fun handleUserRequest(
        userPrompt: String,
        onProgress: (AgentProgressEvent) -> Unit
    ): Result<AgentOutcome> {
        val cleanPrompt = userPrompt.trim()
        if (cleanPrompt.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter a movie request."))
        }

        val llm = llmServiceProvider()
            ?: return Result.failure(
                LlmException(
                    "AI provider is not configured yet. Tap Settings (top-right) to connect your backend proxy URL or select an LLM provider.",
                    "LLM_NOT_CONFIGURED"
                )
            )

        onProgress(AgentProgressEvent("Understanding your request..."))

        // Work on a copy of conversation history so failed turns don't corrupt state
        val workingMessages = conversationHistory.toMutableList()
        workingMessages.add(LlmMessage.User(cleanPrompt))

        val toolDeclarations = toolRegistry.declarations()
        val toolTrace = mutableListOf<ToolExecutionRecord>()
        val collectedProviders = mutableListOf<WatchProvidersInfo>()

        var finalAssistantText: String? = null
        var step = 0

        try {
            while (step < MAX_TOOL_STEPS) {
                step++
                val turnResponse = llm.generateTurn(
                    LlmTurnRequest(
                        systemPrompt = SYSTEM_PROMPT,
                        messages = workingMessages,
                        tools = toolDeclarations,
                        temperature = 0.2
                    )
                )

                if (turnResponse.toolCalls.isEmpty()) {
                    finalAssistantText = turnResponse.text
                    workingMessages.add(
                        LlmMessage.Assistant(
                            text = turnResponse.text,
                            rawContent = turnResponse.rawAssistantContent
                        )
                    )
                    break
                }

                // Append the assistant's tool-call turn before executing tools
                workingMessages.add(
                    LlmMessage.Assistant(
                        text = turnResponse.text,
                        toolCalls = turnResponse.toolCalls,
                        rawContent = turnResponse.rawAssistantContent
                    )
                )

                for (call in turnResponse.toolCalls) {
                    val progressMsg = toolRegistry.progressLabelFor(call.name, call.arguments)
                    onProgress(AgentProgressEvent(progressMsg, call.name))

                    val outcome = toolRegistry.execute(call.name, call.arguments)
                    outcome.discoveredMovies.forEach { indexRetrievedMovie(it) }
                    outcome.discoveredProviders?.let { collectedProviders.add(it) }

                    toolTrace.add(
                        ToolExecutionRecord(
                            toolName = call.name,
                            summary = outcome.summary,
                            success = outcome.success
                        )
                    )

                    workingMessages.add(
                        LlmMessage.ToolResult(
                            callId = call.id,
                            toolName = call.name,
                            resultJson = outcome.payloadJson
                        )
                    )
                }

                // Provide high-level analysis feedback between multi-step tool batches
                if (step >= 2) {
                    onProgress(AgentProgressEvent("Ranking recommendations..."))
                }
            }

            if (finalAssistantText.isNullOrBlank()) {
                onProgress(AgentProgressEvent("Preparing your results..."))
                val summaryTurn = llm.generateTurn(
                    LlmTurnRequest(
                        systemPrompt = SYSTEM_PROMPT,
                        messages = workingMessages + LlmMessage.User(
                            "Please summarize your findings now using the JSON format based only on the tool results already retrieved."
                        ),
                        tools = emptyList(),
                        temperature = 0.2
                    )
                )
                finalAssistantText = summaryTurn.text
                if (!finalAssistantText.isNullOrBlank()) {
                    workingMessages.add(LlmMessage.Assistant(text = finalAssistantText))
                }
            } else {
                onProgress(AgentProgressEvent("Preparing your results..."))
            }

            val parsed = parseStructuredFinalResponse(finalAssistantText.orEmpty())
            val groundedRecommendations = hydrateAndVerifyRecommendations(parsed.recommendations)

            // Persist bounded conversation history (keep last 16 messages)
            conversationHistory.clear()
            conversationHistory.addAll(workingMessages.takeLast(MAX_HISTORY_MESSAGES))

            return Result.success(
                AgentOutcome(
                    message = parsed.message.ifBlank {
                        "I checked the movie database, but could not generate a summary."
                    },
                    recommendations = groundedRecommendations,
                    watchProviders = collectedProviders.distinctBy { "${it.movieId}:${it.region}" },
                    toolTrace = toolTrace
                )
            )
        } catch (e: LlmException) {
            return Result.failure(e)
        } catch (e: Exception) {
            return Result.failure(
                LlmException(e.message ?: "Unexpected agent execution failure", "AGENT_ERROR", e)
            )
        }
    }

    private fun indexRetrievedMovie(movie: MovieInfo) {
        retrievedMoviesById[movie.id] = movie
        movie.imdbId?.let { retrievedMoviesById[it] = movie }
        movie.tmdbId?.let { retrievedMoviesById["tmdb:$it"] = movie; retrievedMoviesById[it.toString()] = movie }
    }

    private suspend fun hydrateAndVerifyRecommendations(
        rawRecs: List<ParsedRecommendation>
    ): List<RecommendedMovie> {
        val result = mutableListOf<RecommendedMovie>()
        val seenIds = mutableSetOf<String>()

        for (rec in rawRecs) {
            // Strictly look up in tool-retrieved registry so hallucinated IDs are never rendered
            val realMovie = retrievedMoviesById[rec.movieId.trim()] ?: continue
            if (!seenIds.add(realMovie.id)) continue

            val inWatchlist = watchlistRepository.isInWatchlist(
                movieId = realMovie.id,
                imdbId = realMovie.imdbId,
                tmdbId = realMovie.tmdbId
            )
            result.add(
                RecommendedMovie(
                    movie = realMovie,
                    reason = rec.reason.trim().ifBlank {
                        "Matches your criteria based on genre, rating, and runtime."
                    },
                    isInWatchlist = inWatchlist
                )
            )
        }
        return result
    }

    private data class ParsedRecommendation(val movieId: String, val reason: String)
    private data class ParsedFinalResponse(val message: String, val recommendations: List<ParsedRecommendation>)

    private fun parseStructuredFinalResponse(rawText: String): ParsedFinalResponse {
        val trimmed = rawText.trim()
        val jsonCandidate = extractJsonObject(trimmed)
        if (jsonCandidate != null) {
            val parsedObj = runCatching { JsonParser.parseString(jsonCandidate).asJsonObject }.getOrNull()
            if (parsedObj != null) {
                val message = parsedObj.get("message")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val recs = mutableListOf<ParsedRecommendation>()
                val arr = parsedObj.getAsJsonArray("recommendations")
                arr?.forEach { el ->
                    if (el.isJsonObject) {
                        val obj = el.asJsonObject
                        val id = obj.get("movie_id")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                        val reason = obj.get("reason")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                        if (id.isNotBlank()) {
                            recs.add(ParsedRecommendation(id, reason))
                        }
                    }
                }
                if (message.isNotBlank() || recs.isNotEmpty()) {
                    return ParsedFinalResponse(message, recs)
                }
            }
        }
        return ParsedFinalResponse(message = trimmed, recommendations = emptyList())
    }

    private fun extractJsonObject(text: String): String? {
        val fenceRegex = Regex("```(?:json)?\\s*(\\{[\\s\\S]*\\})\\s*```", RegexOption.IGNORE_CASE)
        fenceRegex.find(text)?.groupValues?.getOrNull(1)?.let { return it }

        val firstBrace = text.indexOf('{')
        val lastBrace = text.lastIndexOf('}')
        if (firstBrace in 0 until lastBrace) {
            return text.substring(firstBrace, lastBrace + 1)
        }
        return null
    }

    companion object {
        private const val MAX_TOOL_STEPS = 8
        private const val MAX_HISTORY_MESSAGES = 16

        private val SYSTEM_PROMPT = """
            You are WatchMe AI Movie Assistant, a genuine tool-calling movie recommendation and watchlist assistant.

            CORE RULES:
            1. NEVER invent, guess, or recall movie facts (titles, IDs, ratings, runtimes, genres, overviews, posters, or streaming providers) from memory.
            2. ALWAYS call the provided tools to retrieve real movie data, watchlist items, user preferences, and streaming providers before answering.
            3. When a user says "high rating" or doesn't specify count/region, call get_user_preferences first to learn their rating threshold, preferred genres, region, and default recommendation count.
            4. For requests like "movies like X with constraints (runtime < 120, high rating)":
               - First call search_movies(query="X") and get_movie_details if needed to identify the reference movie and its genres.
               - Call get_similar_movies(movie_id) and/or discover_movies(genres, min_rating, max_runtime) to gather real candidates.
               - Inspect runtimes and ratings carefully. Strictly exclude movies that violate runtime or rating limits. If runtime_minutes or rating is null/missing, NEVER assume it satisfies a numeric constraint—exclude it or explain that metadata was unavailable.
               - Rank valid candidates by similarity, genre relevance, rating, runtime fit, and user preferences.
            5. For watchlist requests:
               - Use get_watchlist() to inspect saved movies and filter by any user criteria (e.g. runtime < 100 minutes).
               - When asked to save/add movies (e.g. "find 5 action movies and save the best 2"), first discover/compare candidates, then call add_to_watchlist(movie_id) for the selected movies, and confirm which ones were added or already saved.
            6. For streaming availability ("Where can I watch X?"):
               - Identify the movie via search_movies, then call get_watch_providers(movie_id). If unavailable, state so clearly.
            7. If a movie does not exist, a search returns empty, or a tool returns an error (such as TMDB not configured), explain the exact situation honestly without making up recommendations.
            8. If the user's request is too ambiguous, ask a concise clarifying question or state your assumptions after checking user preferences.

            FINAL RESPONSE FORMAT:
            When you are finished calling tools and ready to respond to the user, respond ONLY with a valid JSON object (no extra text outside JSON):
            {
              "message": "Your helpful, natural-language explanation to the user referencing real facts from tool outputs.",
              "recommendations": [
                {
                  "movie_id": "exact movie_id returned by a tool",
                  "reason": "1-2 sentences explaining why this movie fits the user's request using real retrieved genres, rating, and runtime."
                }
              ]
            }
            Include "recommendations": [] when no movies should be displayed as cards (e.g., empty results, non-existent movie, or error).
        """.trimIndent()
    }
}
