package com.example.watchme.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.watchme.data.local.dao.MovieHistoryDao
import com.example.watchme.data.local.dao.WatchlistDao
import com.example.watchme.data.local.entity.MovieHistoryEntity
import com.example.watchme.data.local.entity.WatchlistEntity

@Database(
    entities = [MovieHistoryEntity::class, WatchlistEntity::class],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun movieHistoryDao(): MovieHistoryDao
    abstract fun watchlistDao(): WatchlistDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `watchlist` (
                        `movieId` TEXT NOT NULL,
                        `imdbId` TEXT,
                        `tmdbId` INTEGER,
                        `title` TEXT NOT NULL,
                        `overview` TEXT,
                        `posterUrl` TEXT,
                        `rating` REAL,
                        `runtimeMinutes` INTEGER,
                        `releaseDate` TEXT,
                        `releaseYear` INTEGER,
                        `genres` TEXT,
                        `originalLanguage` TEXT,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`movieId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_watchlist_title` ON `watchlist` (`title`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_watchlist_imdbId` ON `watchlist` (`imdbId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_watchlist_tmdbId` ON `watchlist` (`tmdbId`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `watchlist` ADD COLUMN `isWatched` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `watchlist` ADD COLUMN `watchedAt` INTEGER")
                db.execSQL("ALTER TABLE `watchlist` ADD COLUMN `userRating` REAL")
                db.execSQL("ALTER TABLE `watchlist` ADD COLUMN `userNotes` TEXT")
                db.execSQL("ALTER TABLE `watchlist` ADD COLUMN `collectionName` TEXT NOT NULL DEFAULT 'Watchlist'")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "watch_me_database"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
