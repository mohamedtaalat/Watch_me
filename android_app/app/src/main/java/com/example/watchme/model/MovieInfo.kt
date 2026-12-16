package com.example.watchme.model

import com.example.watchme.data.local.entity.MovieHistoryEntity
import java.util.Locale

/**
 * Normalized movie representation shared across OMDb, TMDB, Watchlist, and the AI Agent.
 */
data class MovieInfo(
    val id: String,
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val title: String,
    val overview: String? = null,
    val rating: Double? = null,
    val ratingSource: String? = null,
    val voteCount: Int? = null,
    val runtimeMinutes: Int? = null,
    val releaseDate: String? = null,
    val releaseYear: Int? = null,
    val genres: List<String> = emptyList(),
    val posterUrl: String? = null,
    val originalLanguage: String? = null,
    val popularity: Double? = null
) {
    val formattedRuntime: String
        get() = runtimeMinutes?.let { "${it} min" } ?: "Runtime N/A"

    val formattedRating: String
        get() = rating?.let { String.format(Locale.US, "%.1f", it) } ?: "N/A"
}

data class StreamingProvider(
    val name: String,
    val type: String, // "stream", "rent", "buy", "free"
    val logoUrl: String? = null
)

data class WatchProvidersInfo(
    val movieId: String,
    val movieTitle: String?,
    val region: String,
    val available: Boolean,
    val justWatchLink: String? = null,
    val providers: List<StreamingProvider> = emptyList(),
    val message: String? = null
)

data class MovieDiscoverFilters(
    val genres: List<String> = emptyList(),
    val minRating: Double? = null,
    val maxRuntimeMinutes: Int? = null,
    val minRuntimeMinutes: Int? = null,
    val releaseYear: Int? = null,
    val releaseYearFrom: Int? = null,
    val releaseYearTo: Int? = null,
    val sortBy: String = "popularity.desc",
    val language: String? = null,
    val limit: Int = 10
)

object MovieMappers {

    private const val TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500"
    private const val TMDB_LOGO_BASE = "https://image.tmdb.org/t/p/w154"

    fun tmdbPosterUrl(posterPath: String?): String? {
        val clean = posterPath?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            ?: return null
        return if (clean.startsWith("http")) clean else "$TMDB_IMAGE_BASE$clean"
    }

    fun tmdbLogoUrl(logoPath: String?): String? {
        val clean = logoPath?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            ?: return null
        return if (clean.startsWith("http")) clean else "$TMDB_LOGO_BASE$clean"
    }

    fun parseRuntimeMinutes(rawRuntime: String?): Int? {
        val clean = rawRuntime?.cleanField() ?: return null
        val match = Regex("(\\d+)").find(clean) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
    }

    fun parseYear(rawYearOrDate: String?): Int? {
        val clean = rawYearOrDate?.cleanField() ?: return null
        val match = Regex("(19\\d{2}|20\\d{2})").find(clean) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    fun parseRating(rawRating: String?): Double? {
        val clean = rawRating?.cleanField() ?: return null
        return clean.toDoubleOrNull()?.takeIf { it in 0.0..10.0 }
    }

    fun parseGenres(rawGenre: String?): List<String> {
        val clean = rawGenre?.cleanField() ?: return emptyList()
        return clean.split(",").mapNotNull { it.trim().takeIf(String::isNotEmpty) }
    }

    fun String?.cleanField(): String? =
        this?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", ignoreCase = true) }

    fun fromOmdbDetail(omdb: OmdbMovieResponse): MovieInfo {
        val poster = omdb.Poster.cleanField()
        val rating = parseRating(omdb.imdbRating)
        return MovieInfo(
            id = omdb.imdbID,
            imdbId = omdb.imdbID,
            title = omdb.Title.cleanField() ?: "Unknown Title",
            overview = omdb.Plot.cleanField(),
            rating = rating,
            ratingSource = if (rating != null) "IMDb" else null,
            voteCount = omdb.imdbVotes.cleanField()?.replace(",", "")?.toIntOrNull(),
            runtimeMinutes = parseRuntimeMinutes(omdb.Runtime),
            releaseDate = omdb.Released.cleanField() ?: omdb.Year.cleanField(),
            releaseYear = parseYear(omdb.Year) ?: parseYear(omdb.Released),
            genres = parseGenres(omdb.Genre),
            posterUrl = poster,
            originalLanguage = omdb.Language.cleanField()
        )
    }

    fun fromOmdbSearchItem(item: OmdbSearchItem): MovieInfo = MovieInfo(
        id = item.imdbID,
        imdbId = item.imdbID,
        title = item.Title.cleanField() ?: "Unknown Title",
        releaseDate = item.Year.cleanField(),
        releaseYear = parseYear(item.Year),
        posterUrl = item.Poster.cleanField()
    )

    fun fromTmdbSummary(item: TmdbMovieSummary, genreMap: Map<Int, String> = emptyMap()): MovieInfo {
        val genres = item.genreIds.mapNotNull { genreMap[it] }
        return MovieInfo(
            id = "tmdb:${item.id}",
            tmdbId = item.id,
            title = item.title.cleanField() ?: item.originalTitle.cleanField() ?: "Unknown Title",
            overview = item.overview.cleanField(),
            rating = item.voteAverage?.takeIf { (item.voteCount ?: 0) > 0 || it > 0.0 },
            ratingSource = if ((item.voteAverage ?: 0.0) > 0.0) "TMDB" else null,
            voteCount = item.voteCount,
            runtimeMinutes = null,
            releaseDate = item.releaseDate.cleanField(),
            releaseYear = parseYear(item.releaseDate),
            genres = genres,
            posterUrl = tmdbPosterUrl(item.posterPath),
            originalLanguage = item.originalLanguage.cleanField(),
            popularity = item.popularity
        )
    }

    fun fromTmdbDetail(detail: TmdbMovieDetailResponse): MovieInfo {
        val resolvedImdb = detail.imdbId.cleanField() ?: detail.externalIds?.imdbId.cleanField()
        val canonicalId = resolvedImdb ?: "tmdb:${detail.id}"
        return MovieInfo(
            id = canonicalId,
            tmdbId = detail.id,
            imdbId = resolvedImdb,
            title = detail.title.cleanField() ?: "Unknown Title",
            overview = detail.overview.cleanField(),
            rating = detail.voteAverage?.takeIf { (detail.voteCount ?: 0) > 0 || it > 0.0 },
            ratingSource = if ((detail.voteAverage ?: 0.0) > 0.0) "TMDB" else null,
            voteCount = detail.voteCount,
            runtimeMinutes = detail.runtime?.takeIf { it > 0 },
            releaseDate = detail.releaseDate.cleanField(),
            releaseYear = parseYear(detail.releaseDate),
            genres = detail.genres.map { it.name },
            posterUrl = tmdbPosterUrl(detail.posterPath),
            originalLanguage = detail.originalLanguage.cleanField(),
            popularity = detail.popularity
        )
    }

    fun toHistoryEntity(info: MovieInfo): MovieHistoryEntity? {
        val imdb = info.imdbId ?: return null
        return MovieHistoryEntity(
            imdbID = imdb,
            title = info.title,
            year = info.releaseYear?.toString() ?: info.releaseDate.orEmpty(),
            type = "movie",
            genre = info.genres.joinToString(", ").takeIf { it.isNotEmpty() },
            plot = info.overview,
            posterUrl = info.posterUrl,
            imdbRating = info.rating?.let { String.format(Locale.US, "%.1f", it) }
        )
    }
}
