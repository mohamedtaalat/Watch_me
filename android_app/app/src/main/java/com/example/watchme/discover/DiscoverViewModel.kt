package com.example.watchme.discover

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.watchme.data.AiConfigRepository
import com.example.watchme.data.CatalogResult
import com.example.watchme.data.MovieCatalogRepository
import com.example.watchme.model.MovieDiscoverFilters
import com.example.watchme.model.MovieInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DiscoverCategory(val label: String) {
    TRENDING_TODAY("Trending Today"),
    TRENDING_WEEK("Trending This Week"),
    POPULAR("Popular"),
    TOP_RATED("Top Rated"),
    UPCOMING("Upcoming"),
    CUSTOM_DISCOVER("Filtered")
}

data class DiscoverFilterState(
    val selectedGenres: Set<String> = emptySet(),
    val releaseYear: Int? = null,
    val language: String? = null,
    val minRating: Double? = null,
    val sortBy: String = "popularity.desc"
) {
    val hasActiveFilters: Boolean
        get() = selectedGenres.isNotEmpty() || releaseYear != null || !language.isNullOrBlank() || minRating != null
}

data class DiscoverUiState(
    val category: DiscoverCategory = DiscoverCategory.TRENDING_TODAY,
    val filters: DiscoverFilterState = DiscoverFilterState(),
    val availableGenres: List<String> = emptyList(),
    val movies: List<MovieInfo> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class DiscoverViewModel(application: Application) : AndroidViewModel(application) {

    private val aiConfigRepository = AiConfigRepository(application)
    private val catalogRepository = MovieCatalogRepository(aiConfigRepository = aiConfigRepository)

    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    init {
        loadGenres()
        selectCategory(DiscoverCategory.TRENDING_TODAY)
    }

    private fun loadGenres() {
        viewModelScope.launch {
            when (val result = catalogRepository.getAvailableGenres()) {
                is CatalogResult.Success -> {
                    _uiState.update { it.copy(availableGenres = result.data) }
                }
                is CatalogResult.Error -> Unit
            }
        }
    }

    fun selectCategory(category: DiscoverCategory) {
        if (category == DiscoverCategory.CUSTOM_DISCOVER) {
            applyFilters(_uiState.value.filters)
            return
        }
        _uiState.update {
            it.copy(
                category = category,
                isLoading = true,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            val result = when (category) {
                DiscoverCategory.TRENDING_TODAY -> catalogRepository.getTrendingMovies("day")
                DiscoverCategory.TRENDING_WEEK -> catalogRepository.getTrendingMovies("week")
                DiscoverCategory.POPULAR -> catalogRepository.getPopularMovies()
                DiscoverCategory.TOP_RATED -> catalogRepository.getTopRatedMovies()
                DiscoverCategory.UPCOMING -> catalogRepository.getUpcomingMovies()
                DiscoverCategory.CUSTOM_DISCOVER -> return@launch
            }
            handleResult(result)
        }
    }

    fun applyFilters(filters: DiscoverFilterState) {
        _uiState.update {
            it.copy(
                category = DiscoverCategory.CUSTOM_DISCOVER,
                filters = filters,
                isLoading = true,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            val result = catalogRepository.discoverMovies(
                MovieDiscoverFilters(
                    genres = filters.selectedGenres.toList(),
                    minRating = filters.minRating,
                    releaseYear = filters.releaseYear,
                    language = filters.language?.takeIf { it.isNotBlank() },
                    sortBy = filters.sortBy,
                    limit = 15
                )
            )
            handleResult(result)
        }
    }

    fun clearFilters() {
        _uiState.update { it.copy(filters = DiscoverFilterState()) }
        selectCategory(DiscoverCategory.TRENDING_TODAY)
    }

    private fun handleResult(result: CatalogResult<List<MovieInfo>>) {
        when (result) {
            is CatalogResult.Success -> {
                _uiState.update {
                    it.copy(
                        movies = result.data,
                        isLoading = false,
                        errorMessage = if (result.data.isEmpty()) "No movies found." else null
                    )
                }
            }
            is CatalogResult.Error -> {
                _uiState.update {
                    it.copy(
                        movies = emptyList(),
                        isLoading = false,
                        errorMessage = result.message
                    )
                }
            }
        }
    }
}
