package com.example.watchme.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.watchme.data.local.entity.WatchlistEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchlistDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: WatchlistEntity)

    @Query("SELECT * FROM watchlist ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<WatchlistEntity>>

    @Query("SELECT * FROM watchlist ORDER BY addedAt DESC")
    suspend fun getAll(): List<WatchlistEntity>

    @Query(
        """
        SELECT * FROM watchlist 
        WHERE movieId = :id 
           OR (:imdbId IS NOT NULL AND imdbId = :imdbId)
           OR (:tmdbId IS NOT NULL AND tmdbId = :tmdbId)
        LIMIT 1
        """
    )
    suspend fun findMatching(id: String, imdbId: String?, tmdbId: Int?): WatchlistEntity?

    @Query("DELETE FROM watchlist WHERE movieId = :movieId")
    suspend fun deleteById(movieId: String): Int

    @Query("UPDATE watchlist SET isWatched = :isWatched, watchedAt = :watchedAt WHERE movieId = :movieId")
    suspend fun updateWatched(movieId: String, isWatched: Boolean, watchedAt: Long?)

    @Query("UPDATE watchlist SET userRating = :userRating, userNotes = :userNotes WHERE movieId = :movieId")
    suspend fun updateRatingAndNotes(movieId: String, userRating: Float?, userNotes: String?)

    @Query("UPDATE watchlist SET collectionName = :collectionName WHERE movieId = :movieId")
    suspend fun updateCollection(movieId: String, collectionName: String)

    @Query("DELETE FROM watchlist")
    suspend fun clearAll()
}
