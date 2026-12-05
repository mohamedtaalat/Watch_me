package com.example.watchme.assistant

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.watchme.R
import com.example.watchme.agent.model.ChatMessage
import com.example.watchme.agent.model.ChatRole
import com.example.watchme.data.AddWatchlistResult
import com.example.watchme.data.WatchlistRepository
import com.example.watchme.data.local.AppDatabase
import com.example.watchme.model.MovieInfo
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

data class AssistantUiState(
    val messages: List<ChatMessage> = emptyList(),
    val isLoading: Boolean = false,
    val progressText: String = "",
    val toastMessage: String? = null
)

class AssistantViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val GEMINI_API_KEY = "" // TODO: Load from BuildConfig or local.properties
        private const val GEMINI_MODEL = "gemini-3.5-flash-lite"
        private const val SYSTEM_PROMPT =
            "You are WatchMe's friendly movie assistant. Help the user discover movies, answer questions about films, and give clear, concise recommendations."
    }

    private val database = AppDatabase.getDatabase(application)
    private val watchlistRepository = WatchlistRepository(database.watchlistDao())

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
    private val gson = Gson()

    private val conversationHistory = mutableListOf<Pair<String, String>>() // role ("user" | "model") to text

    private val welcomeMessage = ChatMessage(
        role = ChatRole.ASSISTANT,
        text = application.getString(R.string.assistant_welcome)
    )

    private val _uiState = MutableStateFlow(
        AssistantUiState(
            messages = listOf(welcomeMessage)
        )
    )
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    fun sendMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isBlank() || _uiState.value.isLoading) return

        val userMsg = ChatMessage(role = ChatRole.USER, text = prompt)
        _uiState.update {
            it.copy(
                messages = it.messages + userMsg,
                isLoading = true,
                progressText = "Thinking..."
            )
        }

        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            val result = runCatching { callGemini(prompt) }

            result.onSuccess { replyText ->
                conversationHistory.add("user" to prompt)
                conversationHistory.add("model" to replyText)

                val assistantMsg = ChatMessage(
                    role = ChatRole.ASSISTANT,
                    text = replyText
                )
                _uiState.update {
                    it.copy(
                        messages = it.messages + assistantMsg,
                        isLoading = false,
                        progressText = ""
                    )
                }
            }.onFailure { err ->
                val errMsg = ChatMessage(
                    role = ChatRole.ERROR,
                    text = err.message ?: "Something went wrong while contacting Gemini.",
                    failedUserPrompt = prompt
                )
                _uiState.update {
                    it.copy(
                        messages = it.messages + errMsg,
                        isLoading = false,
                        progressText = ""
                    )
                }
            }
        }
    }

    private suspend fun callGemini(prompt: String): String = withContext(Dispatchers.IO) {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$GEMINI_MODEL:generateContent?key=$GEMINI_API_KEY"

        val contents = JsonArray().apply {
            for ((role, text) in conversationHistory) {
                add(JsonObject().apply {
                    addProperty("role", role)
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply { addProperty("text", text) })
                    })
                })
            }
            add(JsonObject().apply {
                addProperty("role", "user")
                add("parts", JsonArray().apply {
                    add(JsonObject().apply { addProperty("text", prompt) })
                })
            })
        }

        val payload = JsonObject().apply {
            add("systemInstruction", JsonObject().apply {
                add("parts", JsonArray().apply {
                    add(JsonObject().apply { addProperty("text", SYSTEM_PROMPT) })
                })
            })
            add("contents", contents)
        }

        val request = Request.Builder()
            .url(url)
            .post(gson.toJson(payload).toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val responseBody = try {
            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiErr = runCatching {
                        JsonParser.parseString(raw).asJsonObject
                            .getAsJsonObject("error")
                            ?.get("message")
                            ?.asString
                    }.getOrNull()
                    throw IllegalStateException(apiErr ?: "Gemini API error (HTTP ${response.code})")
                }
                raw
            }
        } catch (e: IOException) {
            throw IllegalStateException("Network error contacting Gemini: ${e.message}", e)
        }

        val root = JsonParser.parseString(responseBody).asJsonObject
        val candidates = root.getAsJsonArray("candidates")
        val firstCandidate = candidates?.firstOrNull()?.asJsonObject
        val parts = firstCandidate?.getAsJsonObject("content")?.getAsJsonArray("parts")
        val text = parts
            ?.mapNotNull { it.asJsonObject.get("text")?.asString }
            ?.joinToString("")
            ?.trim()

        if (text.isNullOrBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }
        text
    }

    fun retryMessage(errorMsg: ChatMessage) {
        val prompt = errorMsg.failedUserPrompt ?: return
        _uiState.update { state ->
            state.copy(messages = state.messages.filterNot { it.id == errorMsg.id })
        }
        sendMessage(prompt)
    }

    fun toggleWatchlist(movie: MovieInfo) {
        viewModelScope.launch(Dispatchers.IO) {
            val currentlySaved = watchlistRepository.isInWatchlist(movie.id, movie.imdbId, movie.tmdbId)
            val feedback = if (currentlySaved) {
                watchlistRepository.removeFromWatchlist(movie.id)
                "Removed \"${movie.title}\" from watchlist"
            } else {
                when (watchlistRepository.addToWatchlist(movie)) {
                    is AddWatchlistResult.Added -> "Added \"${movie.title}\" to watchlist"
                    is AddWatchlistResult.AlreadyExists -> "\"${movie.title}\" is already in your watchlist"
                    is AddWatchlistResult.Error -> "Could not update watchlist"
                }
            }
            _uiState.update { it.copy(toastMessage = feedback) }
        }
    }

    fun clearChat() {
        activeJob?.cancel()
        conversationHistory.clear()
        _uiState.update {
            it.copy(
                messages = listOf(welcomeMessage),
                isLoading = false,
                progressText = ""
            )
        }
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }
}
