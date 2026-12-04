package com.example.watchme.profile

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.watchme.data.AuthRepository
import com.example.watchme.data.ProfileRepository
import com.example.watchme.data.WatchlistRepository
import com.example.watchme.data.local.AppDatabase
import com.example.watchme.model.UserProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProfileUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val profile: UserProfile? = null,
    val watchlistCount: Int = 0,
    val pendingPhotoUri: Uri? = null,
    val pendingRemovePhoto: Boolean = false,
    val message: String? = null
) {
    val displayedPhotoSource: String?
        get() = when {
            pendingRemovePhoto -> null
            pendingPhotoUri != null -> pendingPhotoUri.toString()
            else -> profile?.photoUrl
        }

    val hasAnyPhoto: Boolean
        get() = !displayedPhotoSource.isNullOrBlank()
}

class ProfileViewModel(application: Application) : AndroidViewModel(application) {

    private val profileRepository = ProfileRepository()
    private val authRepository = AuthRepository(profileRepository)
    private val watchlistRepository = WatchlistRepository(
        AppDatabase.getDatabase(application).watchlistDao()
    )

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    init {
        loadProfile()
        viewModelScope.launch {
            watchlistRepository.observeWatchlist().collect { items ->
                _uiState.update { it.copy(watchlistCount = items.size) }
            }
        }
    }

    fun loadProfile() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val result = profileRepository.loadCurrentUserProfile()
            result.onSuccess { profile ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        profile = profile,
                        pendingPhotoUri = null,
                        pendingRemovePhoto = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        message = err.message ?: "Could not load profile"
                    )
                }
            }
        }
    }

    fun selectNewPhoto(uri: Uri) {
        _uiState.update { it.copy(pendingPhotoUri = uri, pendingRemovePhoto = false) }
    }

    fun removePhoto() {
        _uiState.update { it.copy(pendingPhotoUri = null, pendingRemovePhoto = true) }
    }

    fun saveProfile(displayName: String) {
        val state = _uiState.value
        if (state.isSaving) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            val result = profileRepository.updateProfile(
                context = getApplication(),
                displayName = displayName,
                newPhotoUri = state.pendingPhotoUri,
                removePhoto = state.pendingRemovePhoto
            )
            result.onSuccess { updated ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        profile = updated,
                        pendingPhotoUri = null,
                        pendingRemovePhoto = false,
                        message = "Profile updated"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        message = err.message ?: "Could not update profile"
                    )
                }
            }
        }
    }

    fun logout() {
        authRepository.logout()
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }
}
