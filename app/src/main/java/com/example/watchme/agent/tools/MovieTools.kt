package com.example.watchme.agent.tools

import com.example.watchme.agent.ranking.MovieFilterAndRanker
import com.example.watchme.agent.ranking.MovieFilterCriteria
import com.example.watchme.data.AddWatchlistResult
import com.example.watchme.data.CatalogResult
import com.example.watchme.data.MovieCatalogRepository
import com.example.watchme.data.UserPreferencesSource
import com.example.watchme.data.WatchlistRepository
import com.example.watchme.model.MovieDiscoverFilters
import com.example.watchme.model.MovieInfo
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * Factory creating all 8 real agentic tools backed by OMDb/TMDB, Room/Firestore Watchlist,
 * and User Preferences.
 */
object MovieToolsFactory {

    private val gson = Gson()

    fun createAll(
        catalogRepository: MovieCatalogRepository,
        watchlistRepository: WatchlistRepository,
        preferencesRepository: UserPreferencesSource
    ): List<AgentTool> = listOf(
        SearchMoviesTool(catalogRepository),
        GetMovieDetailsTool(catalogRepository),
        GetSimilarMoviesTool(catalogRepository),
        DiscoverMoviesTool(catalogRepository),
        GetWatchlistTool(watchlistRepository),
        AddToWatchlistTool(catalogRepository, watchlistRepository),
        GetUserPreferencesTool(preferencesRepository),
        GetWatchProvidersTool(catalogRepository, preferencesRepository)
    )

    private class SearchMoviesTool(
        private val catalog: MovieCatalogRepository
    ) : AgentTool {
        override val declaration = ToolDeclaration(
            name = "search_movies",
            description = "Search for movies by title or keyword. Returns matching movies with movie_id, title, release_year, rating, genres, and poster_url.",
            properties = mapOf(
                "query" to ToolPropertySpec(
                    type = "string",
                    description = "Movie title or search keyword, e.g. 'Interstellar' or 'Inception'."
                )
            ),
            required = listOf("query")
        )

        override fun progressLabel(args: JsonObject): String {
            val q = args.optString("query")
            return if (q.isNullOrBlank()) "Searching for movies..." else "Searching for \"$q\"..."
        }

        override suspend fun execute(args: JsonObject): ToolExecutionResult {
            val query = args.optString("query")?.trim().orEmpty()
            if (query.isBlank()) {
                return fail("INVALID_INPUT", "query must not be empty", progressLabel(args))
            }

            return when (val result = catalog.searchMovies(query)) {
                is CatalogResult.Success -> {
                    val movies = result.data
                    val payload = mapOf(
                        "query" to query,
                        "count" to movies.size,
                        "note" to result.note,
                        "results" to movies.map { it.toToolJsonMap() }
                    )
                    ToolExecutionResult(
                        success = true,
                        payloadJson = gson.toJson(payload),
                        progressLabel = progressLabel(args),
                        summary = "Found ${movies.size} result(s) for \"$query\"",
                        discoveredMovies = movies
                    )
                }
                is CatalogResult.Error -> fail(result.code, result.message, progressLabel(args))
            }
        }
    }

    private class GetMovieDetailsTool(
        private val catalog: MovieCatalogRepository
    ) : AgentTool {
        override val declaration = ToolDeclaration(
            name = "get_movie_details",
            description = "Retrieve full movie details including title, overview, rating, runtime_minutes, release_date, genres, poster_url, and original_language.",
            properties = mapOf(
                "movie_id" to ToolPropertySpec(
                    type = "string",
                    description = "Canonical movie identifier (e.g. 'tt0816692' or 'tmdb:157336' or numeric TMDB ID)."
                )
            ),
            required = listOf("movie_id")
        )

        override fun progressLabel(args: JsonObject): String = "Checking movie ratings and runtimes..."

        override suspend fun execute(args: JsonObject): ToolExecutionResult {
            val movieId = args.optString("movie_id")?.trim().orEmpty()
            if (movieId.isBlank()) {
                return fail("INVALID_INPUT", "movie_id must not be empty", progressLabel(args))
            }

            return when (val result = catalog.getMovieDetails(movieId)) {
                is CatalogResult.Success -> {
                    val movie = result.data
                    ToolExecutionResult(
                        success = true,
                        payloadJson = gson.toJson(mapOf("movie" to movie.toToolJsonMap())),
                        progressLabel = progressLabel(args),
                        summary = "Loaded details for ${movie.title}",
                        discoveredMovies = listOf(movie)
                    )
                }
                is CatalogResult.Error -> fail(result.code, result.message, progressLabel(args))
            }
        }
    }

    private class GetSimilarMoviesTool(
        private val catalog: MovieCatalogRepository
    ) : AgentTool {
        override val declaration = ToolDeclaration(
            name = "get_similar_movies",
            description = "Retrieve movies similar to a reference movie, enriched with rating, runtime_minutes, genres, release_date, and overview.",
            properties = mapOf(
                "movie_id" to ToolPropertySpec(
                    type = "string",
                    description = "Movie ID of the reference movie (e.g. 'tt0816692' or 'tmdb:157336')."
                )
            ),
            required = listOf("movie_id")
        )

        override fun progressLabel(args: JsonObject): String = "Finding similar movies..."

        override suspend fun execute(args: JsonObject): ToolExecutionResult {
            val movieId = args.optString("movie_id")?.trim().orEmpty()
            if (movieId.isBlank()) {
                return fail("INVALID_INPUT", "movie_id must not be empty", progressLabel(args))
            }

            return when (val result = catalog.getSimilarMovies(movieId)) {
                is CatalogResult.Success -> {
                    val movies = result.data
                    val payload = mapOf(
                        "reference_movie_id" to movieId,
                        "count" to movies.size,
                        "note" to result.note,
                        "movies" to movies.map { it.toToolJsonMap() }
                    )
                    ToolExecutionResult(
                        success = true,
                        payloadJson = gson.toJson(payload),
                        progressLabel = progressLabel(args),
                        summary = "Retrieved ${movies.size} similar movie(s)",
                        discoveredMovies = movies
                    )
                }
                is CatalogResult.Error -> fail(result.code, result.message, progressLabel(args))
            }
        }
    }

    private class DiscoverMoviesTool(
        private val catalog: MovieCatalogRepository
    ) : AgentTool {
        override val declaration = ToolDeclaration(
            name = "discover_movies",
            description = "Search and filter movies by genres, minimum rating, maximum runtime (minutes), release year, popularity/sort order, and language.",
            properties = mapOf(
                "genres" to ToolPropertySpec(
                    type = "array",
                    itemType = "string",
                    description = "Genre names such as 'Action', 'Science Fiction', 'Mystery', 'Drama', 'Thriller', 'Comedy'."
                ),
                "min_rating" to ToolPropertySpec(
                    type = "number",
                    description = "Minimum average rating from 0.0 to 10.0 (e.g. 7.5)."
                ),
                "max_runtime" to ToolPropertySpec(
                    type = "integer",
                    description = "Maximum runtime in minutes (e.g. 120)."
                ),
                "release_year" to ToolPropertySpec(
                    type = "integer",
                    description = "Exact 4-digit release year filter (optional)."
                ),
                "sort_by" to ToolPropertySpec(
                    type = "string",
                    description = "Sort order for candidates.",
                    enumValues = listOf("popularity", "rating", "release_date")
                ),
                "language" to ToolPropertySpec(
                    type = "string",
                    description = "ISO 639-1 original language code (e.g. 'en', 'ko', 'ja', 'fr')."
                ),
                "limit" to ToolPropertySpec(
                    type = "integer",
                    description = "Maximum number of candidates to return (1-15, default 10)."
                )
            ),
            required = emptyList()
        )

        override fun progressLabel(args: JsonObject): String = "Discovering matching movies..."

        override suspend fun execute(args: JsonObject): ToolExecutionResult {
            // Support both flat args and nested "filters" object
            val effectiveArgs = if (args.has("filters") && args.get("filters").isJsonObject) {
                args.getAsJsonObject("filters")
            } else {
                args
            }

            val genres = effectiveArgs.optStringList("genres")
            val minRating = effectiveArgs.optDouble("min_rating")?.coerceIn(0.0, 10.0)
            val maxRuntime = effectiveArgs.optInt("max_runtime")?.takeIf { it > 0 }
            val releaseYear = effectiveArgs.optInt("release_year")?.takeIf { it in 1900..2100 }
            val sortBy = effectiveArgs.optString("sort_by")?.takeIf { it.isNotBlank() } ?: "popularity"
            val language = effectiveArgs.optString("language")?.takeIf { it.isNotBlank() }
            val limit = (effectiveArgs.optInt("limit") ?: 10).coerceIn(1, 15)

            val filters = MovieDiscoverFilters(
                genres = genres,
                minRating = minRating,
                maxRuntimeMinutes = maxRuntime,
                releaseYear = releaseYear,
                sortBy = sortBy,
                language = language,
                limit = limit
            )

            return when (val result = catalog.discoverMovies(filters)) {
                is CatalogResult.Success -> {
                    val filterSummary = MovieFilterAndRanker.filterMovies(
                        movies = result.data,
                        criteria = MovieFilterCriteria(
                            minRating = minRating,
                            maxRuntimeMinutes = maxRuntime,
                            maxRuntimeExclusive = false,
                            preferredGenres = genres,
                            requiredLanguage = language
                        )
                    )
                    val ranked = MovieFilterAndRanker.rankMovies(
                        movies = filterSummary.passed,
                        preferredGenres = genres,
                        preferredLanguage = language,
                        maxRuntimeMinutes = maxRuntime
                    )
                    val payload = mapOf(
                        "filters_applied" to mapOf(
                            "genres" to genres,
                            "min_rating" to minRating,
                            "max_runtime" to maxRuntime,
                            "release_year" to releaseYear,
                            "sort_by" to sortBy,
                            "language" to language
                        ),
                        "count" to ranked.size,
                        "excluded_counts" to mapOf(
                            "runtime" to filterSummary.excludedByRuntime,
                            "rating" to filterSummary.excludedByRating,
                            "missing_metadata" to filterSummary.excludedMissingMetadata
                        ),
                        "note" to result.note,
                        "movies" to ranked.map { it.toToolJsonMap() }
                    )
                    ToolExecutionResult(
                        success = true,
                        payloadJson = gson.toJson(payload),
                        progressLabel = progressLabel(args),
                        summary = "Discovered ${ranked.size} matching movie(s)",
                        discoveredMovies = ranked
                    )
                }
                is CatalogResult.Error -> fail(result.code, result.message, progressLabel(args))
            }
        }
    }

    private class GetWatchlistTool(
        private val watchlistRepository: WatchlistRepository
    ) : AgentTool {
        override val declaration = ToolDeclaration(
            name = "get_watchlist",
            description = "Retrieve all movies currently saved in the user's watchlist, including rating, runtime_minutes, genres, and release_date.",
            properties = emptyMap(),
            required = emptyList()
        )

        override fun progressLabel(args: JsonObject): String = "Checking your watchlist..."

        override suspend fun execute(args: JsonObject): ToolExecutionResult {
            val items = watchlistRepository.getWatchlist()
            val payload = mapOf(
                "count" to items.size,
                "watchlist" to items.map { it.toToolJsonMap() }
            )
            return ToolExecutionResult(
                success = true,
                payloadJson = gson.toJson(payload),
                progressLabel = progressLabel(args),
                summary = "Loaded ${items.size} movie(s) from watchlist",
                discoveredMovies = items
            )
        }
    }

    private class AddToWatchlistTool(
        private val catalog: MovieCatalogRepository,
        private val watchlistRepository: WatchlistRepository
    ) : AgentTool {
        override val declaration = ToolDeclaration(
            name = "add_to_watchlist",
            description = "Save a selected movie to the user's watchlist using its movie_id. Prevents duplicates automatically.",
            properties = mapOf(
                "movie_id" to ToolPropertySpec(
                    type = "string",
                    description = "Movie ID from previous search, details, discover, or similar results."
                )
            ),
            required = listOf("movie_id")
        )

        override fun progressLabel(args: JsonObject): String = "Saving movie to your watchlist..."

        override suspend fun execute(args: JsonObject): ToolExecutionResult {
            val movieId = args.optString("movie_id")?.trim().orEmpty()
            if (movieId.isBlank()) {
                return fail("INVALID_INPUT", "movie_id must not be empty", progressLabel(args))
            }

            // Use cached details if complete, otherwise fetch full movie details so Watchlist has full metadata
            val cached = catalog.getCachedMovie(movieId)
            val movie = if (cached != null && cached.runtimeMinutes != null && !cached.overview.isNullOrBlank()) {
                cached
            } else {
                when (val detailResult = catalog.getMovieDetails(movieId)) {
                    is CatalogResult.Success -> detailResult.data
                    is CatalogResult.Error -> cached
                        ?: return fail(detailResult.code, detailResult.message, progressLabel(args))
                }
            }

            return when (val addResult = watchlistRepository.addToWatchlist(movie)) {
                is AddWatchlistResult.Added -> {
                    val payload = mapOf(
                        "status" to "added",
                        "message" to "${addResult.movie.title} was added to your watchlist.",
                        "movie" to addResult.movie.toToolJsonMap()
                    )
                    ToolExecutionResult(
                        success = true,
                        payloadJson = gson.toJson(payload),
                        progressLabel = progressLabel(args),
                        summary = "Added \"${addResult.movie.title}\" to watchlist",
                        discoveredMovies = listOf(addResult.movie)
                    )
                }
                is AddWatchlistResult.AlreadyExists -> {
                    val payload = mapOf(
                        "status" to "already_exists",
                        "message" to "${addResult.movie.title} is already in your watchlist.",
                        "movie" to addResult.movie.toToolJsonMap()
                    )
                    ToolExecutionResult(
                        success = true,
                        payloadJson = gson.toJson(payload),
                        progressLabel = progressLabel(args),
                        summary = "\"${addResult.movie.title}\" is already in watchlist",
                        discoveredMovies = listOf(addResult.movie)
                    )
                }
                is AddWatchlistResult.Error -> fail("WATCHLIST_ERROR", addResult.message, progressLabel(args))
            }
        }
    }

    private class GetUserPreferencesTool(
        private val preferencesRepository: UserPreferencesSource
    ) : AgentTool {
        override val declaration = ToolDeclaration(
            name = "get_user_preferences",
            description = "Retrieve saved user movie preferences including preferred_genres, min_high_rating_threshold, max_runtime_minutes, preferred_language, region, and default_recommendation_count.",
            properties = emptyMap(),
            required = emptyList()
        )

        override fun progressLabel(args: JsonObject): String = "Loading your preferences..."

        override suspend fun execute(args: JsonObject): ToolExecutionResult {
            val prefs = preferencesRepository.getPreferences()
            val payload = mapOf(
                "preferred_genres" to prefs.preferredGenres,
                "min_high_rating_threshold" to prefs.minHighRatingThreshold,
                "max_runtime_minutes" to prefs.maxRuntimeMinutes,
                "preferred_language" to prefs.preferredLanguage,
                "region" to prefs.region,
                "default_recommendation_count" to prefs.defaultRecommendationCount
            )
            return ToolExecutionResult(
                success = true,
                payloadJson = gson.toJson(payload),
                progressLabel = progressLabel(args),
                summary = "Loaded user preferences (region: ${prefs.region}, high-rating >= ${prefs.minHighRatingThreshold})"
            )
        }
    }

    private class GetWatchProvidersTool(
        private val catalog: MovieCatalogRepository,
        private val preferencesRepository: UserPreferencesSource
    ) : AgentTool {
        override val declaration = ToolDeclaration(
            name = "get_watch_providers",
            description = "Retrieve available streaming, rent, and buy providers for a movie based on the configured region.",
            properties = mapOf(
                "movie_id" to ToolPropertySpec(
                    type = "string",
                    description = "Movie ID (e.g. 'tt0816692' or 'tmdb:157336')."
                ),
                "region" to ToolPropertySpec(
                    type = "string",
                    description = "Optional ISO 3166-1 alpha-2 country code (e.g. 'US', 'GB'). Defaults to user preferences region."
                )
            ),
            required = listOf("movie_id")
        )

        override fun progressLabel(args: JsonObject): String = "Checking streaming availability..."

        override suspend fun execute(args: JsonObject): ToolExecutionResult {
            val movieId = args.optString("movie_id")?.trim().orEmpty()
            if (movieId.isBlank()) {
                return fail("INVALID_INPUT", "movie_id must not be empty", progressLabel(args))
            }
            val region = args.optString("region")?.trim()?.takeIf { it.isNotEmpty() }
                ?: preferencesRepository.getPreferences().region

            return when (val result = catalog.getWatchProviders(movieId, region)) {
                is CatalogResult.Success -> {
                    val info = result.data
                    val payload = mapOf(
                        "movie_id" to info.movieId,
                        "movie_title" to info.movieTitle,
                        "region" to info.region,
                        "available" to info.available,
                        "justwatch_link" to info.justWatchLink,
                        "providers" to info.providers.map {
                            mapOf("name" to it.name, "type" to it.type, "logo_url" to it.logoUrl)
                        },
                        "message" to info.message
                    )
                    ToolExecutionResult(
                        success = true,
                        payloadJson = gson.toJson(payload),
                        progressLabel = progressLabel(args),
                        summary = if (info.available) {
                            "Found ${info.providers.size} provider listing(s) in ${info.region}"
                        } else {
                            "No providers available in ${info.region}"
                        },
                        discoveredProviders = info
                    )
                }
                is CatalogResult.Error -> fail(result.code, result.message, progressLabel(args))
            }
        }
    }

    private fun MovieInfo.toToolJsonMap(): Map<String, Any?> = mapOf(
        "movie_id" to id,
        "imdb_id" to imdbId,
        "tmdb_id" to tmdbId,
        "title" to title,
        "overview" to overview,
        "rating" to rating,
        "rating_source" to ratingSource,
        "vote_count" to voteCount,
        "runtime_minutes" to runtimeMinutes,
        "release_date" to releaseDate,
        "release_year" to releaseYear,
        "genres" to genres,
        "poster_url" to posterUrl,
        "original_language" to originalLanguage,
        "popularity" to popularity
    )

    private fun fail(code: String, message: String, progressLabel: String): ToolExecutionResult =
        ToolExecutionResult(
            success = false,
            payloadJson = gson.toJson(mapOf("error" to mapOf("code" to code, "message" to message))),
            progressLabel = progressLabel,
            summary = message
        )

    private fun JsonObject.optString(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return el.asString
    }

    private fun JsonObject.optInt(key: String): Int? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asDouble.toInt() }.getOrNull()
    }

    private fun JsonObject.optDouble(key: String): Double? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asDouble }.getOrNull()
    }

    private fun JsonObject.optStringList(key: String): List<String> {
        val el: JsonElement = get(key) ?: return emptyList()
        if (el.isJsonNull) return emptyList()
        if (el.isJsonArray) {
            return el.asJsonArray.mapNotNull { item ->
                item.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf(String::isNotEmpty)
            }
        }
        if (el.isJsonPrimitive && el.asJsonPrimitive.isString) {
            return el.asString.split(",").mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        }
        return emptyList()
    }
}
