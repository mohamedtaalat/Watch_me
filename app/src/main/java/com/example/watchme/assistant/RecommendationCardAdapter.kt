package com.example.watchme.assistant

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.watchme.R
import com.example.watchme.agent.model.RecommendedMovie
import com.example.watchme.databinding.ItemRecommendationCardBinding
import com.example.watchme.model.MovieInfo
import com.example.watchme.utils.loadMoviePoster

class RecommendationCardAdapter(
    private val onViewDetails: (MovieInfo) -> Unit,
    private val onToggleWatchlist: (MovieInfo) -> Unit
) : ListAdapter<RecommendedMovie, RecommendationCardAdapter.ViewHolder>(DiffCallback) {

    class ViewHolder(val binding: ItemRecommendationCardBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemRecommendationCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val rec = getItem(position)
        val movie = rec.movie
        val context = holder.binding.root.context

        with(holder.binding) {
            recPosterIv.loadMoviePoster(movie.posterUrl)
            recTitleTv.text = movie.title

            val metaParts = listOfNotNull(
                movie.rating?.let { "★ ${movie.formattedRating}" },
                movie.runtimeMinutes?.let { "$it min" } ?: "Runtime N/A",
                movie.releaseYear?.toString()
            )
            recMetaTv.text = metaParts.joinToString("  •  ")

            val genresText = movie.genres.joinToString(", ")
            recGenresTv.text = genresText
            recGenresTv.isVisible = genresText.isNotBlank()

            val overviewText = movie.overview.orEmpty()
            recOverviewTv.text = overviewText
            recOverviewTv.isVisible = overviewText.isNotBlank()

            recReasonTv.text = rec.reason

            recDetailsBtn.setOnClickListener { onViewDetails(movie) }
            recWatchlistBtn.text = if (rec.isInWatchlist) {
                context.getString(R.string.details_in_watchlist)
            } else {
                context.getString(R.string.details_add_watchlist)
            }
            recWatchlistBtn.setOnClickListener { onToggleWatchlist(movie) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<RecommendedMovie>() {
        override fun areItemsTheSame(oldItem: RecommendedMovie, newItem: RecommendedMovie): Boolean =
            oldItem.movie.id == newItem.movie.id

        override fun areContentsTheSame(oldItem: RecommendedMovie, newItem: RecommendedMovie): Boolean =
            oldItem == newItem
    }
}
