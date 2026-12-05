package com.example.watchme.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import com.example.watchme.utils.loadMoviePoster
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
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
}
