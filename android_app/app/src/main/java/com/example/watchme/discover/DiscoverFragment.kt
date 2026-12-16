package com.example.watchme.discover

import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.watchme.R
import com.example.watchme.databinding.FragmentDiscoverBinding
import com.example.watchme.model.MovieInfo
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class DiscoverFragment : Fragment() {

    private var _binding: FragmentDiscoverBinding? = null
    private val binding get() = _binding!!

    private val viewModel: DiscoverViewModel by viewModels()
    private val adapter = DiscoverMovieAdapter { movie -> openMovieDetails(movie) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDiscoverBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.discoverRv.layoutManager = LinearLayoutManager(requireContext())
        binding.discoverRv.adapter = adapter

        binding.backBtn.setOnClickListener { findNavController().navigateUp() }
        binding.filterBtn.setOnClickListener { showFilterDialog() }
        binding.clearFiltersBtn.setOnClickListener { viewModel.clearFilters() }

        binding.categoryChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            when (checkedId) {
                R.id.chip_trending_today -> viewModel.selectCategory(DiscoverCategory.TRENDING_TODAY)
                R.id.chip_trending_week -> viewModel.selectCategory(DiscoverCategory.TRENDING_WEEK)
                R.id.chip_popular -> viewModel.selectCategory(DiscoverCategory.POPULAR)
                R.id.chip_top_rated -> viewModel.selectCategory(DiscoverCategory.TOP_RATED)
                R.id.chip_upcoming -> viewModel.selectCategory(DiscoverCategory.UPCOMING)
            }
        }

        observeState()
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    binding.discoverProgress.isVisible = state.isLoading
                    binding.discoverRv.isVisible = !state.isLoading && state.movies.isNotEmpty()
                    binding.discoverMessage.isVisible = !state.isLoading && state.errorMessage != null
                    binding.discoverMessage.text = state.errorMessage.orEmpty()

                    val isFiltered = state.category == DiscoverCategory.CUSTOM_DISCOVER
                    binding.activeFiltersBar.isVisible = isFiltered
                    if (isFiltered) {
                        binding.activeFiltersTv.text = buildFilterSummary(state.filters)
                    }

                    adapter.submitList(state.movies)
                }
            }
        }
    }

    private fun buildFilterSummary(filters: DiscoverFilterState): String {
        val parts = mutableListOf<String>()
        if (filters.selectedGenres.isNotEmpty()) {
            parts.add("Genres: ${filters.selectedGenres.joinToString(", ")}")
        }
        filters.releaseYear?.let { parts.add("Year: $it") }
        filters.language?.takeIf { it.isNotBlank() }?.let { parts.add("Lang: $it") }
        filters.minRating?.let { parts.add("Rating: $it+") }
        return if (parts.isEmpty()) "Custom Discover" else parts.joinToString(" • ")
    }

    private fun showFilterDialog() {
        val state = viewModel.uiState.value
        val current = state.filters
        val context = requireContext()
        val dp = (16 * resources.displayMetrics.density).toInt()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp, dp / 2, dp, dp / 2)
        }

        // Genres
        val genresLabel = TextView(context).apply {
            text = "Genres"
            textSize = 14f
        }
        container.addView(genresLabel)

        val genreChipGroup = ChipGroup(context).apply {
            isSingleSelection = false
        }
        val genreList = state.availableGenres.ifEmpty {
            listOf("Action", "Adventure", "Animation", "Comedy", "Crime", "Drama", "Fantasy", "Horror", "Mystery", "Romance", "Sci-Fi", "Thriller")
        }
        genreList.forEach { genre ->
            val chip = Chip(context).apply {
                text = genre
                isCheckable = true
                isChecked = genre in current.selectedGenres
            }
            genreChipGroup.addView(chip)
        }
        container.addView(genreChipGroup)

        // Release Year
        val yearLabel = TextView(context).apply {
            text = "Release Year (e.g. 2024)"
            textSize = 14f
            setPadding(0, dp / 2, 0, 0)
        }
        container.addView(yearLabel)

        val yearInput = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "Any year"
            setText(current.releaseYear?.toString().orEmpty())
        }
        container.addView(yearInput)

        // Language
        val langLabel = TextView(context).apply {
            text = "Original Language"
            textSize = 14f
            setPadding(0, dp / 2, 0, 0)
        }
        container.addView(langLabel)

        val languages = listOf(
            "Any" to null,
            "English (en)" to "en",
            "Spanish (es)" to "es",
            "French (fr)" to "fr",
            "Japanese (ja)" to "ja",
            "Korean (ko)" to "ko",
            "Arabic (ar)" to "ar",
            "Hindi (hi)" to "hi"
        )
        val langSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, languages.map { it.first })
            val idx = languages.indexOfFirst { it.second == current.language }.coerceAtLeast(0)
            setSelection(idx)
        }
        container.addView(langSpinner)

        // Minimum Rating
        val ratingLabel = TextView(context).apply {
            text = "Minimum Rating"
            textSize = 14f
            setPadding(0, dp / 2, 0, 0)
        }
        container.addView(ratingLabel)

        val ratings = listOf(
            "Any" to null,
            "6.0+" to 6.0,
            "7.0+" to 7.0,
            "8.0+" to 8.0
        )
        val ratingSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, ratings.map { it.first })
            val idx = ratings.indexOfFirst { it.second == current.minRating }.coerceAtLeast(0)
            setSelection(idx)
        }
        container.addView(ratingSpinner)

        // Sort By
        val sortLabel = TextView(context).apply {
            text = "Sort By"
            textSize = 14f
            setPadding(0, dp / 2, 0, 0)
        }
        container.addView(sortLabel)

        val sortOptions = listOf(
            "Most Popular" to "popularity.desc",
            "Highest Rated" to "vote_average.desc",
            "Newest Releases" to "primary_release_date.desc"
        )
        val sortSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, sortOptions.map { it.first })
            val idx = sortOptions.indexOfFirst { it.second == current.sortBy }.coerceAtLeast(0)
            setSelection(idx)
        }
        container.addView(sortSpinner)

        val scrollView = ScrollView(context).apply {
            addView(container)
        }

        MaterialAlertDialogBuilder(context)
            .setTitle("Advanced Search & Filters")
            .setView(scrollView)
            .setPositiveButton("Apply") { _, _ ->
                val selectedGenres = mutableSetOf<String>()
                for (i in 0 until genreChipGroup.childCount) {
                    val chip = genreChipGroup.getChildAt(i) as? Chip
                    if (chip?.isChecked == true) {
                        selectedGenres.add(chip.text.toString())
                    }
                }
                val year = yearInput.text.toString().trim().toIntOrNull()
                val language = languages[langSpinner.selectedItemPosition].second
                val minRating = ratings[ratingSpinner.selectedItemPosition].second
                val sortBy = sortOptions[sortSpinner.selectedItemPosition].second

                viewModel.applyFilters(
                    DiscoverFilterState(
                        selectedGenres = selectedGenres,
                        releaseYear = year,
                        language = language,
                        minRating = minRating,
                        sortBy = sortBy
                    )
                )
            }
            .setNeutralButton("Reset") { _, _ ->
                viewModel.clearFilters()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openMovieDetails(movie: MovieInfo) {
        val args = bundleOf(
            "tmdbID" to (movie.tmdbId ?: 0),
            "imdbID" to movie.imdbId.orEmpty(),
            "title" to movie.title
        )
        findNavController().navigate(R.id.action_discoverFragment_to_movieDetailsFragment, args)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
