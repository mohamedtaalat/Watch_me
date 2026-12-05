package com.example.watchme.agent.ranking

import com.example.watchme.model.MovieInfo
import kotlin.math.ln

data class MovieFilterCriteria(
    val minRating: Double? = null,
    val maxRuntimeMinutes: Int? = null,
    val maxRuntimeExclusive: Boolean = true,
    val preferredGenres: List<String> = emptyList(),
    val requiredLanguage: String? = null,
    val excludeMovieIds: Set<String> = emptySet()
)

data class FilterSummary(
    val passed: List<MovieInfo>,
    val excludedByRuntime: Int,
    val excludedByRating: Int,
    val excludedMissingMetadata: Int
)

/**
 * Deterministic filtering and ranking engine for retrieved movies.
 * Missing runtime or rating values are never assumed to satisfy strict numeric constraints.
 */
object MovieFilterAndRanker {

    fun filterMovies(movies: List<MovieInfo>, criteria: MovieFilterCriteria): FilterSummary {
        val passed = mutableListOf<MovieInfo>()
        var excludedRuntime = 0
        var excludedRating = 0
        var excludedMissing = 0

        for (movie in movies) {
            if (isExcludedId(movie, criteria.excludeMovieIds)) continue

            if (criteria.requiredLanguage != null) {
                val lang = movie.originalLanguage?.lowercase().orEmpty()
                if (lang.isNotBlank() && !lang.contains(criteria.requiredLanguage.lowercase())) {
                    continue
                }
            }

            if (criteria.maxRuntimeMinutes != null) {
                val runtime = movie.runtimeMinutes
                if (runtime == null) {
                    excludedMissing++
                    continue
                }
                val violates = if (criteria.maxRuntimeExclusive) {
                    runtime >= criteria.maxRuntimeMinutes
                } else {
                    runtime > criteria.maxRuntimeMinutes
                }
                if (violates) {
                    excludedRuntime++
                    continue
                }
            }

            if (criteria.minRating != null) {
                val rating = movie.rating
                if (rating == null) {
                    excludedMissing++
                    continue
                }
                if (rating < criteria.minRating) {
                    excludedRating++
                    continue
                }
            }

            passed.add(movie)
        }

        return FilterSummary(
            passed = passed,
            excludedByRuntime = excludedRuntime,
            excludedByRating = excludedRating,
            excludedMissingMetadata = excludedMissing
        )
    }

    fun rankMovies(
        movies: List<MovieInfo>,
        preferredGenres: List<String> = emptyList(),
        preferredLanguage: String? = null,
        maxRuntimeMinutes: Int? = null,
        similarityRankMap: Map<String, Int> = emptyMap()
    ): List<MovieInfo> {
        val normalizedGenres = preferredGenres.map { it.trim().lowercase() }.toSet()
        return movies.sortedByDescending { movie ->
            computeScore(
                movie = movie,
                preferredGenres = normalizedGenres,
                preferredLanguage = preferredLanguage?.lowercase(),
                maxRuntimeMinutes = maxRuntimeMinutes,
                similarityRank = similarityRankMap[movie.id]
            )
        }
    }

    fun computeScore(
        movie: MovieInfo,
        preferredGenres: Set<String>,
        preferredLanguage: String?,
        maxRuntimeMinutes: Int?,
        similarityRank: Int?
    ): Double {
        var score = 0.0

        // Rating contribution (0..40 pts)
        val rating = movie.rating ?: 0.0
        score += (rating / 10.0) * 40.0

        // Genre relevance contribution (0..30 pts)
        if (preferredGenres.isNotEmpty() && movie.genres.isNotEmpty()) {
            val movieGenres = movie.genres.map { it.lowercase() }.toSet()
            val overlap = movieGenres.count { mg ->
                preferredGenres.any { pg -> mg.contains(pg) || pg.contains(mg) }
            }
            val ratio = overlap.toDouble() / preferredGenres.size.toDouble()
            score += ratio.coerceAtMost(1.0) * 30.0
        }

        // Similarity rank bonus if retrieved from get_similar_movies (0..20 pts)
        if (similarityRank != null) {
            score += (20.0 - similarityRank * 1.2).coerceAtLeast(0.0)
        }

        // Popularity log bonus (0..7 pts)
        val pop = movie.popularity ?: 0.0
        if (pop > 0.0) {
            score += (ln(pop + 1.0) * 1.5).coerceAtMost(7.0)
        }

        // Language preference bonus (0..3 pts)
        if (preferredLanguage != null && movie.originalLanguage?.equals(preferredLanguage, ignoreCase = true) == true) {
            score += 3.0
        }

        // Slight bonus for concise runtime within budget
        if (maxRuntimeMinutes != null && movie.runtimeMinutes != null && movie.runtimeMinutes < maxRuntimeMinutes) {
            score += 2.0
        }

        return score
    }

    private fun isExcludedId(movie: MovieInfo, excluded: Set<String>): Boolean {
        if (excluded.isEmpty()) return false
        return movie.id in excluded ||
            (movie.imdbId != null && movie.imdbId in excluded) ||
            (movie.tmdbId != null && "tmdb:${movie.tmdbId}" in excluded)
    }
}
