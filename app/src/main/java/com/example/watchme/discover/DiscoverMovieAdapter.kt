package com.example.watchme.discover

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.watchme.databinding.ItemMovieResultBinding
import com.example.watchme.model.MovieInfo
import com.example.watchme.utils.loadMoviePoster

class DiscoverMovieAdapter(
    private val onMovieClick: (MovieInfo) -> Unit
) : ListAdapter<MovieInfo, DiscoverMovieAdapter.MovieViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MovieViewHolder {
        val binding = ItemMovieResultBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return MovieViewHolder(binding)
    }

    override fun onBindViewHolder(holder: MovieViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class MovieViewHolder(
        private val binding: ItemMovieResultBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(movie: MovieInfo) {
            binding.titleTv.text = movie.title
            val yearText = movie.releaseYear?.toString().orEmpty()
            val ratingText = movie.rating?.let { String.format("%.1f ★", it) }.orEmpty()
            val genreText = movie.genres.take(2).joinToString(", ")
            binding.metaTv.text = listOf(yearText, ratingText, genreText)
                .filter { it.isNotBlank() }
                .joinToString(" • ")

            binding.posterIv.loadMoviePoster(movie.posterUrl)
            binding.root.setOnClickListener { onMovieClick(movie) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<MovieInfo>() {
        override fun areItemsTheSame(oldItem: MovieInfo, newItem: MovieInfo): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: MovieInfo, newItem: MovieInfo): Boolean =
            oldItem == newItem
    }
}
