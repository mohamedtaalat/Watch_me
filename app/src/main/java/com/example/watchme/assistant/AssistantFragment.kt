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
import com.example.watchme.databinding.FragmentAssistantBinding
import com.example.watchme.model.MovieInfo
import com.google.android.material.chip.Chip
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
            onOpenSettings = { /* no-op: settings UI removed */ }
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

                    // Status subtitle: show nothing — no technical API config details to end users
                    binding.assistantStatusTv.text = ""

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

    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(binding.root.windowToken, 0)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
