package com.example.watchme

import com.example.watchme.model.MovieInfo
import com.example.watchme.model.MovieMappers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MovieInfoTest {

    @Test
    fun `formattedRuntime and formattedRating format values and fallbacks`() {
        val movieWithData = MovieInfo(
            id = "tt1375666",
            title = "Inception",
            runtimeMinutes = 148,
            rating = 8.8
        )
        val movieWithoutData = MovieInfo(
            id = "tt0000000",
            title = "Unknown"
        )

        assertEquals("148 min", movieWithData.formattedRuntime)
        assertEquals("8.8", movieWithData.formattedRating)
        assertEquals("Runtime N/A", movieWithoutData.formattedRuntime)
        assertEquals("N/A", movieWithoutData.formattedRating)
    }

    @Test
    fun `tmdbPosterUrl and tmdbLogoUrl handle null, blank, relative, and absolute urls`() {
        assertNull(MovieMappers.tmdbPosterUrl(null))
        assertNull(MovieMappers.tmdbPosterUrl("   "))
        assertNull(MovieMappers.tmdbLogoUrl("null"))

        assertEquals(
            "https://image.tmdb.org/t/p/w500/abc.jpg",
            MovieMappers.tmdbPosterUrl("/abc.jpg")
        )
        assertEquals(
            "https://example.com/poster.jpg",
            MovieMappers.tmdbPosterUrl("https://example.com/poster.jpg")
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w154/logo.png",
            MovieMappers.tmdbLogoUrl("/logo.png")
        )
    }

    @Test
    fun `parseRuntimeMinutes extracts integer minutes or returns null`() {
        assertEquals(148, MovieMappers.parseRuntimeMinutes("148 min"))
        assertNull(MovieMappers.parseRuntimeMinutes("N/A"))
        assertNull(MovieMappers.parseRuntimeMinutes(null))
    }
}
