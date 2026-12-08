package com.example.watchme.watchlist

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.watchme.data.local.entity.WatchlistEntity
import com.example.watchme.databinding.ItemWatchlistMovieBinding
import com.example.watchme.utils.loadMoviePoster

class WatchlistAdapter(
    private val onMovieClick: (WatchlistEntity) -> Unit,
    private val onToggleWatched: (WatchlistEntity) -> Unit,
    private val onEditClick: (WatchlistEntity) -> Unit,
    private val onRemoveClick: (WatchlistEntity) -> Unit
) : ListAdapter<WatchlistEntity, WatchlistAdapter.ViewHolder>(DiffCallback) {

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
        val entry = getItem(position)
        val movie = entry.toMovieInfo()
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

            val userMetaParts = buildList {
                if (entry.isWatched) add("Watched")
                val collection = entry.collectionName.ifBlank { WatchlistViewModel.DEFAULT_COLLECTION }
                if (collection != WatchlistViewModel.DEFAULT_COLLECTION) add(collection)
                entry.userRating?.takeIf { it > 0f }?.let { add("My ★ ${"%.1f".format(it)}/5") }
                entry.userNotes?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
            userMetaTv.text = userMetaParts.joinToString("  •  ")
            userMetaTv.isVisible = userMetaParts.isNotEmpty()

            watchedBtn.setIconResource(
                if (entry.isWatched) android.R.drawable.checkbox_on_background
                else android.R.drawable.checkbox_off_background
            )

            root.setOnClickListener { onMovieClick(entry) }
            watchedBtn.setOnClickListener { onToggleWatched(entry) }
            editBtn.setOnClickListener { onEditClick(entry) }
            removeBtn.setOnClickListener { onRemoveClick(entry) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<WatchlistEntity>() {
        override fun areItemsTheSame(oldItem: WatchlistEntity, newItem: WatchlistEntity): Boolean =
            oldItem.movieId == newItem.movieId

        override fun areContentsTheSame(oldItem: WatchlistEntity, newItem: WatchlistEntity): Boolean =
            oldItem == newItem
    }
}
