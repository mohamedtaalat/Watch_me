package com.example.watchme.home

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.watchme.BuildConfig
import com.example.watchme.R
import com.example.watchme.api.RetrofitClient
import com.example.watchme.data.AiConfigRepository
import com.example.watchme.data.AddWatchlistResult
import com.example.watchme.data.CatalogResult
import com.example.watchme.data.MovieCatalogRepository
import com.example.watchme.data.MovieHistoryRepository
import com.example.watchme.data.WatchlistRepository
import com.example.watchme.data.local.AppDatabase
import com.example.watchme.model.MovieInfo
import com.example.watchme.model.MovieMappers
import com.example.watchme.model.OmdbMovieResponse
import com.example.watchme.model.TmdbMovieSummary
import com.example.watchme.utils.loadMoviePoster
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MovieDetailsFragment : Fragment() {

    private lateinit var backBtn: Button
    private lateinit var contentScroll: ScrollView
    private lateinit var detailsProgress: ProgressBar
    private lateinit var posterIv: ImageView
    private lateinit var titleTv: TextView
    private lateinit var metaTv: TextView
    private lateinit var ratingTv: TextView
    private lateinit var genreTv: TextView
    private lateinit var watchlistToggleBtn: MaterialButton
    private lateinit var plotTitleTv: TextView
    private lateinit var plotTv: TextView
    private lateinit var detailsTitleTv: TextView
    private lateinit var detailsContainer: LinearLayout
    private lateinit var trailerTitleTv: TextView
    private lateinit var trailerCard: MaterialCardView
    private lateinit var trailerWebView: WebView
    private lateinit var castTitleTv: TextView
    private lateinit var castTv: TextView
    private lateinit var providersTitleTv: TextView
    private lateinit var providersTv: TextView
    private lateinit var similarTitleTv: TextView
    private lateinit var similarRv: RecyclerView

    private lateinit var watchlistRepository: WatchlistRepository
    private lateinit var catalogRepository: MovieCatalogRepository
    private var currentMovieInfo: MovieInfo? = null
    private var isInWatchlist: Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_movie_details, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val db = AppDatabase.getDatabase(requireContext())
        watchlistRepository = WatchlistRepository(db.watchlistDao())
        catalogRepository = MovieCatalogRepository(
            movieHistoryRepository = MovieHistoryRepository(db.movieHistoryDao()),
            aiConfigRepository = AiConfigRepository(requireContext())
        )

        backBtn = view.findViewById(R.id.back_btn)
        contentScroll = view.findViewById(R.id.content_scroll)
        detailsProgress = view.findViewById(R.id.details_progress)
        posterIv = view.findViewById(R.id.poster_iv)
        titleTv = view.findViewById(R.id.title_tv)
        metaTv = view.findViewById(R.id.meta_tv)
        ratingTv = view.findViewById(R.id.rating_tv)
        genreTv = view.findViewById(R.id.genre_tv)
        watchlistToggleBtn = view.findViewById(R.id.watchlist_toggle_btn)
        plotTitleTv = view.findViewById(R.id.plot_title_tv)
        plotTv = view.findViewById(R.id.plot_tv)
        detailsTitleTv = view.findViewById(R.id.details_title_tv)
        detailsContainer = view.findViewById(R.id.details_container)
        trailerTitleTv = view.findViewById(R.id.trailer_title_tv)
        trailerCard = view.findViewById(R.id.trailer_card)
        trailerWebView = view.findViewById(R.id.trailer_webview)
        castTitleTv = view.findViewById(R.id.cast_title_tv)
        castTv = view.findViewById(R.id.cast_tv)
        providersTitleTv = view.findViewById(R.id.providers_title_tv)
        providersTv = view.findViewById(R.id.providers_tv)
        similarTitleTv = view.findViewById(R.id.similar_title_tv)
        similarRv = view.findViewById(R.id.similar_rv)
        similarRv.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)

        backBtn.setOnClickListener { findNavController().popBackStack() }
        watchlistToggleBtn.setOnClickListener { toggleWatchlist() }

        val imdbId = arguments?.getString("imdbID").orEmpty()
        val tmdbId = arguments?.getInt("tmdbID", 0) ?: 0
        loadMovie(imdbId, tmdbId)
    }

    private fun loadMovie(imdbId: String, tmdbId: Int) {
        if (imdbId.isBlank() && tmdbId <= 0) {
            detailsProgress.visibility = View.GONE
            Toast.makeText(requireContext(), "Movie not found", Toast.LENGTH_SHORT).show()
            return
        }

        detailsProgress.visibility = View.VISIBLE
        contentScroll.visibility = View.GONE

        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                if (imdbId.isNotBlank()) {
                    val key = BuildConfig.OMDB_API_KEY.ifBlank { "6eadd55f" }
                    val movie = RetrofitClient.omdbApi.getMovieById(imdbId, key)
                    if (movie.Response.equals("True", ignoreCase = true)) {
                        val info = MovieMappers.fromOmdbDetail(movie).copy(
                            tmdbId = tmdbId.takeIf { it > 0 }
                        )
                        val saved = watchlistRepository.isInWatchlist(info.id, info.imdbId, info.tmdbId)
                        withContext(Dispatchers.Main) {
                            detailsProgress.visibility = View.GONE
                            currentMovieInfo = info
                            isInWatchlist = saved
                            showMovie(movie)
                            updateWatchlistButton()
                        }
                        loadExtras(info.tmdbId, info.imdbId)
                        return@launch
                    }
                }

                if (tmdbId > 0) {
                    when (val result = catalogRepository.getMovieDetails("tmdb:$tmdbId")) {
                        is CatalogResult.Success -> {
                            val info = result.data
                            val saved = watchlistRepository.isInWatchlist(info.id, info.imdbId, info.tmdbId)
                            withContext(Dispatchers.Main) {
                                detailsProgress.visibility = View.GONE
                                currentMovieInfo = info
                                isInWatchlist = saved
                                showMovieInfo(info)
                                updateWatchlistButton()
                            }
                            loadExtras(info.tmdbId, info.imdbId)
                            return@launch
                        }
                        is CatalogResult.Error -> {
                            withContext(Dispatchers.Main) {
                                detailsProgress.visibility = View.GONE
                                Toast.makeText(requireContext(), result.message, Toast.LENGTH_SHORT).show()
                            }
                            return@launch
                        }
                    }
                }

                withContext(Dispatchers.Main) {
                    detailsProgress.visibility = View.GONE
                    Toast.makeText(requireContext(), "Movie not found", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    detailsProgress.visibility = View.GONE
                    Toast.makeText(
                        requireContext(),
                        "Could not load movie details",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun toggleWatchlist() {
        val movie = currentMovieInfo ?: return
        watchlistToggleBtn.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            if (isInWatchlist) {
                watchlistRepository.removeFromWatchlist(movie.id)
                isInWatchlist = false
                withContext(Dispatchers.Main) {
                    watchlistToggleBtn.isEnabled = true
                    updateWatchlistButton()
                    Toast.makeText(requireContext(), getString(R.string.details_removed_watchlist), Toast.LENGTH_SHORT).show()
                }
            } else {
                val res = watchlistRepository.addToWatchlist(movie)
                isInWatchlist = res is AddWatchlistResult.Added || res is AddWatchlistResult.AlreadyExists
                withContext(Dispatchers.Main) {
                    watchlistToggleBtn.isEnabled = true
                    updateWatchlistButton()
                    Toast.makeText(requireContext(), getString(R.string.details_added_watchlist), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun updateWatchlistButton() {
        watchlistToggleBtn.text = if (isInWatchlist) {
            getString(R.string.details_in_watchlist)
        } else {
            getString(R.string.details_add_watchlist)
        }
    }

    private fun showMovie(movie: OmdbMovieResponse) {
        contentScroll.visibility = View.VISIBLE

        posterIv.loadMoviePoster(movie.Poster)

        titleTv.text = movie.Title.clean() ?: getString(R.string.details_unknown_title)

        val meta = listOfNotNull(
            movie.Year.clean(),
            movie.Type.clean()?.replaceFirstChar { it.uppercase() },
            movie.Rated.clean(),
            movie.Runtime.clean()
        ).joinToString("  •  ")
        metaTv.text = meta
        metaTv.visibility = if (meta.isEmpty()) View.GONE else View.VISIBLE

        val rating = movie.imdbRating.clean()
        val votes = movie.imdbVotes.clean()
        if (rating == null) {
            ratingTv.visibility = View.GONE
        } else {
            ratingTv.visibility = View.VISIBLE
            ratingTv.text = if (votes != null) {
                getString(R.string.details_imdb_rating_votes, rating, votes)
            } else {
                getString(R.string.details_imdb_rating, rating)
            }
        }

        val genre = movie.Genre.clean()
        genreTv.text = genre
        genreTv.visibility = if (genre == null) View.GONE else View.VISIBLE

        val plot = movie.Plot.clean()
        plotTv.text = plot
        val plotVisibility = if (plot == null) View.GONE else View.VISIBLE
        plotTitleTv.visibility = plotVisibility
        plotTv.visibility = plotVisibility

        detailsContainer.removeAllViews()
        addRow(getString(R.string.details_director), movie.Director)
        addRow(getString(R.string.details_writer), movie.Writer)
        addRow(getString(R.string.details_actors), movie.Actors)
        addRow(getString(R.string.details_released), movie.Released)
        addRow(getString(R.string.details_language), movie.Language)
        addRow(getString(R.string.details_country), movie.Country)
        addRow(getString(R.string.details_awards), movie.Awards)
        addRow(getString(R.string.details_seasons), movie.totalSeasons)
        addRow(getString(R.string.details_metascore), movie.Metascore)
        movie.Ratings.orEmpty().forEach { addRow(it.Source.orEmpty(), it.Value) }

        detailsTitleTv.visibility =
            if (detailsContainer.childCount > 0) View.VISIBLE else View.GONE
    }

    private fun showMovieInfo(info: MovieInfo) {
        contentScroll.visibility = View.VISIBLE

        posterIv.loadMoviePoster(info.posterUrl)
        titleTv.text = info.title

        val meta = listOfNotNull(
            info.releaseYear?.toString(),
            "Movie",
            info.runtimeMinutes?.let { "$it min" }
        ).joinToString("  •  ")
        metaTv.text = meta
        metaTv.visibility = if (meta.isEmpty()) View.GONE else View.VISIBLE

        if (info.rating != null) {
            ratingTv.visibility = View.VISIBLE
            ratingTv.text = "${info.ratingSource ?: "Rating"} ${info.formattedRating} / 10"
        } else {
            ratingTv.visibility = View.GONE
        }

        val genre = info.genres.joinToString(", ").takeIf { it.isNotBlank() }
        genreTv.text = genre
        genreTv.visibility = if (genre == null) View.GONE else View.VISIBLE

        val plot = info.overview.clean()
        plotTv.text = plot
        val plotVisibility = if (plot == null) View.GONE else View.VISIBLE
        plotTitleTv.visibility = plotVisibility
        plotTv.visibility = plotVisibility

        detailsContainer.removeAllViews()
        addRow(getString(R.string.details_released), info.releaseDate)
        addRow(getString(R.string.details_language), info.originalLanguage?.uppercase())
        detailsTitleTv.visibility =
            if (detailsContainer.childCount > 0) View.VISIBLE else View.GONE
    }

    private fun addRow(label: String, value: String?) {
        val text = value.clean() ?: return
        if (label.isBlank()) return
        val row = layoutInflater.inflate(R.layout.item_detail_row, detailsContainer, false)
        row.findViewById<TextView>(R.id.label_tv).text = label
        row.findViewById<TextView>(R.id.value_tv).text = text
        detailsContainer.addView(row)
    }

    private fun String?.clean(): String? =
        this?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", ignoreCase = true) }

    private suspend fun loadExtras(tmdbId: Int?, imdbId: String?) {
        val tmdbKey = BuildConfig.TMDB_API_KEY
        if (tmdbKey.isBlank()) return

        val resolvedTmdbId = tmdbId?.takeIf { it > 0 } ?: imdbId?.takeIf { it.isNotBlank() }?.let { id ->
            runCatching {
                RetrofitClient.tmdbApi.findByExternalId(id, tmdbKey).movieResults.firstOrNull()?.id
            }.getOrNull()
        } ?: return

        coroutineScope {
            val videosDeferred = async { runCatching { RetrofitClient.tmdbApi.getMovieVideos(resolvedTmdbId, tmdbKey) }.getOrNull() }
            val creditsDeferred = async { runCatching { RetrofitClient.tmdbApi.getMovieCredits(resolvedTmdbId, tmdbKey) }.getOrNull() }
            val providersDeferred = async { runCatching { RetrofitClient.tmdbApi.getWatchProviders(resolvedTmdbId, tmdbKey) }.getOrNull() }
            val similarDeferred = async { runCatching { RetrofitClient.tmdbApi.getSimilarMovies(resolvedTmdbId, tmdbKey) }.getOrNull() }

            val videos = videosDeferred.await()
            val credits = creditsDeferred.await()
            val providers = providersDeferred.await()
            val similar = similarDeferred.await()

            val trailerKey = videos?.results
                ?.filter { it.site.equals("YouTube", ignoreCase = true) && it.key.isNotBlank() }
                ?.sortedByDescending { it.type.equals("Trailer", ignoreCase = true) && it.official }
                ?.firstOrNull()
                ?.key

            val directors = credits?.crew
                ?.filter { it.job.equals("Director", ignoreCase = true) }
                ?.map { it.name }
                ?.distinct()
                ?.take(3)
                .orEmpty()
            val castList = credits?.cast
                ?.take(8)
                ?.map { member ->
                    if (!member.character.isNullOrBlank()) "${member.name} (${member.character})" else member.name
                }
                .orEmpty()
            val castText = buildString {
                if (directors.isNotEmpty()) append("Director: ${directors.joinToString(", ")}\n")
                if (castList.isNotEmpty()) append("Cast: ${castList.joinToString(", ")}")
            }.trim()

            val region = providers?.results?.get("US") ?: providers?.results?.values?.firstOrNull()
            val providersText = buildList {
                region?.flatrate?.takeIf { it.isNotEmpty() }?.let { list ->
                    add("Stream: ${list.joinToString(", ") { it.providerName }}")
                }
                region?.rent?.takeIf { it.isNotEmpty() }?.let { list ->
                    add("Rent: ${list.take(4).joinToString(", ") { it.providerName }}")
                }
                region?.buy?.takeIf { it.isNotEmpty() }?.let { list ->
                    add("Buy: ${list.take(4).joinToString(", ") { it.providerName }}")
                }
            }.joinToString("\n")

            val similarList = similar?.results?.take(10).orEmpty()

            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext

                if (!trailerKey.isNullOrBlank()) {
                    setupTrailerWebView(trailerKey)
                    trailerTitleTv.visibility = View.VISIBLE
                    trailerCard.visibility = View.VISIBLE
                }

                if (castText.isNotBlank()) {
                    castTv.text = castText
                    castTitleTv.visibility = View.VISIBLE
                    castTv.visibility = View.VISIBLE
                }

                if (providersText.isNotBlank()) {
                    providersTv.text = providersText
                    providersTitleTv.visibility = View.VISIBLE
                    providersTv.visibility = View.VISIBLE
                }

                if (similarList.isNotEmpty()) {
                    similarRv.adapter = SimilarMovieAdapter(similarList) { item ->
                        val args = Bundle().apply {
                            putInt("tmdbID", item.id)
                            putString("title", item.title)
                        }
                        findNavController().navigate(R.id.movieDetailsFragment, args)
                    }
                    similarTitleTv.visibility = View.VISIBLE
                    similarRv.visibility = View.VISIBLE
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupTrailerWebView(youtubeKey: String) {
        trailerWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        }
        trailerWebView.webChromeClient = WebChromeClient()
        trailerWebView.webViewClient = WebViewClient()
        val html = """
            <!DOCTYPE html>
            <html>
            <body style="margin:0;padding:0;background:#000;">
            <iframe width="100%" height="100%"
                src="https://www.youtube-nocookie.com/embed/$youtubeKey?rel=0&playsinline=1&enablejsapi=1"
                frameborder="0"
                allow="autoplay; encrypted-media; picture-in-picture"
                allowfullscreen>
            </iframe>
            </body>
            </html>
        """.trimIndent()
        trailerWebView.loadDataWithBaseURL("https://com.example.watchme", html, "text/html", "utf-8", null)
    }

    override fun onDestroyView() {
        if (::trailerWebView.isInitialized) {
            trailerWebView.stopLoading()
            trailerWebView.loadUrl("about:blank")
            trailerWebView.destroy()
        }
        super.onDestroyView()
    }

    private class SimilarMovieAdapter(
        private val items: List<TmdbMovieSummary>,
        private val onClick: (TmdbMovieSummary) -> Unit
    ) : RecyclerView.Adapter<SimilarMovieAdapter.VH>() {

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val posterIv: ImageView = view.findViewById(R.id.similar_poster_iv)
            val titleTv: TextView = view.findViewById(R.id.similar_title_tv)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_similar_movie, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.titleTv.text = item.title
            val posterUrl = item.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
            holder.posterIv.loadMoviePoster(posterUrl)
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
