package com.example.watchme.watchlist

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RatingBar
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.watchme.R
import com.example.watchme.data.local.entity.WatchlistEntity
import com.example.watchme.databinding.FragmentWatchlistBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class WatchlistFragment : Fragment() {

    private var _binding: FragmentWatchlistBinding? = null
    private val binding get() = _binding!!

    private val viewModel: WatchlistViewModel by viewModels()

    private val adapter = WatchlistAdapter(
        onMovieClick = { entry -> openMovieDetails(entry) },
        onToggleWatched = { entry -> viewModel.toggleWatched(entry.movieId, !entry.isWatched) },
        onEditClick = { entry -> showEditDialog(entry) },
        onRemoveClick = { entry -> viewModel.removeMovie(entry.movieId) }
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

        binding.statusChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            val filter = when (checkedIds.firstOrNull()) {
                R.id.chip_to_watch -> WatchStatusFilter.TO_WATCH
                R.id.chip_watched -> WatchStatusFilter.WATCHED
                else -> WatchStatusFilter.ALL
            }
            viewModel.setStatusFilter(filter)
        }

        binding.collectionFilterBtn.setOnClickListener {
            showCollectionPicker()
        }

        binding.sortBtn.setOnClickListener {
            showSortPicker()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.watchlist.collect { items ->
                        adapter.submitList(items)
                        binding.watchlistRv.isVisible = items.isNotEmpty()
                        binding.watchlistEmptyTv.isVisible = items.isEmpty()
                        binding.watchlistCountTv.text = getString(R.string.watchlist_count, items.size)
                    }
                }
                launch {
                    viewModel.selectedCollection.collect { selected ->
                        binding.collectionFilterBtn.text = if (selected == WatchlistViewModel.ALL_COLLECTIONS) {
                            getString(R.string.watchlist_collection_all)
                        } else {
                            "Collection: $selected"
                        }
                    }
                }
            }
        }
    }

    private fun showCollectionPicker() {
        val options = viewModel.collections.value.toTypedArray()
        val currentIdx = options.indexOf(viewModel.selectedCollection.value).coerceAtLeast(0)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Filter by Collection")
            .setSingleChoiceItems(options, currentIdx) { dialog, which ->
                viewModel.setCollectionFilter(options[which])
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSortPicker() {
        val options = arrayOf("Recently Added", "Title (A-Z)", "Highest Rated", "Release Year")
        val sorts = WatchlistSort.entries.toTypedArray()
        val currentIdx = sorts.indexOf(viewModel.sortOption.value).coerceAtLeast(0)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Sort Watchlist")
            .setSingleChoiceItems(options, currentIdx) { dialog, which ->
                viewModel.setSortOption(sorts[which])
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showEditDialog(entry: WatchlistEntity) {
        val context = requireContext()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
        }

        val ratingLabel = TextView(context).apply { text = "Your Rating (0–5 stars)" }
        val ratingBar = RatingBar(context, null, android.R.attr.ratingBarStyle).apply {
            numStars = 5
            stepSize = 0.5f
            rating = entry.userRating ?: 0f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val collectionLabel = TextView(context).apply {
            text = "Collection"
            setPadding(0, 16, 0, 4)
        }
        val collectionEt = EditText(context).apply {
            hint = "e.g. Watchlist, Weekend Watch, Favorites"
            setText(entry.collectionName.ifBlank { WatchlistViewModel.DEFAULT_COLLECTION })
        }

        val notesLabel = TextView(context).apply {
            text = "Personal Notes"
            setPadding(0, 16, 0, 4)
        }
        val notesEt = EditText(context).apply {
            hint = "Write your thoughts..."
            setText(entry.userNotes.orEmpty())
            minLines = 2
        }

        container.addView(ratingLabel)
        container.addView(ratingBar)
        container.addView(collectionLabel)
        container.addView(collectionEt)
        container.addView(notesLabel)
        container.addView(notesEt)

        MaterialAlertDialogBuilder(context)
            .setTitle(entry.title)
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val newRating = ratingBar.rating.takeIf { it > 0f }
                viewModel.updateRatingAndNotes(entry.movieId, newRating, notesEt.text.toString())
                viewModel.moveToCollection(entry.movieId, collectionEt.text.toString())
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openMovieDetails(entry: WatchlistEntity) {
        val args = Bundle().apply {
            putString("imdbID", entry.imdbId ?: "")
            putInt("tmdbID", entry.tmdbId ?: 0)
            putString("title", entry.title)
        }
        findNavController().navigate(R.id.action_watchlistFragment_to_movieDetailsFragment, args)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
