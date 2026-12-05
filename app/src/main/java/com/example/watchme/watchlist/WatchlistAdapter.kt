package com.example.watchme.watchlist

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.watchme.databinding.ItemWatchlistMovieBinding
import com.example.watchme.model.MovieInfo
import com.example.watchme.utils.loadMoviePoster

class WatchlistAdapter(
    private val onMovieClick: (MovieInfo) -> Unit,
    private val onRemoveClick: (MovieInfo) -> Unit
) : ListAdapter<MovieInfo, WatchlistAdapter.ViewHolder>(DiffCallback) {

    class ViewHolder(val binding: ItemWatchlistMovieBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemWatchlistMovieBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val movie = getItem(position)
        with(holder.binding) {
            posterIv.loadMoviePoster(movie.posterUrl)
            titleTv.text = movie.title
            metaTv.text = listOfNotNull(
                movie.rating?.let { "★ ${movie.formattedRating}" },
                movie.runtimeMinutes?.let { "$it min" },
                movie.releaseYear?.toString()
            ).joinToString("  •  ")

            val genres = movie.genres.joinToString(", ")
            genreTv.text = genres
            genreTv.isVisible = genres.isNotBlank()

            root.setOnClickListener { onMovieClick(movie) }
            removeBtn.setOnClickListener { onRemoveClick(movie) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<MovieInfo>() {
        override fun areItemsTheSame(oldItem: MovieInfo, newItem: MovieInfo): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: MovieInfo, newItem: MovieInfo): Boolean =
            oldItem == newItem
    }
}
