package com.example.watchme.assistant

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.watchme.R
import com.example.watchme.data.LlmProviderType
import com.example.watchme.data.UserPreferences
import com.example.watchme.databinding.DialogAiSettingsBinding
import com.example.watchme.databinding.FragmentAssistantBinding
import com.example.watchme.model.MovieInfo
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class AssistantFragment : Fragment() {

    private var _binding: FragmentAssistantBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AssistantViewModel by viewModels()

    private val chatAdapter by lazy {
        ChatMessageAdapter(
            onViewDetails = { movie -> openMovieDetails(movie) },
            onToggleWatchlist = { movie -> viewModel.toggleWatchlist(movie) },
            onRetry = { msg -> viewModel.retryMessage(msg) },
            onOpenSettings = { showSettingsDialog() }
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAssistantBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.chatRv.layoutManager = LinearLayoutManager(requireContext()).apply {
            stackFromEnd = false
        }
        binding.chatRv.adapter = chatAdapter

        setupSuggestionChips()

        binding.sendBtn.setOnClickListener { sendPrompt() }
        binding.promptEdt.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendPrompt()
                true
            } else {
                false
            }
        }

        binding.settingsBtn.setOnClickListener { showSettingsDialog() }
        binding.configureBtn.setOnClickListener { showSettingsDialog() }
        binding.clearBtn.setOnClickListener { viewModel.clearChat() }

        observeState()
    }

    private fun setupSuggestionChips() {
        val prompts = listOf(
            "I want a movie to watch tonight. Something like Interstellar, but shorter than two hours, with a high rating.",
            "Find me five action movies with ratings above 7.5.",
            "Find me five action movies and save the best two to my watchlist.",
            "What movies are similar to Inception?",
            "Show me movies in my watchlist that are shorter than 100 minutes.",
            "Where can I watch Interstellar?"
        )
        val labels = listOf(
            "Like Interstellar (<2h)",
            "5 Action (>7.5)",
            "Save best 2 Action",
            "Similar to Inception",
            "Watchlist <100 min",
            "Where to watch Interstellar"
        )

        binding.suggestionChips.removeAllViews()
        labels.forEachIndexed { idx, label ->
            val chip = Chip(requireContext()).apply {
                text = label
                isClickable = true
                setOnClickListener {
                    binding.promptEdt.setText(prompts[idx])
                    binding.promptEdt.setSelection(prompts[idx].length)
                    sendPrompt()
                }
            }
            binding.suggestionChips.addView(chip)
        }
    }

    private fun sendPrompt() {
        val prompt = binding.promptEdt.text?.toString().orEmpty().trim()
        if (prompt.isEmpty()) return
        binding.promptEdt.setText("")
        hideKeyboard()
        viewModel.sendMessage(prompt)
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    chatAdapter.submitList(state.messages) {
                        if (state.messages.isNotEmpty()) {
                            _binding?.chatRv?.smoothScrollToPosition(state.messages.size - 1)
                        }
                    }

                    binding.progressCard.isVisible = state.isLoading
                    binding.progressStatusTv.text = state.progressText
                    binding.sendBtn.isEnabled = !state.isLoading

                    val llmReady = state.aiConfig.isLlmConfigured
                    val tmdbReady = state.aiConfig.isTmdbDirectConfigured || state.aiConfig.isBackendProxyAvailable
                    binding.setupBanner.isVisible = !llmReady
                    binding.assistantStatusTv.text = when {
                        !llmReady -> "Setup required • Tap Settings"
                        !tmdbReady -> "${state.aiConfig.providerType.displayName} • OMDb only (add TMDB key for discover)"
                        else -> "${state.aiConfig.providerType.displayName} • ${state.aiConfig.modelName}"
                    }

                    state.toastMessage?.let { msg ->
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                        viewModel.consumeToast()
                    }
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
        findNavController().navigate(R.id.action_assistantFragment_to_movieDetailsFragment, args)
    }

    private fun showSettingsDialog() {
        val dialogBinding = DialogAiSettingsBinding.inflate(layoutInflater)
        val state = viewModel.uiState.value
        val prefs = state.userPreferences
        val cfg = state.aiConfig

        dialogBinding.prefGenresEdt.setText(prefs.preferredGenres.joinToString(", "))
        dialogBinding.prefMinRatingEdt.setText(prefs.minHighRatingThreshold.toString())
        dialogBinding.prefRegionEdt.setText(prefs.region)
        dialogBinding.prefRecCountEdt.setText(prefs.defaultRecommendationCount.toString())
        dialogBinding.prefLanguageEdt.setText(prefs.preferredLanguage)

        when (cfg.providerType) {
            LlmProviderType.BACKEND_PROXY -> dialogBinding.radioBackendProxy.isChecked = true
            LlmProviderType.GEMINI_DIRECT -> dialogBinding.radioGeminiDirect.isChecked = true
            LlmProviderType.OPENAI_COMPATIBLE -> dialogBinding.radioOpenaiDirect.isChecked = true
        }

        dialogBinding.cfgProxyUrlEdt.setText(cfg.proxyBaseUrl)
        dialogBinding.cfgModelEdt.setText(cfg.modelName)
        dialogBinding.cfgOpenaiUrlEdt.setText(cfg.openAiBaseUrl)
        dialogBinding.cfgApiKeyEdt.setText(cfg.directApiKey)
        dialogBinding.cfgTmdbKeyEdt.setText(cfg.tmdbApiKey)

        fun updateFieldVisibility() {
            val selected = when (dialogBinding.providerRadioGroup.checkedRadioButtonId) {
                R.id.radio_gemini_direct -> LlmProviderType.GEMINI_DIRECT
                R.id.radio_openai_direct -> LlmProviderType.OPENAI_COMPATIBLE
                else -> LlmProviderType.BACKEND_PROXY
            }
            dialogBinding.cfgOpenaiUrlLayout.isVisible = selected == LlmProviderType.OPENAI_COMPATIBLE
            dialogBinding.cfgApiKeyLayout.isVisible = selected != LlmProviderType.BACKEND_PROXY
        }
        updateFieldVisibility()
        dialogBinding.providerRadioGroup.setOnCheckedChangeListener { _, checkedId ->
            val selected = when (checkedId) {
                R.id.radio_gemini_direct -> LlmProviderType.GEMINI_DIRECT
                R.id.radio_openai_direct -> LlmProviderType.OPENAI_COMPATIBLE
                else -> LlmProviderType.BACKEND_PROXY
            }
            if (dialogBinding.cfgModelEdt.text.isNullOrBlank()) {
                dialogBinding.cfgModelEdt.setText(selected.defaultModel)
            }
            updateFieldVisibility()
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.assistant_settings))
            .setView(dialogBinding.root)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val genres = dialogBinding.prefGenresEdt.text?.toString().orEmpty()
                    .split(",").mapNotNull { it.trim().takeIf(String::isNotEmpty) }
                val minRating = dialogBinding.prefMinRatingEdt.text?.toString()?.toDoubleOrNull() ?: 7.5
                val region = dialogBinding.prefRegionEdt.text?.toString().orEmpty().ifBlank { "US" }
                val recCount = dialogBinding.prefRecCountEdt.text?.toString()?.toIntOrNull() ?: 3
                val language = dialogBinding.prefLanguageEdt.text?.toString().orEmpty().ifBlank { "en" }

                val provider = when (dialogBinding.providerRadioGroup.checkedRadioButtonId) {
                    R.id.radio_gemini_direct -> LlmProviderType.GEMINI_DIRECT
                    R.id.radio_openai_direct -> LlmProviderType.OPENAI_COMPATIBLE
                    else -> LlmProviderType.BACKEND_PROXY
                }

                viewModel.saveSettings(
                    preferences = UserPreferences(
                        preferredGenres = genres,
                        minHighRatingThreshold = minRating,
                        maxRuntimeMinutes = prefs.maxRuntimeMinutes,
                        preferredLanguage = language,
                        region = region,
                        defaultRecommendationCount = recCount
                    ),
                    providerType = provider,
                    proxyBaseUrl = dialogBinding.cfgProxyUrlEdt.text?.toString().orEmpty(),
                    modelName = dialogBinding.cfgModelEdt.text?.toString().orEmpty()
                        .ifBlank { provider.defaultModel },
                    openAiBaseUrl = dialogBinding.cfgOpenaiUrlEdt.text?.toString().orEmpty(),
                    directApiKey = dialogBinding.cfgApiKeyEdt.text?.toString().orEmpty(),
                    tmdbApiKey = dialogBinding.cfgTmdbKeyEdt.text?.toString().orEmpty()
                )
            }
            .show()
    }

    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(binding.root.windowToken, 0)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
