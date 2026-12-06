package com.example.watchme.profile

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.example.watchme.R
import com.example.watchme.databinding.FragmentProfileBinding
import com.example.watchme.utils.loadProfilePhoto
import kotlinx.coroutines.launch

class ProfileFragment : Fragment() {

    private var _binding: FragmentProfileBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ProfileViewModel by viewModels()

    private val pickPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.selectNewPhoto(uri)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.avatarContainer.setOnClickListener { pickPhotoLauncher.launch("image/*") }
        binding.changePhotoBtn.setOnClickListener { pickPhotoLauncher.launch("image/*") }
        binding.removePhotoBtn.setOnClickListener { viewModel.removePhoto() }

        binding.watchlistSummaryRow.setOnClickListener {
            findNavController().navigate(R.id.watchlistFragment)
        }

        binding.saveProfileBtn.setOnClickListener {
            val name = binding.displayNameEdt.text?.toString().orEmpty()
            viewModel.saveProfile(name)
        }

        binding.profileLogoutBtn.setOnClickListener {
            viewModel.logout()
            val navOptions = NavOptions.Builder()
                .setPopUpTo(R.id.app_nav, true)
                .build()
            findNavController().navigate(R.id.login, null, navOptions)
        }

        observeState()
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    binding.profileProgress.isVisible = state.isLoading
                    binding.profileContent.isVisible = !state.isLoading

                    state.profile?.let { profile ->
                        binding.emailTv.text = profile.email
                        if (binding.displayNameEdt.text.isNullOrBlank() && !binding.displayNameEdt.hasFocus()) {
                            binding.displayNameEdt.setText(profile.displayName)
                        }
                    }

                    binding.profileAvatarIv.loadProfilePhoto(state.displayedPhotoSource)
                    binding.removePhotoBtn.isVisible = state.hasAnyPhoto
                    binding.watchlistCountTv.text = getString(R.string.watchlist_count, state.watchlistCount)

                    binding.saveProfileBtn.isEnabled = !state.isSaving
                    binding.saveProfileBtn.text = if (state.isSaving) {
                        getString(R.string.profile_saving)
                    } else {
                        getString(R.string.profile_save_btn)
                    }

                    state.message?.let { msg ->
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                        viewModel.consumeMessage()
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
