package com.example.watchme.data

import android.util.Log
import com.example.watchme.data.local.dao.WatchlistDao
import com.example.watchme.data.local.entity.WatchlistEntity
import com.example.watchme.model.MovieInfo
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

sealed interface AddWatchlistResult {
    data class Added(val movie: MovieInfo) : AddWatchlistResult
    data class AlreadyExists(val movie: MovieInfo) : AddWatchlistResult
    data class Error(val message: String) : AddWatchlistResult
}

/**
 * Manages the user's watchlist using Room as local source of truth and
 * Cloud Firestore (`users/{uid}/watchlist`) when authenticated.
 */
class WatchlistRepository(
    private val watchlistDao: WatchlistDao,
    private val auth: FirebaseAuth? = runCatching { FirebaseAuth.getInstance() }.getOrNull(),
    private val firestore: FirebaseFirestore? = runCatching { FirebaseFirestore.getInstance() }.getOrNull()
) {
    private fun watchlistCollection(): CollectionReference? {
        val uid = auth?.currentUser?.uid ?: return null
        return firestore?.collection("users")?.document(uid)?.collection("watchlist")
    }

    fun observeWatchlist(): Flow<List<MovieInfo>> =
        watchlistDao.observeAll().map { entities -> entities.map { it.toMovieInfo() } }

    fun observeWatchlistEntries(): Flow<List<WatchlistEntity>> =
        watchlistDao.observeAll()

    suspend fun getWatchlist(): List<MovieInfo> =
        watchlistDao.getAll().map { it.toMovieInfo() }

    suspend fun isInWatchlist(movieId: String, imdbId: String? = null, tmdbId: Int? = null): Boolean {
        val parsedTmdb = tmdbId ?: movieId.removePrefix("tmdb:").toIntOrNull()
        val parsedImdb = imdbId ?: movieId.takeIf { it.startsWith("tt", ignoreCase = true) }
        return watchlistDao.findMatching(movieId, parsedImdb, parsedTmdb) != null
    }

    suspend fun addToWatchlist(movie: MovieInfo): AddWatchlistResult {
        if (movie.id.isBlank() || movie.title.isBlank()) {
            return AddWatchlistResult.Error("Cannot save movie without a valid ID and title")
        }

        val existing = watchlistDao.findMatching(movie.id, movie.imdbId, movie.tmdbId)
        if (existing != null) {
            return AddWatchlistResult.AlreadyExists(existing.toMovieInfo())
        }

        val entity = WatchlistEntity.fromMovieInfo(movie)
        watchlistDao.upsert(entity)
        syncToFirestore(entity)
        return AddWatchlistResult.Added(entity.toMovieInfo())
    }

    suspend fun removeFromWatchlist(movieId: String): Boolean {
        val existing = watchlistDao.findMatching(
            movieId,
            movieId.takeIf { it.startsWith("tt", ignoreCase = true) },
            movieId.removePrefix("tmdb:").toIntOrNull()
        )
        val targetId = existing?.movieId ?: movieId
        val deleted = watchlistDao.deleteById(targetId) > 0
        if (deleted) {
            runCatching {
                watchlistCollection()?.document(sanitizeDocId(targetId))?.delete()?.await()
            }.onFailure {
                Log.w(TAG, "Firestore watchlist delete failed (kept local delete)", it)
            }
        }
        return deleted
    }

    suspend fun toggleWatched(movieId: String, watched: Boolean) {
        val watchedAt = if (watched) System.currentTimeMillis() else null
        watchlistDao.updateWatched(movieId, watched, watchedAt)
        watchlistDao.findMatching(movieId, null, null)?.let { syncToFirestore(it) }
    }

    suspend fun updateUserRatingAndNotes(movieId: String, rating: Float?, notes: String?) {
        val cleanedNotes = notes?.trim()?.takeIf { it.isNotEmpty() }
        watchlistDao.updateRatingAndNotes(movieId, rating, cleanedNotes)
        watchlistDao.findMatching(movieId, null, null)?.let { syncToFirestore(it) }
    }

    suspend fun updateCollection(movieId: String, collectionName: String) {
        val cleaned = collectionName.trim().ifEmpty { "Watchlist" }
        watchlistDao.updateCollection(movieId, cleaned)
        watchlistDao.findMatching(movieId, null, null)?.let { syncToFirestore(it) }
    }

    suspend fun syncFromCloudIfAuthenticated() {
        val collection = watchlistCollection() ?: return
        runCatching {
            val snapshot = collection.get().await()
            for (doc in snapshot.documents) {
                val movieId = doc.getString("movieId") ?: continue
                val title = doc.getString("title") ?: continue
                val entity = WatchlistEntity(
                    movieId = movieId,
                    imdbId = doc.getString("imdbId"),
                    tmdbId = doc.getLong("tmdbId")?.toInt(),
                    title = title,
                    overview = doc.getString("overview"),
                    posterUrl = doc.getString("posterUrl"),
                    rating = doc.getDouble("rating"),
                    runtimeMinutes = doc.getLong("runtimeMinutes")?.toInt(),
                    releaseDate = doc.getString("releaseDate"),
                    releaseYear = doc.getLong("releaseYear")?.toInt(),
                    genres = doc.getString("genres"),
                    originalLanguage = doc.getString("originalLanguage"),
                    addedAt = doc.getLong("addedAt") ?: System.currentTimeMillis(),
                    isWatched = doc.getBoolean("isWatched") ?: false,
                    watchedAt = doc.getLong("watchedAt"),
                    userRating = doc.getDouble("userRating")?.toFloat(),
                    userNotes = doc.getString("userNotes"),
                    collectionName = doc.getString("collectionName") ?: "Watchlist"
                )
                watchlistDao.upsert(entity)
            }
        }.onFailure {
            Log.w(TAG, "Could not sync watchlist from Firestore", it)
        }
    }

    private suspend fun syncToFirestore(entity: WatchlistEntity) {
        val collection = watchlistCollection() ?: return
        runCatching {
            val payload = hashMapOf(
                "movieId" to entity.movieId,
                "imdbId" to entity.imdbId,
                "tmdbId" to entity.tmdbId,
                "title" to entity.title,
                "overview" to entity.overview,
                "posterUrl" to entity.posterUrl,
                "rating" to entity.rating,
                "runtimeMinutes" to entity.runtimeMinutes,
                "releaseDate" to entity.releaseDate,
                "releaseYear" to entity.releaseYear,
                "genres" to entity.genres,
                "originalLanguage" to entity.originalLanguage,
                "addedAt" to entity.addedAt,
                "isWatched" to entity.isWatched,
                "watchedAt" to entity.watchedAt,
                "userRating" to entity.userRating,
                "userNotes" to entity.userNotes,
                "collectionName" to entity.collectionName
            )
            collection.document(sanitizeDocId(entity.movieId)).set(payload).await()
        }.onFailure {
            Log.w(TAG, "Firestore watchlist write failed (kept local Room copy)", it)
        }
    }

    private fun sanitizeDocId(movieId: String): String = movieId.replace("/", "_")

    private companion object {
        const val TAG = "WatchlistRepository"
    }
}
