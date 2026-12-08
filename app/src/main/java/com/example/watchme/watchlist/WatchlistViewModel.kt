package com.example.watchme.watchlist

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.watchme.data.WatchlistRepository
import com.example.watchme.data.local.AppDatabase
import com.example.watchme.data.local.entity.WatchlistEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class WatchStatusFilter {
    ALL,
    TO_WATCH,
    WATCHED
}

enum class WatchlistSort {
    ADDED_NEWEST,
    TITLE_ASC,
    RATING_DESC,
    YEAR_DESC
}

class WatchlistViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = WatchlistRepository(
        AppDatabase.getDatabase(application).watchlistDao()
    )

    private val _statusFilter = MutableStateFlow(WatchStatusFilter.ALL)
    val statusFilter: StateFlow<WatchStatusFilter> = _statusFilter.asStateFlow()

    private val _sortOption = MutableStateFlow(WatchlistSort.ADDED_NEWEST)
    val sortOption: StateFlow<WatchlistSort> = _sortOption.asStateFlow()

    private val _selectedCollection = MutableStateFlow(ALL_COLLECTIONS)
    val selectedCollection: StateFlow<String> = _selectedCollection.asStateFlow()

    private val allEntries = repository.observeWatchlistEntries()

    val collections: StateFlow<List<String>> = allEntries
        .map { entries ->
            val names = entries.map { it.collectionName.ifBlank { DEFAULT_COLLECTION } }
                .distinct()
                .sorted()
            listOf(ALL_COLLECTIONS) + names
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = listOf(ALL_COLLECTIONS)
        )

    val watchlist: StateFlow<List<WatchlistEntity>> = combine(
        allEntries,
        _statusFilter,
        _selectedCollection,
        _sortOption
    ) { entries, status, collection, sort ->
        entries
            .filter { entry ->
                when (status) {
                    WatchStatusFilter.ALL -> true
                    WatchStatusFilter.TO_WATCH -> !entry.isWatched
                    WatchStatusFilter.WATCHED -> entry.isWatched
                }
            }
            .filter { entry ->
                collection == ALL_COLLECTIONS ||
                    entry.collectionName.ifBlank { DEFAULT_COLLECTION } == collection
            }
            .let { filtered ->
                when (sort) {
                    WatchlistSort.ADDED_NEWEST -> filtered.sortedByDescending { it.addedAt }
                    WatchlistSort.TITLE_ASC -> filtered.sortedBy { it.title.lowercase() }
                    WatchlistSort.RATING_DESC -> filtered.sortedByDescending {
                        it.userRating?.toDouble() ?: it.rating ?: -1.0
                    }
                    WatchlistSort.YEAR_DESC -> filtered.sortedByDescending { it.releaseYear ?: 0 }
                }
            }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            repository.syncFromCloudIfAuthenticated()
        }
    }

    fun setStatusFilter(filter: WatchStatusFilter) {
        _statusFilter.value = filter
    }

    fun setSortOption(sort: WatchlistSort) {
        _sortOption.value = sort
    }

    fun setCollectionFilter(collection: String) {
        _selectedCollection.value = collection
    }

    fun toggleWatched(movieId: String, watched: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.toggleWatched(movieId, watched)
        }
    }

    fun updateRatingAndNotes(movieId: String, rating: Float?, notes: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateUserRatingAndNotes(movieId, rating, notes)
        }
    }

    fun moveToCollection(movieId: String, collectionName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateCollection(movieId, collectionName)
        }
    }

    fun removeMovie(movieId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.removeFromWatchlist(movieId)
        }
    }

    companion object {
        const val ALL_COLLECTIONS = "All"
        const val DEFAULT_COLLECTION = "Watchlist"
    }
}
