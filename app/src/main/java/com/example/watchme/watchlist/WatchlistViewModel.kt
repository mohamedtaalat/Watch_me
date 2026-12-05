package com.example.watchme.watchlist

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.watchme.data.WatchlistRepository
import com.example.watchme.data.local.AppDatabase
import com.example.watchme.model.MovieInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class WatchlistViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = WatchlistRepository(
        AppDatabase.getDatabase(application).watchlistDao()
    )

    val watchlist: StateFlow<List<MovieInfo>> = repository.observeWatchlist()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            repository.syncFromCloudIfAuthenticated()
        }
    }

    fun removeMovie(movie: MovieInfo) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.removeFromWatchlist(movie.id)
        }
    }
}
