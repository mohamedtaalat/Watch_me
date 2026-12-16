package com.example.watchme.model

data class TmdbVideosResponse(
    val id: Int = 0,
    val results: List<TmdbVideoItem> = emptyList()
)

data class TmdbVideoItem(
    val id: String = "",
    val key: String = "",
    val name: String = "",
    val site: String = "",
    val type: String = "",
    val official: Boolean = false
)

data class TmdbCreditsResponse(
    val id: Int = 0,
    val cast: List<TmdbCastMember> = emptyList(),
    val crew: List<TmdbCrewMember> = emptyList()
)

data class TmdbCastMember(
    val id: Int = 0,
    val name: String = "",
    val character: String? = null,
    val profile_path: String? = null
)

data class TmdbCrewMember(
    val id: Int = 0,
    val name: String = "",
    val job: String? = null,
    val department: String? = null
)
