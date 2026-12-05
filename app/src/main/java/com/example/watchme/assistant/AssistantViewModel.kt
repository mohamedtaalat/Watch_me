package com.example.watchme.assistant

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.watchme.R
import com.example.watchme.agent.MovieAssistantAgent
import com.example.watchme.agent.llm.LlmServiceFactory
import com.example.watchme.agent.model.ChatMessage
import com.example.watchme.agent.model.ChatRole
import com.example.watchme.agent.tools.MovieToolsFactory
import com.example.watchme.agent.tools.ToolRegistry
import com.example.watchme.data.AiConfigRepository
import com.example.watchme.data.AiRuntimeConfig
import com.example.watchme.data.AddWatchlistResult
import com.example.watchme.data.LlmProviderType
import com.example.watchme.data.MovieCatalogRepository
import com.example.watchme.data.MovieHistoryRepository
import com.example.watchme.data.UserPreferences
import com.example.watchme.data.UserPreferencesRepository
import com.example.watchme.data.WatchlistRepository
import com.example.watchme.data.local.AppDatabase
import com.example.watchme.model.MovieInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AssistantUiState(
    val messages: List<ChatMessage> = emptyList(),
    val isLoading: Boolean = false,
    val progressText: String = "",
    val aiConfig: AiRuntimeConfig,
    val userPreferences: UserPreferences,
    val toastMessage: String? = null
)

class AssistantViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application)
    private val aiConfigRepository = AiConfigRepository(application)
    private val preferencesRepository = UserPreferencesRepository(application)
    private val watchlistRepository = WatchlistRepository(database.watchlistDao())
    private val movieHistoryRepository = MovieHistoryRepository(database.movieHistoryDao())
    private val catalogRepository = MovieCatalogRepository(
        movieHistoryRepository = movieHistoryRepository,
        aiConfigRepository = aiConfigRepository
    )

    private val toolRegistry = ToolRegistry(
        MovieToolsFactory.createAll(
            catalogRepository = catalogRepository,
            watchlistRepository = watchlistRepository,
            preferencesRepository = preferencesRepository
        )
    )
    private val llmFactory = LlmServiceFactory(aiConfigRepository)
    private val agent = MovieAssistantAgent(
        llmServiceProvider = { llmFactory.create() },
        toolRegistry = toolRegistry,
        watchlistRepository = watchlistRepository
    )

    private val welcomeMessage = ChatMessage(
        role = ChatRole.ASSISTANT,
        text = application.getString(R.string.assistant_welcome)
    )

    private val _uiState = MutableStateFlow(
        AssistantUiState(
            messages = listOf(welcomeMessage),
            aiConfig = aiConfigRepository.currentConfig(),
            userPreferences = preferencesRepository.getPreferences()
        )
    )
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    init {
        viewModelScope.launch {
            watchlistRepository.observeWatchlist().collect { savedMovies ->
                val savedIds = buildSet {
                    savedMovies.forEach { m ->
                        add(m.id)
                        m.imdbId?.let { add(it) }
                        m.tmdbId?.let { add("tmdb:$it") }
                    }
                }
                _uiState.update { state ->
                    val updatedMsgs = state.messages.map { msg ->
                        if (msg.recommendations.isEmpty()) msg
                        else msg.copy(
                            recommendations = msg.recommendations.map { rec ->
                                val inList = rec.movie.id in savedIds ||
                                    (rec.movie.imdbId != null && rec.movie.imdbId in savedIds) ||
                                    (rec.movie.tmdbId != null && "tmdb:${rec.movie.tmdbId}" in savedIds)
                                rec.copy(isInWatchlist = inList)
                            }
                        )
                    }
                    state.copy(messages = updatedMsgs)
                }
            }
        }

        viewModelScope.launch {
            aiConfigRepository.config.collect { cfg ->
                _uiState.update { it.copy(aiConfig = cfg) }
            }
        }

        viewModelScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                _uiState.update { it.copy(userPreferences = prefs) }
            }
        }
    }

    fun sendMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isBlank() || _uiState.value.isLoading) return

        val userMsg = ChatMessage(role = ChatRole.USER, text = prompt)
        _uiState.update {
            it.copy(
                messages = it.messages + userMsg,
                isLoading = true,
                progressText = "Understanding your request..."
            )
        }

        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            val result = agent.handleUserRequest(prompt) { event ->
                _uiState.update { it.copy(progressText = event.statusText) }
            }

            result.onSuccess { outcome ->
                val assistantMsg = ChatMessage(
                    role = ChatRole.ASSISTANT,
                    text = outcome.message,
                    recommendations = outcome.recommendations,
                    watchProviders = outcome.watchProviders,
                    toolTrace = outcome.toolTrace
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
                    text = err.message ?: "Something went wrong while running the assistant.",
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
        agent.clearConversation()
        _uiState.update {
            it.copy(
                messages = listOf(welcomeMessage),
                isLoading = false,
                progressText = ""
            )
        }
    }

    fun saveSettings(
        preferences: UserPreferences,
        providerType: LlmProviderType,
        proxyBaseUrl: String,
        modelName: String,
        openAiBaseUrl: String,
        directApiKey: String,
        tmdbApiKey: String
    ) {
        preferencesRepository.updatePreferences(preferences)
        aiConfigRepository.updateConfig(
            providerType = providerType,
            proxyBaseUrl = proxyBaseUrl,
            modelName = modelName,
            openAiBaseUrl = openAiBaseUrl,
            directApiKey = directApiKey,
            tmdbApiKey = tmdbApiKey
        )
        _uiState.update { it.copy(toastMessage = "Preferences and AI settings saved") }
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }
}
