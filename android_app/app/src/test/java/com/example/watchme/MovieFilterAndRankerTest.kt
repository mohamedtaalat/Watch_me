package com.example.watchme

import com.example.watchme.agent.ranking.MovieFilterAndRanker
import com.example.watchme.agent.ranking.MovieFilterCriteria
import com.example.watchme.model.MovieInfo
import com.example.watchme.model.MovieMappers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MovieFilterAndRankerTest {

    private fun movie(
        id: String,
        title: String,
        rating: Double?,
        runtime: Int?,
        genres: List<String> = listOf("Science Fiction", "Drama"),
        popularity: Double = 50.0,
        lang: String = "en"
    ) = MovieInfo(
        id = id,
        title = title,
        rating = rating,
        runtimeMinutes = runtime,
        genres = genres,
        popularity = popularity,
        originalLanguage = lang
    )

    @Test
    fun filterMovies_excludesLongMissingAndLowRatedMoviesStrictly() {
        val candidates = listOf(
            movie("1", "Arrival", 7.9, 116),
            movie("2", "Exact Two Hours", 8.1, 120), // excluded when strictly < 120
            movie("3", "Blade Runner 2049", 8.0, 164), // too long
            movie("4", "Missing Runtime", 8.2, null), // must not assume it passes
            movie("5", "Missing Rating", null, 95), // must not assume it passes
            movie("6", "Low Rated Short", 6.2, 95), // below 7.5
            movie("7", "Source Code", 7.5, 93)
        )

        val summary = MovieFilterAndRanker.filterMovies(
            candidates,
            MovieFilterCriteria(
                minRating = 7.5,
                maxRuntimeMinutes = 120,
                maxRuntimeExclusive = true
            )
        )

        assertEquals(listOf("Arrival", "Source Code"), summary.passed.map { it.title })
        assertEquals(2, summary.excludedByRuntime)
        assertEquals(1, summary.excludedByRating)
        assertEquals(2, summary.excludedMissingMetadata)
    }

    @Test
    fun rankMovies_prioritizesGenreRelevanceRatingAndSimilarity() {
        val movies = listOf(
            movie("a", "Action Only", 8.0, 110, genres = listOf("Action"), popularity = 80.0),
            movie("b", "SciFi Mystery Match", 7.9, 116, genres = listOf("Science Fiction", "Mystery", "Drama"), popularity = 90.0),
            movie("c", "SciFi Low Pop", 7.6, 105, genres = listOf("Science Fiction"), popularity = 20.0)
        )

        val ranked = MovieFilterAndRanker.rankMovies(
            movies = movies,
            preferredGenres = listOf("Science Fiction", "Mystery", "Drama"),
            preferredLanguage = "en",
            maxRuntimeMinutes = 120,
            similarityRankMap = mapOf("b" to 0, "c" to 1, "a" to 4)
        )

        assertEquals("SciFi Mystery Match", ranked.first().title)
    }

    @Test
    fun movieMappers_parseRuntimeAndSanitizeNA() {
        assertEquals(169, MovieMappers.parseRuntimeMinutes("169 min"))
        assertNull(MovieMappers.parseRuntimeMinutes("N/A"))
        assertEquals(2014, MovieMappers.parseYear("07 Nov 2014"))
        assertEquals(8.7, MovieMappers.parseRating("8.7")!!, 0.001)
        assertNull(MovieMappers.parseRating("N/A"))
        assertTrue(MovieMappers.parseGenres("N/A").isEmpty())
    }
}
