package com.example.watchme.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class UserPreferences(
    val preferredGenres: List<String> = emptyList(),
    val minHighRatingThreshold: Double = 7.5,
    val maxRuntimeMinutes: Int? = null,
    val preferredLanguage: String = "en",
    val region: String = "US",
    val defaultRecommendationCount: Int = 3
)

interface UserPreferencesSource {
    fun getPreferences(): UserPreferences
}

/**
 * Persists user movie recommendation preferences (thresholds, favorite genres, region, language).
 */
class UserPreferencesRepository(context: Context) : UserPreferencesSource {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(load())
    val preferences: StateFlow<UserPreferences> = _preferences.asStateFlow()

    override fun getPreferences(): UserPreferences = _preferences.value

    fun updatePreferences(updated: UserPreferences) {
        val clampedRating = updated.minHighRatingThreshold.coerceIn(1.0, 9.5)
        val clampedCount = updated.defaultRecommendationCount.coerceIn(1, 10)
        val cleanRegion = updated.region.trim().uppercase().ifBlank { "US" }
        val cleanLang = updated.preferredLanguage.trim().lowercase().ifBlank { "en" }
        val cleanGenres = updated.preferredGenres.mapNotNull { it.trim().takeIf(String::isNotEmpty) }.distinct()

        prefs.edit()
            .putString(KEY_GENRES, cleanGenres.joinToString(","))
            .putFloat(KEY_MIN_RATING, clampedRating.toFloat())
            .apply {
                if (updated.maxRuntimeMinutes != null && updated.maxRuntimeMinutes > 0) {
                    putInt(KEY_MAX_RUNTIME, updated.maxRuntimeMinutes)
                } else {
                    remove(KEY_MAX_RUNTIME)
                }
            }
            .putString(KEY_LANGUAGE, cleanLang)
            .putString(KEY_REGION, cleanRegion)
            .putInt(KEY_REC_COUNT, clampedCount)
            .apply()

        _preferences.value = load()
    }

    private fun load(): UserPreferences {
        val rawGenres = prefs.getString(KEY_GENRES, "").orEmpty()
        val genres = rawGenres.split(",").mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        val minRating = prefs.getFloat(KEY_MIN_RATING, 7.5f).toDouble()
        val maxRuntime = if (prefs.contains(KEY_MAX_RUNTIME)) prefs.getInt(KEY_MAX_RUNTIME, 0).takeIf { it > 0 } else null
        val language = prefs.getString(KEY_LANGUAGE, "en")?.takeIf { it.isNotBlank() } ?: "en"
        val region = prefs.getString(KEY_REGION, "US")?.takeIf { it.isNotBlank() } ?: "US"
        val recCount = prefs.getInt(KEY_REC_COUNT, 3).coerceIn(1, 10)
        return UserPreferences(
            preferredGenres = genres,
            minHighRatingThreshold = minRating,
            maxRuntimeMinutes = maxRuntime,
            preferredLanguage = language,
            region = region,
            defaultRecommendationCount = recCount
        )
    }

    private companion object {
        const val PREFS_NAME = "watchme_user_preferences"
        const val KEY_GENRES = "preferred_genres"
        const val KEY_MIN_RATING = "min_high_rating"
        const val KEY_MAX_RUNTIME = "max_runtime_minutes"
        const val KEY_LANGUAGE = "preferred_language"
        const val KEY_REGION = "region"
        const val KEY_REC_COUNT = "default_rec_count"
    }
}
