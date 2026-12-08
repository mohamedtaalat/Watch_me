package com.example.watchme.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.watchme.model.MovieInfo

@Entity(
    tableName = "watchlist",
    indices = [
        Index(value = ["title"]),
        Index(value = ["imdbId"]),
        Index(value = ["tmdbId"])
    ]
)
data class WatchlistEntity(
    @PrimaryKey
    val movieId: String,
    val imdbId: String? = null,
    val tmdbId: Int? = null,
    val title: String,
    val overview: String? = null,
    val posterUrl: String? = null,
    val rating: Double? = null,
    val runtimeMinutes: Int? = null,
    val releaseDate: String? = null,
    val releaseYear: Int? = null,
    val genres: String? = null,
    val originalLanguage: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val isWatched: Boolean = false,
    val watchedAt: Long? = null,
    val userRating: Float? = null,
    val userNotes: String? = null,
    val collectionName: String = "Watchlist"
) {
    fun toMovieInfo(): MovieInfo = MovieInfo(
        id = movieId,
        tmdbId = tmdbId,
        imdbId = imdbId,
        title = title,
        overview = overview,
        rating = rating,
        runtimeMinutes = runtimeMinutes,
        releaseDate = releaseDate,
        releaseYear = releaseYear,
        genres = genres?.split(",")?.mapNotNull { it.trim().takeIf(String::isNotEmpty) }.orEmpty(),
        posterUrl = posterUrl,
        originalLanguage = originalLanguage
    )

    companion object {
        fun fromMovieInfo(movie: MovieInfo, addedAt: Long = System.currentTimeMillis()): WatchlistEntity {
            return WatchlistEntity(
                movieId = movie.id,
                imdbId = movie.imdbId,
                tmdbId = movie.tmdbId,
                title = movie.title,
                overview = movie.overview,
                posterUrl = movie.posterUrl,
                rating = movie.rating,
                runtimeMinutes = movie.runtimeMinutes,
                releaseDate = movie.releaseDate,
                releaseYear = movie.releaseYear,
                genres = movie.genres.joinToString(", ").takeIf { it.isNotEmpty() },
                originalLanguage = movie.originalLanguage,
                addedAt = addedAt
            )
        }
    }
}
