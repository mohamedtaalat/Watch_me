package com.example.watchme.model

import com.google.gson.annotations.SerializedName

data class TmdbSearchResponse(
    val page: Int = 1,
    val results: List<TmdbMovieSummary> = emptyList(),
    @SerializedName("total_results") val totalResults: Int = 0,
    @SerializedName("total_pages") val totalPages: Int = 0
)

data class TmdbMovieSummary(
    val id: Int,
    val title: String? = null,
    @SerializedName("original_title") val originalTitle: String? = null,
    val overview: String? = null,
    @SerializedName("poster_path") val posterPath: String? = null,
    @SerializedName("backdrop_path") val backdropPath: String? = null,
    @SerializedName("release_date") val releaseDate: String? = null,
    @SerializedName("vote_average") val voteAverage: Double? = null,
    @SerializedName("vote_count") val voteCount: Int? = null,
    @SerializedName("genre_ids") val genreIds: List<Int> = emptyList(),
    @SerializedName("original_language") val originalLanguage: String? = null,
    val popularity: Double? = null
)

data class TmdbGenre(
    val id: Int,
    val name: String
)

data class TmdbGenreListResponse(
    val genres: List<TmdbGenre> = emptyList()
)

data class TmdbExternalIds(
    @SerializedName("imdb_id") val imdbId: String? = null
)

data class TmdbMovieDetailResponse(
    val id: Int,
    @SerializedName("imdb_id") val imdbId: String? = null,
    @SerializedName("external_ids") val externalIds: TmdbExternalIds? = null,
    val title: String? = null,
    val overview: String? = null,
    @SerializedName("poster_path") val posterPath: String? = null,
    @SerializedName("release_date") val releaseDate: String? = null,
    val runtime: Int? = null,
    @SerializedName("vote_average") val voteAverage: Double? = null,
    @SerializedName("vote_count") val voteCount: Int? = null,
    val genres: List<TmdbGenre> = emptyList(),
    @SerializedName("original_language") val originalLanguage: String? = null,
    val popularity: Double? = null,
    val tagline: String? = null,
    val status: String? = null
)

data class TmdbFindResponse(
    @SerializedName("movie_results") val movieResults: List<TmdbMovieSummary> = emptyList()
)

data class TmdbWatchProvidersResponse(
    val id: Int,
    val results: Map<String, TmdbRegionProviders> = emptyMap()
)

data class TmdbRegionProviders(
    val link: String? = null,
    val flatrate: List<TmdbProviderItem>? = null,
    val rent: List<TmdbProviderItem>? = null,
    val buy: List<TmdbProviderItem>? = null,
    val free: List<TmdbProviderItem>? = null,
    val ads: List<TmdbProviderItem>? = null
)

data class TmdbProviderItem(
    @SerializedName("provider_id") val providerId: Int,
    @SerializedName("provider_name") val providerName: String,
    @SerializedName("logo_path") val logoPath: String? = null,
    @SerializedName("display_priority") val displayPriority: Int? = null
)
