package com.example.watchme

import com.example.watchme.agent.MovieAssistantAgent
import com.example.watchme.agent.llm.LlmException
import com.example.watchme.agent.llm.LlmMessage
import com.example.watchme.agent.llm.LlmService
import com.example.watchme.agent.llm.LlmToolCall
import com.example.watchme.agent.llm.LlmTurnRequest
import com.example.watchme.agent.llm.LlmTurnResponse
import com.example.watchme.agent.model.AgentProgressEvent
import com.example.watchme.agent.tools.MovieToolsFactory
import com.example.watchme.agent.tools.ToolRegistry
import com.example.watchme.api.OmdbApi
import com.example.watchme.api.TmdbApi
import com.example.watchme.data.AiConfigSource
import com.example.watchme.data.AiRuntimeConfig
import com.example.watchme.data.LlmProviderType
import com.example.watchme.data.MovieCatalogRepository
import com.example.watchme.data.UserPreferences
import com.example.watchme.data.UserPreferencesSource
import com.example.watchme.data.WatchlistRepository
import com.example.watchme.data.local.dao.WatchlistDao
import com.example.watchme.data.local.entity.WatchlistEntity
import com.example.watchme.model.OmdbMovieResponse
import com.example.watchme.model.OmdbSearchResponse
import com.example.watchme.model.TmdbExternalIds
import com.example.watchme.model.TmdbFindResponse
import com.example.watchme.model.TmdbGenre
import com.example.watchme.model.TmdbGenreListResponse
import com.example.watchme.model.TmdbMovieDetailResponse
import com.example.watchme.model.TmdbMovieSummary
import com.example.watchme.model.TmdbProviderItem
import com.example.watchme.model.TmdbRegionProviders
import com.example.watchme.model.TmdbSearchResponse
import com.example.watchme.model.TmdbWatchProvidersResponse
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class MovieAssistantAgentTest {

    // ---- Test Doubles (Real tool execution over deterministic fake APIs & DAO) ----

    private class InMemoryWatchlistDao : WatchlistDao {
        private val items = linkedMapOf<String, WatchlistEntity>()
        private val flow = MutableStateFlow<List<WatchlistEntity>>(emptyList())

        override suspend fun upsert(item: WatchlistEntity) {
            items[item.movieId] = item
            flow.value = items.values.sortedByDescending { it.addedAt }
        }

        override fun observeAll(): Flow<List<WatchlistEntity>> = flow

        override suspend fun getAll(): List<WatchlistEntity> =
            items.values.sortedByDescending { it.addedAt }

        override suspend fun findMatching(id: String, imdbId: String?, tmdbId: Int?): WatchlistEntity? =
            items.values.firstOrNull { entity ->
                entity.movieId == id ||
                    (imdbId != null && entity.imdbId == imdbId) ||
                    (tmdbId != null && entity.tmdbId == tmdbId)
            }

        override suspend fun deleteById(movieId: String): Int {
            val removed = items.remove(movieId) != null
            flow.value = items.values.sortedByDescending { it.addedAt }
            return if (removed) 1 else 0
        }

        override suspend fun updateWatched(movieId: String, isWatched: Boolean, watchedAt: Long?) {
            items[movieId]?.let {
                items[movieId] = it.copy(isWatched = isWatched, watchedAt = watchedAt)
                flow.value = items.values.sortedByDescending { e -> e.addedAt }
            }
        }

        override suspend fun updateRatingAndNotes(movieId: String, userRating: Float?, userNotes: String?) {
            items[movieId]?.let {
                items[movieId] = it.copy(userRating = userRating, userNotes = userNotes)
                flow.value = items.values.sortedByDescending { e -> e.addedAt }
            }
        }

        override suspend fun updateCollection(movieId: String, collectionName: String) {
            items[movieId]?.let {
                items[movieId] = it.copy(collectionName = collectionName)
                flow.value = items.values.sortedByDescending { e -> e.addedAt }
            }
        }

        override suspend fun clearAll() {
            items.clear()
            flow.value = emptyList()
        }
    }

    private class FakeOmdbApi : OmdbApi {
        var failNetwork: Boolean = false
        override suspend fun getMovieByTitle(title: String, apiKey: String): OmdbMovieResponse {
            if (failNetwork) throw IOException("Simulated OMDb outage")
            return OmdbMovieResponse(imdbID = "", Response = "False", Error = "Movie not found!")
        }

        override suspend fun searchMovies(query: String, apiKey: String): OmdbSearchResponse {
            if (failNetwork) throw IOException("Simulated OMDb outage")
            return OmdbSearchResponse(Response = "False", Error = "Movie not found!")
        }

        override suspend fun getMovieById(imdbId: String, apiKey: String): OmdbMovieResponse {
            if (failNetwork) throw IOException("Simulated OMDb outage")
            return OmdbMovieResponse(imdbID = "", Response = "False", Error = "Movie not found!")
        }
    }

    private class FakeTmdbApi : TmdbApi {
        override suspend fun getMovieVideos(movieId: Int, apiKey: String) =
            com.example.watchme.model.TmdbVideosResponse()

        override suspend fun getMovieCredits(movieId: Int, apiKey: String) =
            com.example.watchme.model.TmdbCreditsResponse()
        var failNetwork: Boolean = false

        private val genres = listOf(
            TmdbGenre(28, "Action"),
            TmdbGenre(18, "Drama"),
            TmdbGenre(9648, "Mystery"),
            TmdbGenre(878, "Science Fiction"),
            TmdbGenre(53, "Thriller")
        )

        private val details = mapOf(
            157336 to TmdbMovieDetailResponse(
                id = 157336,
                externalIds = TmdbExternalIds("tt0816692"),
                title = "Interstellar",
                overview = "Explorers travel through a wormhole in space.",
                posterPath = "/interstellar.jpg",
                releaseDate = "2014-11-05",
                runtime = 169,
                voteAverage = 8.4,
                voteCount = 34000,
                genres = listOf(TmdbGenre(878, "Science Fiction"), TmdbGenre(18, "Drama")),
                originalLanguage = "en",
                popularity = 140.0
            ),
            27205 to TmdbMovieDetailResponse(
                id = 27205,
                externalIds = TmdbExternalIds("tt1375666"),
                title = "Inception",
                overview = "A thief enters dreams to plant an idea.",
                posterPath = "/inception.jpg",
                releaseDate = "2010-07-15",
                runtime = 148,
                voteAverage = 8.4,
                voteCount = 35000,
                genres = listOf(TmdbGenre(28, "Action"), TmdbGenre(878, "Science Fiction")),
                originalLanguage = "en",
                popularity = 130.0
            ),
            329865 to TmdbMovieDetailResponse(
                id = 329865,
                externalIds = TmdbExternalIds("tt2543164"),
                title = "Arrival",
                overview = "A linguist communicates with alien visitors.",
                posterPath = "/arrival.jpg",
                releaseDate = "2016-11-10",
                runtime = 116,
                voteAverage = 7.9,
                voteCount = 17000,
                genres = listOf(TmdbGenre(878, "Science Fiction"), TmdbGenre(9648, "Mystery"), TmdbGenre(18, "Drama")),
                originalLanguage = "en",
                popularity = 88.0
            ),
            45612 to TmdbMovieDetailResponse(
                id = 45612,
                externalIds = TmdbExternalIds("tt0945513"),
                title = "Source Code",
                overview = "A soldier relives the last 8 minutes on a train.",
                posterPath = "/sourcecode.jpg",
                releaseDate = "2011-03-30",
                runtime = 93,
                voteAverage = 7.5,
                voteCount = 10000,
                genres = listOf(TmdbGenre(878, "Science Fiction"), TmdbGenre(9648, "Mystery"), TmdbGenre(53, "Thriller")),
                originalLanguage = "en",
                popularity = 65.0
            ),
            19908 to TmdbMovieDetailResponse(
                id = 19908,
                externalIds = TmdbExternalIds("tt1182345"),
                title = "Moon",
                overview = "An astronaut nears the end of his solitary lunar stint.",
                posterPath = "/moon.jpg",
                releaseDate = "2009-06-12",
                runtime = 97,
                voteAverage = 7.8,
                voteCount = 5500,
                genres = listOf(TmdbGenre(878, "Science Fiction"), TmdbGenre(18, "Drama")),
                originalLanguage = "en",
                popularity = 55.0
            ),
            335984 to TmdbMovieDetailResponse(
                id = 335984,
                externalIds = TmdbExternalIds("tt1856101"),
                title = "Blade Runner 2049",
                overview = "A young blade runner unearths a long-buried secret.",
                posterPath = "/br2049.jpg",
                releaseDate = "2017-10-04",
                runtime = 164,
                voteAverage = 8.0,
                voteCount = 13000,
                genres = listOf(TmdbGenre(878, "Science Fiction"), TmdbGenre(18, "Drama")),
                originalLanguage = "en",
                popularity = 95.0
            ),
            76341 to TmdbMovieDetailResponse(
                id = 76341,
                externalIds = TmdbExternalIds("tt1392190"),
                title = "Mad Max: Fury Road",
                overview = "A post-apocalyptic high-speed chase across the wasteland.",
                posterPath = "/madmax.jpg",
                releaseDate = "2015-05-13",
                runtime = 120,
                voteAverage = 7.6,
                voteCount = 22000,
                genres = listOf(TmdbGenre(28, "Action")),
                originalLanguage = "en",
                popularity = 120.0
            ),
            245891 to TmdbMovieDetailResponse(
                id = 245891,
                externalIds = TmdbExternalIds("tt2911666"),
                title = "John Wick",
                overview = "An ex-hitman comes out of retirement.",
                posterPath = "/johnwick.jpg",
                releaseDate = "2014-10-22",
                runtime = 101,
                voteAverage = 7.4, // Note: below 7.5
                voteCount = 19000,
                genres = listOf(TmdbGenre(28, "Action")),
                originalLanguage = "en",
                popularity = 115.0
            ),
            155 to TmdbMovieDetailResponse(
                id = 155,
                externalIds = TmdbExternalIds("tt0468569"),
                title = "The Dark Knight",
                overview = "Batman faces the Joker in Gotham.",
                posterPath = "/tdk.jpg",
                releaseDate = "2008-07-16",
                runtime = 152,
                voteAverage = 8.5,
                voteCount = 32000,
                genres = listOf(TmdbGenre(28, "Action"), TmdbGenre(18, "Drama")),
                originalLanguage = "en",
                popularity = 145.0
            )
        )

        private fun summaryOf(id: Int): TmdbMovieSummary {
            val d = details.getValue(id)
            return TmdbMovieSummary(
                id = d.id,
                title = d.title,
                overview = d.overview,
                posterPath = d.posterPath,
                releaseDate = d.releaseDate,
                voteAverage = d.voteAverage,
                voteCount = d.voteCount,
                genreIds = d.genres.map { it.id },
                originalLanguage = d.originalLanguage,
                popularity = d.popularity
            )
        }

        override suspend fun searchMovies(apiKey: String, query: String, page: Int, includeAdult: Boolean): TmdbSearchResponse {
            if (failNetwork) throw IOException("Simulated TMDB network outage")
            val matches = details.values.filter { it.title!!.contains(query, ignoreCase = true) }
                .map { summaryOf(it.id) }
            return TmdbSearchResponse(results = matches, totalResults = matches.size)
        }

        override suspend fun getMovieDetails(movieId: Int, apiKey: String, appendToResponse: String): TmdbMovieDetailResponse {
            if (failNetwork) throw IOException("Simulated TMDB network outage")
            return details[movieId] ?: throw IllegalArgumentException("Not found: $movieId")
        }

        override suspend fun getSimilarMovies(movieId: Int, apiKey: String, page: Int): TmdbSearchResponse {
            if (failNetwork) throw IOException("Simulated TMDB network outage")
            return when (movieId) {
                157336 -> TmdbSearchResponse(results = listOf(summaryOf(329865), summaryOf(335984), summaryOf(45612), summaryOf(19908)))
                27205 -> TmdbSearchResponse(results = listOf(summaryOf(157336), summaryOf(45612), summaryOf(329865)))
                else -> TmdbSearchResponse(results = emptyList())
            }
        }

        override suspend fun getRecommendedMovies(movieId: Int, apiKey: String, page: Int): TmdbSearchResponse =
            getSimilarMovies(movieId, apiKey, page)

        override suspend fun getTrendingMovies(
            timeWindow: String,
            apiKey: String,
            page: Int
        ): TmdbSearchResponse {
            if (failNetwork) throw IOException("Simulated TMDB network outage")
            val results = details.values.map { summaryOf(it.id) }
            return TmdbSearchResponse(results = results, totalResults = results.size)
        }

        override suspend fun getPopularMovies(
            apiKey: String,
            page: Int
        ): TmdbSearchResponse = getTrendingMovies("day", apiKey, page)

        override suspend fun getTopRatedMovies(
            apiKey: String,
            page: Int
        ): TmdbSearchResponse = getTrendingMovies("day", apiKey, page)

        override suspend fun getUpcomingMovies(
            apiKey: String,
            page: Int
        ): TmdbSearchResponse = getTrendingMovies("day", apiKey, page)

        override suspend fun discoverMovies(
            apiKey: String,
            withGenres: String?,
            minRating: Double?,
            minVoteCount: Int?,
            maxRuntimeMinutes: Int?,
            minRuntimeMinutes: Int?,
            releaseYear: Int?,
            releaseDateFrom: String?,
            releaseDateTo: String?,
            language: String?,
            sortBy: String,
            includeAdult: Boolean,
            page: Int
        ): TmdbSearchResponse {
            if (failNetwork) throw IOException("Simulated TMDB network outage")
            val requestedGenreIds = withGenres?.split(",")?.mapNotNull { it.toIntOrNull() }.orEmpty()
            val results = details.values.filter { d ->
                (requestedGenreIds.isEmpty() || d.genres.any { it.id in requestedGenreIds }) &&
                    (minRating == null || (d.voteAverage ?: 0.0) >= minRating) &&
                    (maxRuntimeMinutes == null || (d.runtime ?: 999) <= maxRuntimeMinutes)
            }.map { summaryOf(it.id) }
            return TmdbSearchResponse(results = results, totalResults = results.size)
        }

        override suspend fun getWatchProviders(movieId: Int, apiKey: String): TmdbWatchProvidersResponse {
            if (failNetwork) throw IOException("Simulated TMDB network outage")
            return if (movieId == 157336) {
                TmdbWatchProvidersResponse(
                    id = movieId,
                    results = mapOf(
                        "US" to TmdbRegionProviders(
                            link = "https://www.themoviedb.org/movie/157336/watch",
                            flatrate = listOf(TmdbProviderItem(15, "Paramount Plus")),
                            rent = listOf(TmdbProviderItem(2, "Apple TV"))
                        )
                    )
                )
            } else {
                TmdbWatchProvidersResponse(id = movieId, results = emptyMap())
            }
        }

        override suspend fun findByExternalId(externalId: String, apiKey: String, externalSource: String): TmdbFindResponse {
            val found = details.values.firstOrNull { it.externalIds?.imdbId == externalId }
            return TmdbFindResponse(movieResults = found?.let { listOf(summaryOf(it.id)) }.orEmpty())
        }

        override suspend fun getMovieGenres(apiKey: String): TmdbGenreListResponse =
            TmdbGenreListResponse(genres = genres)
    }

    private class ScriptedLlmService(
        private val script: suspend (turnIndex: Int, request: LlmTurnRequest) -> LlmTurnResponse
    ) : LlmService {
        var turns = 0
        val recordedRequests = mutableListOf<LlmTurnRequest>()

        override suspend fun generateTurn(request: LlmTurnRequest): LlmTurnResponse {
            recordedRequests.add(request)
            return script(turns++, request)
        }
    }

    private fun createHarness(
        tmdbApi: TmdbApi = FakeTmdbApi(),
        omdbApi: OmdbApi = FakeOmdbApi(),
        llmService: LlmService?
    ): Triple<MovieAssistantAgent, WatchlistRepository, ToolRegistry> {
        val watchlistDao = InMemoryWatchlistDao()
        val watchlistRepo = WatchlistRepository(watchlistDao, auth = null, firestore = null)
        val prefsSource = object : UserPreferencesSource {
            override fun getPreferences() = UserPreferences(
                preferredGenres = listOf("Science Fiction", "Drama"),
                minHighRatingThreshold = 7.5,
                preferredLanguage = "en",
                region = "US",
                defaultRecommendationCount = 3
            )
        }
        val aiConfigSource = object : AiConfigSource {
            override fun currentConfig() = AiRuntimeConfig(
                providerType = LlmProviderType.BACKEND_PROXY,
                proxyBaseUrl = "http://localhost:3000",
                modelName = "gemini-2.5-flash",
                openAiBaseUrl = "https://api.openai.com/v1",
                directApiKey = "",
                tmdbApiKey = "test-tmdb-key"
            )
        }
        val catalogRepo = MovieCatalogRepository(
            omdbApi = omdbApi,
            tmdbApi = tmdbApi,
            movieHistoryRepository = null,
            aiConfigRepository = aiConfigSource,
            ioDispatcher = Dispatchers.Unconfined
        )
        val registry = ToolRegistry(
            MovieToolsFactory.createAll(catalogRepo, watchlistRepo, prefsSource)
        )
        val agent = MovieAssistantAgent(
            llmServiceProvider = { llmService },
            toolRegistry = registry,
            watchlistRepository = watchlistRepo
        )
        return Triple(agent, watchlistRepo, registry)
    }

    private fun jsonArgs(raw: String): JsonObject = JsonParser.parseString(raw).asJsonObject

    @Test
    fun scenario1_recommendMoviesLikeInterstellar_executesToolsAndFiltersRuntime() = runTest {
        val llm = ScriptedLlmService { turn, req ->
            when (turn) {
                0 -> LlmTurnResponse(
                    toolCalls = listOf(
                        LlmToolCall("c1", "get_user_preferences", JsonObject()),
                        LlmToolCall("c2", "search_movies", jsonArgs("""{"query":"Interstellar"}"""))
                    )
                )
                1 -> LlmTurnResponse(
                    toolCalls = listOf(
                        LlmToolCall("c3", "get_similar_movies", jsonArgs("""{"movie_id":"tmdb:157336"}"""))
                    )
                )
                else -> {
                    // Verify tool outputs actually reached the LLM in the messages
                    val toolOutputs = req.messages.filterIsInstance<LlmMessage.ToolResult>()
                    assertTrue(toolOutputs.any { it.toolName == "get_similar_movies" && it.resultJson.contains("Arrival") })
                    LlmTurnResponse(
                        text = """
                        {
                          "message": "Based on your preferences, here are 3 high-rated sci-fi movies under 2 hours similar to Interstellar.",
                          "recommendations": [
                            {"movie_id": "tt2543164", "reason": "Sci-Fi Mystery Drama at 116 min rated 7.9."},
                            {"movie_id": "tt1182345", "reason": "Thought-provoking Sci-Fi Drama at 97 min rated 7.8."},
                            {"movie_id": "tt0945513", "reason": "Tight Sci-Fi Mystery Thriller at 93 min rated 7.5."}
                          ]
                        }
                        """.trimIndent()
                    )
                }
            }
        }

        val (agent, _, _) = createHarness(llmService = llm)
        val progressEvents = mutableListOf<AgentProgressEvent>()

        val result = agent.handleUserRequest(
            "I want a movie to watch tonight. Something like Interstellar, but shorter than two hours, with a high rating."
        ) { progressEvents.add(it) }

        assertTrue(result.isSuccess)
        val outcome = result.getOrThrow()
        assertEquals(3, outcome.recommendations.size)
        assertTrue(outcome.recommendations.all { (it.movie.runtimeMinutes ?: 999) < 120 })
        assertTrue(outcome.recommendations.all { (it.movie.rating ?: 0.0) >= 7.5 })
        assertEquals(listOf("get_user_preferences", "search_movies", "get_similar_movies"), outcome.toolTrace.map { it.toolName })
        assertTrue(progressEvents.any { it.statusText.contains("Understanding your request") })
        assertTrue(progressEvents.any { it.statusText.contains("Searching for") })
        assertTrue(progressEvents.any { it.statusText.contains("Finding similar movies") })
    }

    @Test
    fun scenario2_discoverAndSaveBestTwoToWatchlist_modifiesSavedWatchlistAndPreventsDuplicates() = runTest {
        val llm = ScriptedLlmService { turn, _ ->
            when (turn) {
                0 -> LlmTurnResponse(
                    toolCalls = listOf(
                        LlmToolCall("d1", "discover_movies", jsonArgs("""{"genres":["Action"],"min_rating":7.5,"limit":5}"""))
                    )
                )
                1 -> LlmTurnResponse(
                    toolCalls = listOf(
                        LlmToolCall("w1", "add_to_watchlist", jsonArgs("""{"movie_id":"tt0468569"}""")),
                        LlmToolCall("w2", "add_to_watchlist", jsonArgs("""{"movie_id":"tt1375666"}""")),
                        LlmToolCall("w3", "add_to_watchlist", jsonArgs("""{"movie_id":"tt0468569"}""")) // duplicate test
                    )
                )
                else -> LlmTurnResponse(
                    text = """
                    {
                      "message": "I found top-rated Action movies and saved The Dark Knight and Inception to your watchlist.",
                      "recommendations": [
                        {"movie_id": "tt0468569", "reason": "Highest rated action movie (8.5)."},
                        {"movie_id": "tt1375666", "reason": "Acclaimed action sci-fi (8.4)."}
                      ]
                    }
                    """.trimIndent()
                )
            }
        }

        val (agent, watchlistRepo, _) = createHarness(llmService = llm)
        val result = agent.handleUserRequest("Find me five action movies and save the best two to my watchlist.") {}

        assertTrue(result.isSuccess)
        val saved = watchlistRepo.getWatchlist()
        assertEquals(2, saved.size) // duplicate tt0468569 was NOT inserted twice!
        assertTrue(saved.any { it.title == "The Dark Knight" })
        assertTrue(saved.any { it.title == "Inception" })
        assertTrue(result.getOrThrow().recommendations.all { it.isInWatchlist })
    }

    @Test
    fun scenario3_watchlistFilterShorterThan100Minutes() = runTest {
        val llm = ScriptedLlmService { turn, req ->
            when (turn) {
                0 -> LlmTurnResponse(toolCalls = listOf(LlmToolCall("gw", "get_watchlist", JsonObject())))
                else -> {
                    val toolOut = req.messages.filterIsInstance<LlmMessage.ToolResult>().first()
                    assertTrue(toolOut.resultJson.contains("Source Code"))
                    assertTrue(toolOut.resultJson.contains("Arrival"))
                    LlmTurnResponse(
                        text = """
                        {
                          "message": "From your watchlist, Source Code (93 min) is shorter than 100 minutes.",
                          "recommendations": [
                            {"movie_id": "tt0945513", "reason": "In your watchlist with a runtime of 93 minutes."}
                          ]
                        }
                        """.trimIndent()
                    )
                }
            }
        }

        val (agent, watchlistRepo, registry) = createHarness(llmService = llm)
        // Seed watchlist with 2 real movies via tool
        val seed1 = registry.execute("add_to_watchlist", jsonArgs("""{"movie_id":"tmdb:329865"}""")) // Arrival 116m
        assertTrue("seed1 failed: ${seed1.summary} | ${seed1.payloadJson}", seed1.success)
        val seed2 = registry.execute("add_to_watchlist", jsonArgs("""{"movie_id":"tmdb:45612"}"""))  // Source Code 93m
        assertTrue("seed2 failed: ${seed2.summary} | ${seed2.payloadJson}", seed2.success)
        assertEquals(2, watchlistRepo.getWatchlist().size)

        val result = agent.handleUserRequest("Show me movies in my watchlist that are shorter than 100 minutes.") {}
        assertTrue(result.isSuccess)
        val recs = result.getOrThrow().recommendations
        assertEquals(1, recs.size)
        assertEquals("Source Code", recs.first().movie.title)
    }

    @Test
    fun scenario4_watchProvidersLookup_returnsRealProvidersAndHandlesMissing() = runTest {
        val llm = ScriptedLlmService { turn, _ ->
            when (turn) {
                0 -> LlmTurnResponse(toolCalls = listOf(LlmToolCall("wp1", "get_watch_providers", jsonArgs("""{"movie_id":"tmdb:157336"}"""))))
                else -> LlmTurnResponse(
                    text = """{"message": "Interstellar is available to stream on Paramount Plus and rent on Apple TV in US.", "recommendations": []}"""
                )
            }
        }

        val (agent, _, _) = createHarness(llmService = llm)
        val result = agent.handleUserRequest("Where can I watch Interstellar?") {}

        assertTrue(result.isSuccess)
        val providers = result.getOrThrow().watchProviders
        assertEquals(1, providers.size)
        assertTrue(providers.first().available)
        assertTrue(providers.first().providers.any { it.name == "Paramount Plus" })
    }

    @Test
    fun scenario5_nonExistentMovieAndAntiHallucinationGuard() = runTest {
        val llm = ScriptedLlmService { turn, _ ->
            when (turn) {
                0 -> LlmTurnResponse(toolCalls = listOf(LlmToolCall("s1", "search_movies", jsonArgs("""{"query":"NonExistentFilmXYZ999"}"""))))
                else -> LlmTurnResponse(
                    // Even if an LLM tried to hallucinate an ID, agent MUST strip it!
                    text = """
                    {
                      "message": "I could not find any movie matching NonExistentFilmXYZ999.",
                      "recommendations": [
                        {"movie_id": "tt0000000_fake", "reason": "Hallucinated movie"}
                      ]
                    }
                    """.trimIndent()
                )
            }
        }

        val (agent, _, _) = createHarness(llmService = llm)
        val result = agent.handleUserRequest("Tell me about NonExistentFilmXYZ999") {}

        assertTrue(result.isSuccess)
        // Hallucinated movie_id MUST be filtered out because it never came from a tool!
        assertTrue(result.getOrThrow().recommendations.isEmpty())
    }

    @Test
    fun scenario6_apiFailureAndLlmFailureHandledCleanly() = runTest {
        val failingTmdb = FakeTmdbApi().apply { failNetwork = true }
        val failingOmdb = FakeOmdbApi().apply { failNetwork = true }

        val llmDuringApiFailure = ScriptedLlmService { turn, req ->
            when (turn) {
                0 -> LlmTurnResponse(toolCalls = listOf(LlmToolCall("s1", "search_movies", jsonArgs("""{"query":"Inception"}"""))))
                else -> {
                    val toolErr = req.messages.filterIsInstance<LlmMessage.ToolResult>().first()
                    assertTrue(toolErr.resultJson.contains("error"))
                    LlmTurnResponse(text = """{"message": "Movie API is currently unreachable due to a network error.", "recommendations": []}""")
                }
            }
        }

        val (agent1, _, _) = createHarness(tmdbApi = failingTmdb, omdbApi = failingOmdb, llmService = llmDuringApiFailure)
        val res1 = agent1.handleUserRequest("Find Inception") {}
        assertTrue(res1.isSuccess)
        assertFalse(res1.getOrThrow().toolTrace.first().success)

        // Test LLM error propagation
        val failingLlm = ScriptedLlmService { _, _ -> throw LlmException("Rate limit exceeded", "HTTP_429") }
        val (agent2, _, _) = createHarness(llmService = failingLlm)
        val res2 = agent2.handleUserRequest("Recommend something") {}
        assertTrue(res2.isFailure)
        assertEquals("Rate limit exceeded", res2.exceptionOrNull()?.message)
    }

    @Test
    fun scenario7_toolRegistryRejectsInvalidArgumentsAndUnknownTools() = runTest {
        val (_, _, registry) = createHarness(llmService = null)

        val missingArg = registry.execute("search_movies", JsonObject())
        assertFalse(missingArg.success)
        assertTrue(missingArg.payloadJson.contains("INVALID_ARGUMENTS"))

        val unknownTool = registry.execute("fake_tool", JsonObject())
        assertFalse(unknownTool.success)
        assertTrue(unknownTool.payloadJson.contains("UNKNOWN_TOOL"))
    }
}
