package com.example.watchme.watchlist

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.watchme.R
import com.example.watchme.databinding.FragmentWatchlistBinding
import com.example.watchme.model.MovieInfo
import kotlinx.coroutines.launch

class WatchlistFragment : Fragment() {

    private var _binding: FragmentWatchlistBinding? = null
    private val binding get() = _binding!!

    private val viewModel: WatchlistViewModel by viewModels()

    private val adapter = WatchlistAdapter(
        onMovieClick = { movie -> openMovieDetails(movie) },
        onRemoveClick = { movie -> viewModel.removeMovie(movie) }
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentWatchlistBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.watchlistRv.layoutManager = LinearLayoutManager(requireContext())
        binding.watchlistRv.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.watchlist.collect { items ->
                    adapter.submitList(items)
                    binding.watchlistRv.isVisible = items.isNotEmpty()
                    binding.watchlistEmptyTv.isVisible = items.isEmpty()
                    binding.watchlistCountTv.text = getString(R.string.watchlist_count, items.size)
                }
            }
        }
    }

    private fun openMovieDetails(movie: MovieInfo) {
        val args = Bundle().apply {
            putString("imdbID", movie.imdbId ?: "")
            putInt("tmdbID", movie.tmdbId ?: 0)
            putString("title", movie.title)
        }
        findNavController().navigate(R.id.action_watchlistFragment_to_movieDetailsFragment, args)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
