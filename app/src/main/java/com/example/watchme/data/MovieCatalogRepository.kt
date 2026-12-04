package com.example.watchme.data

import com.example.watchme.BuildConfig
import com.example.watchme.api.OmdbApi
import com.example.watchme.api.RetrofitClient
import com.example.watchme.api.TmdbApi
import com.example.watchme.model.MovieDiscoverFilters
import com.example.watchme.model.MovieInfo
import com.example.watchme.model.MovieMappers
import com.example.watchme.model.StreamingProvider
import com.example.watchme.model.TmdbGenreListResponse
import com.example.watchme.model.TmdbMovieDetailResponse
import com.example.watchme.model.TmdbSearchResponse
import com.example.watchme.model.TmdbWatchProvidersResponse
import com.example.watchme.model.WatchProvidersInfo
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

sealed interface CatalogResult<out T> {
    data class Success<T>(val data: T, val note: String? = null) : CatalogResult<T>
    data class Error(val message: String, val code: String = "ERROR") : CatalogResult<Nothing>
}

/**
 * Unified movie data repository reusing existing [OmdbApi] & [MovieHistoryRepository]
 * while integrating [TmdbApi] (direct or via backend proxy) for discovery, similarity, and watch providers.
 */
class MovieCatalogRepository(
    private val omdbApi: OmdbApi = RetrofitClient.omdbApi,
    private val tmdbApi: TmdbApi = RetrofitClient.tmdbApi,
    private val movieHistoryRepository: MovieHistoryRepository? = null,
    private val aiConfigRepository: AiConfigSource? = null,
    private val httpClient: OkHttpClient = RetrofitClient.movieOkHttpClient,
    private val gson: Gson = Gson(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val detailCache = ConcurrentHashMap<String, MovieInfo>()
    private val genreCache = ConcurrentHashMap<String, Int>()
    private val genreIdToName = ConcurrentHashMap<Int, String>()

    private fun omdbKey(): String = BuildConfig.OMDB_API_KEY.ifBlank { "6eadd55f" }

    private fun tmdbKey(): String = aiConfigRepository?.currentConfig()?.tmdbApiKey.orEmpty().trim()

    private fun proxyBaseUrl(): String = aiConfigRepository?.currentConfig()?.proxyBaseUrl.orEmpty().trim().trimEnd('/')

    private fun hasTmdbAccess(): Boolean = tmdbKey().isNotBlank() || proxyBaseUrl().isNotBlank()

    suspend fun searchMovies(query: String): CatalogResult<List<MovieInfo>> = withContext(ioDispatcher) {
        val clean = query.trim()
        if (clean.isBlank()) {
            return@withContext CatalogResult.Error("Search query cannot be empty", "INVALID_INPUT")
        }

        // Prefer TMDB search when configured (richer metadata + TMDB IDs for similar/providers), fallback to OMDb
        if (hasTmdbAccess()) {
            val tmdbResult = runCatching {
                ensureGenresLoaded()
                val response = fetchTmdbSearch(clean)
                response.results.take(10).map { MovieMappers.fromTmdbSummary(it, genreIdToName) }
            }
            tmdbResult.onSuccess { movies ->
                if (movies.isNotEmpty()) {
                    return@withContext CatalogResult.Success(movies)
                }
            }
        }

        // Fallback / primary OMDb search (always available)
        return@withContext try {
            val omdbResponse = omdbApi.searchMovies(clean, omdbKey())
            if (omdbResponse.Response.equals("True", ignoreCase = true)) {
                val items = omdbResponse.Search.orEmpty().map { MovieMappers.fromOmdbSearchItem(it) }
                if (items.isEmpty()) {
                    CatalogResult.Success(emptyList(), "No movies matched \"$clean\"")
                } else {
                    CatalogResult.Success(items)
                }
            } else {
                // OMDb exact-title fallback for single well-known queries
                val exact = omdbApi.getMovieByTitle(clean, omdbKey())
                if (exact.Response.equals("True", ignoreCase = true)) {
                    val info = MovieMappers.fromOmdbDetail(exact)
                    cacheMovie(info)
                    CatalogResult.Success(listOf(info))
                } else {
                    CatalogResult.Success(emptyList(), omdbResponse.Error ?: "No movies found for \"$clean\"")
                }
            }
        } catch (e: IOException) {
            CatalogResult.Error("Network error while searching movies: ${e.message}", "NETWORK_ERROR")
        } catch (e: HttpException) {
            CatalogResult.Error("Movie API returned HTTP ${e.code()}", "HTTP_ERROR")
        } catch (e: Exception) {
            CatalogResult.Error(e.message ?: "Failed to search movies", "SEARCH_ERROR")
        }
    }

    suspend fun getMovieDetails(movieId: String): CatalogResult<MovieInfo> = withContext(ioDispatcher) {
        val cleanId = movieId.trim()
        if (cleanId.isBlank()) {
            return@withContext CatalogResult.Error("movie_id cannot be blank", "INVALID_INPUT")
        }

        detailCache[cleanId]?.let { cached ->
            if (cached.runtimeMinutes != null || cached.overview != null) {
                return@withContext CatalogResult.Success(cached)
            }
        }

        return@withContext try {
            val tmdbNumericId = parseTmdbId(cleanId)
            if (tmdbNumericId != null) {
                if (!hasTmdbAccess()) {
                    return@withContext CatalogResult.Error(
                        "TMDB API key or backend proxy is required to load TMDB movie $cleanId",
                        "TMDB_NOT_CONFIGURED"
                    )
                }
                val detail = fetchTmdbDetail(tmdbNumericId)
                var info = MovieMappers.fromTmdbDetail(detail)
                // If runtime or rating is missing from TMDB and we have an IMDb ID, enrich via OMDb
                if ((info.runtimeMinutes == null || info.rating == null) && !info.imdbId.isNullOrBlank()) {
                    runCatching { omdbApi.getMovieById(info.imdbId!!, omdbKey()) }
                        .getOrNull()
                        ?.takeIf { it.Response.equals("True", ignoreCase = true) }
                        ?.let { omdb ->
                            val omdbInfo = MovieMappers.fromOmdbDetail(omdb)
                            info = info.copy(
                                runtimeMinutes = info.runtimeMinutes ?: omdbInfo.runtimeMinutes,
                                rating = info.rating ?: omdbInfo.rating,
                                overview = info.overview ?: omdbInfo.overview,
                                posterUrl = info.posterUrl ?: omdbInfo.posterUrl
                            )
                        }
                }
                cacheMovie(info)
                CatalogResult.Success(info)
            } else if (cleanId.startsWith("tt", ignoreCase = true)) {
                // IMDb ID: load from OMDb first, and resolve TMDB ID if TMDB is configured
                val omdbResp = omdbApi.getMovieById(cleanId, omdbKey())
                if (omdbResp.Response.equals("True", ignoreCase = true)) {
                    var info = MovieMappers.fromOmdbDetail(omdbResp)
                    if (hasTmdbAccess()) {
                        runCatching { resolveTmdbIdFromImdb(cleanId) }.getOrNull()?.let { resolvedTmdb ->
                            info = info.copy(tmdbId = resolvedTmdb)
                        }
                    }
                    cacheMovie(info)
                    CatalogResult.Success(info)
                } else if (hasTmdbAccess()) {
                    val resolvedTmdb = resolveTmdbIdFromImdb(cleanId)
                    if (resolvedTmdb != null) {
                        val detail = fetchTmdbDetail(resolvedTmdb)
                        val info = MovieMappers.fromTmdbDetail(detail)
                        cacheMovie(info)
                        CatalogResult.Success(info)
                    } else {
                        CatalogResult.Error(omdbResp.Error ?: "Movie not found for ID $cleanId", "NOT_FOUND")
                    }
                } else {
                    CatalogResult.Error(omdbResp.Error ?: "Movie not found for ID $cleanId", "NOT_FOUND")
                }
            } else {
                // Title fallback if LLM passed a movie title instead of ID
                val omdbResp = omdbApi.getMovieByTitle(cleanId, omdbKey())
                if (omdbResp.Response.equals("True", ignoreCase = true)) {
                    var info = MovieMappers.fromOmdbDetail(omdbResp)
                    if (hasTmdbAccess()) {
                        runCatching { resolveTmdbIdFromImdb(info.imdbId!!) }.getOrNull()?.let { resolved ->
                            info = info.copy(tmdbId = resolved)
                        }
                    }
                    cacheMovie(info)
                    CatalogResult.Success(info)
                } else {
                    CatalogResult.Error("Movie not found for identifier \"$cleanId\"", "NOT_FOUND")
                }
            }
        } catch (e: IOException) {
            CatalogResult.Error("Network error while fetching movie details: ${e.message}", "NETWORK_ERROR")
        } catch (e: HttpException) {
            CatalogResult.Error("Movie details API returned HTTP ${e.code()}", "HTTP_ERROR")
        } catch (e: Exception) {
            CatalogResult.Error(e.message ?: "Failed to fetch movie details", "DETAIL_ERROR")
        }
    }

    suspend fun getSimilarMovies(movieId: String, maxCandidates: Int = 12): CatalogResult<List<MovieInfo>> =
        withContext(ioDispatcher) {
            val cleanId = movieId.trim()
            if (cleanId.isBlank()) {
                return@withContext CatalogResult.Error("movie_id cannot be blank", "INVALID_INPUT")
            }
            if (!hasTmdbAccess()) {
                return@withContext CatalogResult.Error(
                    "Similar-movie lookup requires TMDB API configuration (OMDb API does not support similarity queries). Please add TMDB_API_KEY in local.properties or AI Settings, or configure the backend proxy.",
                    "TMDB_NOT_CONFIGURED"
                )
            }

            return@withContext try {
                ensureGenresLoaded()
                val tmdbId = resolveAnyToTmdbId(cleanId)
                    ?: return@withContext CatalogResult.Error(
                        "Could not resolve movie \"$cleanId\" on TMDB",
                        "NOT_FOUND"
                    )

                // Combine /recommendations (often higher relevance) and /similar, preserving order & deduplicating
                val recResp = runCatching { fetchTmdbRecommendations(tmdbId) }.getOrNull()
                val simResp = runCatching { fetchTmdbSimilar(tmdbId) }.getOrNull()
                val combined = (recResp?.results.orEmpty() + simResp?.results.orEmpty())
                    .distinctBy { it.id }
                    .filter { it.id != tmdbId }
                    .take(maxCandidates)

                if (combined.isEmpty()) {
                    return@withContext CatalogResult.Success(emptyList(), "No similar movies found on TMDB.")
                }

                val enriched = enrichTmdbCandidates(combined)
                CatalogResult.Success(enriched)
            } catch (e: IOException) {
                CatalogResult.Error("Network error while fetching similar movies: ${e.message}", "NETWORK_ERROR")
            } catch (e: HttpException) {
                CatalogResult.Error("TMDB similar movies API returned HTTP ${e.code()}", "HTTP_ERROR")
            } catch (e: Exception) {
                CatalogResult.Error(e.message ?: "Failed to fetch similar movies", "SIMILAR_ERROR")
            }
        }

    suspend fun discoverMovies(filters: MovieDiscoverFilters): CatalogResult<List<MovieInfo>> =
        withContext(ioDispatcher) {
            if (!hasTmdbAccess()) {
                return@withContext CatalogResult.Error(
                    "Movie discovery by genre, rating, and runtime requires TMDB API configuration (OMDb API only supports title search). Please add TMDB_API_KEY in local.properties or AI Settings, or configure the backend proxy.",
                    "TMDB_NOT_CONFIGURED"
                )
            }

            return@withContext try {
                ensureGenresLoaded()
                val genreIds = filters.genres.mapNotNull { resolveGenreId(it) }
                val withGenresParam = genreIds.takeIf { it.isNotEmpty() }?.joinToString(",")
                val releaseFrom = filters.releaseYearFrom?.let { "$it-01-01" }
                val releaseTo = filters.releaseYearTo?.let { "$it-12-31" }
                val sortBy = when (filters.sortBy.lowercase()) {
                    "rating", "vote_average.desc" -> "vote_average.desc"
                    "release_date", "release_date.desc" -> "primary_release_date.desc"
                    else -> "popularity.desc"
                }

                val response = fetchTmdbDiscover(
                    withGenres = withGenresParam,
                    minRating = filters.minRating,
                    maxRuntime = filters.maxRuntimeMinutes,
                    minRuntime = filters.minRuntimeMinutes,
                    releaseYear = filters.releaseYear,
                    releaseDateFrom = releaseFrom,
                    releaseDateTo = releaseTo,
                    language = filters.language,
                    sortBy = sortBy
                )

                val candidateLimit = filters.limit.coerceIn(1, 15)
                val candidates = response.results.take(candidateLimit)
                if (candidates.isEmpty()) {
                    return@withContext CatalogResult.Success(
                        emptyList(),
                        "No movies matched the specified discovery filters."
                    )
                }

                val enriched = enrichTmdbCandidates(candidates)
                CatalogResult.Success(enriched)
            } catch (e: IOException) {
                CatalogResult.Error("Network error while discovering movies: ${e.message}", "NETWORK_ERROR")
            } catch (e: HttpException) {
                CatalogResult.Error("TMDB discover API returned HTTP ${e.code()}", "HTTP_ERROR")
            } catch (e: Exception) {
                CatalogResult.Error(e.message ?: "Failed to discover movies", "DISCOVER_ERROR")
            }
        }

    suspend fun getTrendingMovies(timeWindow: String = "day", page: Int = 1): CatalogResult<List<MovieInfo>> =
        fetchTmdbMovieList("trending/$timeWindow") {
            if (tmdbKey().isNotBlank()) {
                tmdbApi.getTrendingMovies(timeWindow = timeWindow, apiKey = tmdbKey(), page = page)
            } else {
                proxyGet("/tmdb/trending/movie/$timeWindow", mapOf("page" to page.toString()), TmdbSearchResponse::class.java)
            }
        }

    suspend fun getPopularMovies(page: Int = 1): CatalogResult<List<MovieInfo>> =
        fetchTmdbMovieList("popular") {
            if (tmdbKey().isNotBlank()) {
                tmdbApi.getPopularMovies(apiKey = tmdbKey(), page = page)
            } else {
                proxyGet("/tmdb/movie/popular", mapOf("page" to page.toString()), TmdbSearchResponse::class.java)
            }
        }

    suspend fun getTopRatedMovies(page: Int = 1): CatalogResult<List<MovieInfo>> =
        fetchTmdbMovieList("top_rated") {
            if (tmdbKey().isNotBlank()) {
                tmdbApi.getTopRatedMovies(apiKey = tmdbKey(), page = page)
            } else {
                proxyGet("/tmdb/movie/top_rated", mapOf("page" to page.toString()), TmdbSearchResponse::class.java)
            }
        }

    suspend fun getUpcomingMovies(page: Int = 1): CatalogResult<List<MovieInfo>> =
        fetchTmdbMovieList("upcoming") {
            if (tmdbKey().isNotBlank()) {
                tmdbApi.getUpcomingMovies(apiKey = tmdbKey(), page = page)
            } else {
                proxyGet("/tmdb/movie/upcoming", mapOf("page" to page.toString()), TmdbSearchResponse::class.java)
            }
        }

    suspend fun getAvailableGenres(): CatalogResult<List<String>> = withContext(ioDispatcher) {
        if (!hasTmdbAccess()) {
            return@withContext CatalogResult.Error(
                "TMDB API key is required to load genres.",
                "TMDB_NOT_CONFIGURED"
            )
        }
        try {
            ensureGenresLoaded()
            CatalogResult.Success(genreIdToName.values.distinct().sorted())
        } catch (e: Exception) {
            CatalogResult.Error(e.message ?: "Failed to load genres", "GENRE_ERROR")
        }
    }

    private suspend fun fetchTmdbMovieList(
        label: String,
        fetcher: suspend () -> TmdbSearchResponse
    ): CatalogResult<List<MovieInfo>> = withContext(ioDispatcher) {
        if (!hasTmdbAccess()) {
            return@withContext CatalogResult.Error(
                "TMDB API configuration is required. Please add TMDB_API_KEY in local.properties or AI Settings.",
                "TMDB_NOT_CONFIGURED"
            )
        }
        return@withContext try {
            ensureGenresLoaded()
            val response = fetcher()
            val movies = response.results.map { MovieMappers.fromTmdbSummary(it, genreIdToName) }
            CatalogResult.Success(movies)
        } catch (e: IOException) {
            CatalogResult.Error("Network error while fetching $label movies: ${e.message}", "NETWORK_ERROR")
        } catch (e: HttpException) {
            CatalogResult.Error("TMDB $label API returned HTTP ${e.code()}", "HTTP_ERROR")
        } catch (e: Exception) {
            CatalogResult.Error(e.message ?: "Failed to fetch $label movies", "TMDB_ERROR")
        }
    }

    suspend fun getWatchProviders(movieId: String, region: String = "US"): CatalogResult<WatchProvidersInfo> =
        withContext(ioDispatcher) {
            val cleanId = movieId.trim()
            val cleanRegion = region.trim().uppercase().ifBlank { "US" }
            if (cleanId.isBlank()) {
                return@withContext CatalogResult.Error("movie_id cannot be blank", "INVALID_INPUT")
            }
            if (!hasTmdbAccess()) {
                return@withContext CatalogResult.Success(
                    WatchProvidersInfo(
                        movieId = cleanId,
                        movieTitle = detailCache[cleanId]?.title,
                        region = cleanRegion,
                        available = false,
                        message = "Streaming provider data requires TMDB API configuration (OMDb does not provide streaming availability)."
                    )
                )
            }

            return@withContext try {
                val tmdbId = resolveAnyToTmdbId(cleanId)
                    ?: return@withContext CatalogResult.Error(
                        "Could not resolve movie \"$cleanId\" on TMDB",
                        "NOT_FOUND"
                    )
                val title = detailCache[cleanId]?.title ?: detailCache["tmdb:$tmdbId"]?.title
                    ?: runCatching { fetchTmdbDetail(tmdbId).title }.getOrNull()

                val resp = fetchTmdbWatchProviders(tmdbId)
                val regionData = resp.results[cleanRegion]
                if (regionData == null) {
                    return@withContext CatalogResult.Success(
                        WatchProvidersInfo(
                            movieId = cleanId,
                            movieTitle = title,
                            region = cleanRegion,
                            available = false,
                            message = "No streaming, rent, or buy provider listings found for region $cleanRegion."
                        )
                    )
                }

                val providers = buildList {
                    regionData.flatrate.orEmpty().forEach {
                        add(StreamingProvider(it.providerName, "stream", MovieMappers.tmdbLogoUrl(it.logoPath)))
                    }
                    regionData.free.orEmpty().forEach {
                        add(StreamingProvider(it.providerName, "free", MovieMappers.tmdbLogoUrl(it.logoPath)))
                    }
                    regionData.ads.orEmpty().forEach {
                        add(StreamingProvider(it.providerName, "ads", MovieMappers.tmdbLogoUrl(it.logoPath)))
                    }
                    regionData.rent.orEmpty().forEach {
                        add(StreamingProvider(it.providerName, "rent", MovieMappers.tmdbLogoUrl(it.logoPath)))
                    }
                    regionData.buy.orEmpty().forEach {
                        add(StreamingProvider(it.providerName, "buy", MovieMappers.tmdbLogoUrl(it.logoPath)))
                    }
                }

                CatalogResult.Success(
                    WatchProvidersInfo(
                        movieId = cleanId,
                        movieTitle = title,
                        region = cleanRegion,
                        available = providers.isNotEmpty(),
                        justWatchLink = regionData.link,
                        providers = providers,
                        message = if (providers.isEmpty()) "No provider listings available for $cleanRegion." else null
                    )
                )
            } catch (e: IOException) {
                CatalogResult.Error("Network error while checking watch providers: ${e.message}", "NETWORK_ERROR")
            } catch (e: HttpException) {
                CatalogResult.Error("TMDB watch providers API returned HTTP ${e.code()}", "HTTP_ERROR")
            } catch (e: Exception) {
                CatalogResult.Error(e.message ?: "Failed to fetch watch providers", "PROVIDERS_ERROR")
            }
        }

    fun getCachedMovie(movieId: String): MovieInfo? = detailCache[movieId]

    private suspend fun enrichTmdbCandidates(items: List<com.example.watchme.model.TmdbMovieSummary>): List<MovieInfo> =
        coroutineScope {
            val semaphore = Semaphore(5)
            items.map { item ->
                async {
                    semaphore.withPermit {
                        val key = "tmdb:${item.id}"
                        detailCache[key] ?: runCatching {
                            val detail = fetchTmdbDetail(item.id)
                            MovieMappers.fromTmdbDetail(detail).also { cacheMovie(it) }
                        }.getOrElse {
                            MovieMappers.fromTmdbSummary(item, genreIdToName)
                        }
                    }
                }
            }.awaitAll()
        }

    private suspend fun cacheMovie(info: MovieInfo) {
        detailCache[info.id] = info
        info.imdbId?.let { detailCache[it] = info }
        info.tmdbId?.let { detailCache["tmdb:$it"] = info }
        MovieMappers.toHistoryEntity(info)?.let { entity ->
            runCatching { movieHistoryRepository?.storeMovie(entity) }
        }
    }

    private fun parseTmdbId(id: String): Int? {
        if (id.startsWith("tmdb:", ignoreCase = true)) {
            return id.removePrefix("tmdb:").removePrefix("TMDB:").toIntOrNull()
        }
        return id.toIntOrNull()
    }

    private suspend fun resolveAnyToTmdbId(movieId: String): Int? {
        parseTmdbId(movieId)?.let { return it }
        detailCache[movieId]?.tmdbId?.let { return it }
        if (movieId.startsWith("tt", ignoreCase = true)) {
            return resolveTmdbIdFromImdb(movieId)
        }
        // Try searching by title on TMDB
        val search = runCatching { fetchTmdbSearch(movieId) }.getOrNull()
        return search?.results?.firstOrNull()?.id
    }

    private suspend fun resolveTmdbIdFromImdb(imdbId: String): Int? {
        val key = tmdbKey()
        val found = if (key.isNotBlank()) {
            tmdbApi.findByExternalId(imdbId, key)
        } else {
            proxyGet("find/$imdbId", mapOf("external_source" to "imdb_id"), com.example.watchme.model.TmdbFindResponse::class.java)
        }
        return found.movieResults.firstOrNull()?.id
    }

    private suspend fun ensureGenresLoaded() {
        if (genreCache.isNotEmpty()) return
        val key = tmdbKey()
        val resp = runCatching {
            if (key.isNotBlank()) {
                tmdbApi.getMovieGenres(key)
            } else {
                proxyGet("genre/movie/list", emptyMap(), TmdbGenreListResponse::class.java)
            }
        }.getOrNull()
        resp?.genres?.forEach { genre ->
            genreCache[genre.name.lowercase()] = genre.id
            genreIdToName[genre.id] = genre.name
        }
        // Fallback aliases for common natural-language genre names
        genreCache.putIfAbsent("sci-fi", 878)
        genreCache.putIfAbsent("science fiction", 878)
        genreCache.putIfAbsent("scifi", 878)
        genreCache.putIfAbsent("action", 28)
        genreCache.putIfAbsent("adventure", 12)
        genreCache.putIfAbsent("animation", 16)
        genreCache.putIfAbsent("comedy", 35)
        genreCache.putIfAbsent("crime", 80)
        genreCache.putIfAbsent("documentary", 99)
        genreCache.putIfAbsent("drama", 18)
        genreCache.putIfAbsent("family", 10751)
        genreCache.putIfAbsent("fantasy", 14)
        genreCache.putIfAbsent("history", 36)
        genreCache.putIfAbsent("horror", 27)
        genreCache.putIfAbsent("music", 10402)
        genreCache.putIfAbsent("mystery", 9648)
        genreCache.putIfAbsent("romance", 10749)
        genreCache.putIfAbsent("thriller", 53)
        genreCache.putIfAbsent("war", 10752)
        genreCache.putIfAbsent("western", 37)
    }

    private fun resolveGenreId(input: String): Int? {
        input.trim().toIntOrNull()?.let { return it }
        val normalized = input.trim().lowercase()
        return genreCache[normalized]
            ?: genreCache.entries.firstOrNull { it.key.contains(normalized) || normalized.contains(it.key) }?.value
    }

    private suspend fun fetchTmdbSearch(query: String): TmdbSearchResponse {
        val key = tmdbKey()
        return if (key.isNotBlank()) {
            tmdbApi.searchMovies(key, query)
        } else {
            proxyGet("search/movie", mapOf("query" to query, "include_adult" to "false"), TmdbSearchResponse::class.java)
        }
    }

    private suspend fun fetchTmdbDetail(tmdbId: Int): TmdbMovieDetailResponse {
        val key = tmdbKey()
        return if (key.isNotBlank()) {
            tmdbApi.getMovieDetails(tmdbId, key)
        } else {
            proxyGet("movie/$tmdbId", mapOf("append_to_response" to "external_ids"), TmdbMovieDetailResponse::class.java)
        }
    }

    private suspend fun fetchTmdbRecommendations(tmdbId: Int): TmdbSearchResponse {
        val key = tmdbKey()
        return if (key.isNotBlank()) {
            tmdbApi.getRecommendedMovies(tmdbId, key)
        } else {
            proxyGet("movie/$tmdbId/recommendations", emptyMap(), TmdbSearchResponse::class.java)
        }
    }

    private suspend fun fetchTmdbSimilar(tmdbId: Int): TmdbSearchResponse {
        val key = tmdbKey()
        return if (key.isNotBlank()) {
            tmdbApi.getSimilarMovies(tmdbId, key)
        } else {
            proxyGet("movie/$tmdbId/similar", emptyMap(), TmdbSearchResponse::class.java)
        }
    }

    private suspend fun fetchTmdbDiscover(
        withGenres: String?,
        minRating: Double?,
        maxRuntime: Int?,
        minRuntime: Int?,
        releaseYear: Int?,
        releaseDateFrom: String?,
        releaseDateTo: String?,
        language: String?,
        sortBy: String
    ): TmdbSearchResponse {
        val key = tmdbKey()
        return if (key.isNotBlank()) {
            tmdbApi.discoverMovies(
                apiKey = key,
                withGenres = withGenres,
                minRating = minRating,
                maxRuntimeMinutes = maxRuntime,
                minRuntimeMinutes = minRuntime,
                releaseYear = releaseYear,
                releaseDateFrom = releaseDateFrom,
                releaseDateTo = releaseDateTo,
                language = language,
                sortBy = sortBy
            )
        } else {
            val params = buildMap {
                withGenres?.let { put("with_genres", it) }
                minRating?.let { put("vote_average.gte", it.toString()) }
                put("vote_count.gte", "50")
                maxRuntime?.let { put("with_runtime.lte", it.toString()) }
                minRuntime?.let { put("with_runtime.gte", it.toString()) }
                releaseYear?.let { put("primary_release_year", it.toString()) }
                releaseDateFrom?.let { put("primary_release_date.gte", it) }
                releaseDateTo?.let { put("primary_release_date.lte", it) }
                language?.let { put("with_original_language", it) }
                put("sort_by", sortBy)
                put("include_adult", "false")
            }
            proxyGet("discover/movie", params, TmdbSearchResponse::class.java)
        }
    }

    private suspend fun fetchTmdbWatchProviders(tmdbId: Int): TmdbWatchProvidersResponse {
        val key = tmdbKey()
        return if (key.isNotBlank()) {
            tmdbApi.getWatchProviders(tmdbId, key)
        } else {
            proxyGet("movie/$tmdbId/watch/providers", emptyMap(), TmdbWatchProvidersResponse::class.java)
        }
    }

    private fun <T> proxyGet(path: String, queryParams: Map<String, String>, clazz: Class<T>): T {
        val base = proxyBaseUrl()
        if (base.isBlank()) throw IllegalStateException("Backend proxy URL is not configured")
        val urlBuilder = "$base/api/tmdb/$path".toHttpUrlOrNull()?.newBuilder()
            ?: throw IllegalArgumentException("Invalid proxy URL: $base")
        queryParams.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val request = Request.Builder().url(urlBuilder.build()).get().build()
        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Proxy TMDB HTTP ${response.code}: $body")
            }
            return gson.fromJson(body, clazz)
        }
    }
}
