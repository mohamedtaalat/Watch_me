package com.example.watchme.accessusers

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
import androidx.navigation.fragment.findNavController
import com.example.watchme.R
import com.example.watchme.databinding.FragmentSignupBinding
import com.example.watchme.model.AuthResult
import com.example.watchme.utils.loadProfilePhoto
import com.example.watchme.viewmodel.AuthViewModel
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class Signup : Fragment() {

    private var _binding: FragmentSignupBinding? = null
    private val binding get() = _binding!!
    private val viewModel: AuthViewModel by viewModels()

    private var selectedPhotoUri: Uri? = null

    private val pickPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedPhotoUri = uri
            renderSelectedPhoto()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSignupBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        renderSelectedPhoto()

        binding.avatarPickerContainer.setOnClickListener { pickPhotoLauncher.launch("image/*") }
        binding.pickPhotoBtn.setOnClickListener { pickPhotoLauncher.launch("image/*") }
        binding.removePhotoBtn.setOnClickListener {
            selectedPhotoUri = null
            renderSelectedPhoto()
        }

        binding.sloginBtn.setOnClickListener { loginButtonClicked() }
        binding.ssignupBtn.setOnClickListener { signupButtonClicked() }

        observeAuthState()
    }

    private fun renderSelectedPhoto() {
        binding.signupAvatarIv.loadProfilePhoto(selectedPhotoUri?.toString())
        binding.removePhotoBtn.isVisible = selectedPhotoUri != null
    }

    private fun loginButtonClicked() {
        findNavController().navigate(R.id.action_signup_to_login)
    }

    private fun signupButtonClicked() {
        val email = binding.emailEdt.text.toString().trim()
        val password = binding.passwordEdt.text.toString()

        if (email.isEmpty()) {
            binding.emailEdt.error = "Enter email"
        }
        if (password.isEmpty()) {
            binding.passwordEdt.error = "Enter password"
        }
        if (password.isNotEmpty() && email.isNotEmpty()) {
            viewModel.signup(
                email = email,
                password = password,
                context = requireContext(),
                photoUri = selectedPhotoUri
            )
        }
    }

    private fun observeAuthState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.authState.collect { result ->
                    when (result) {
                        is AuthResult.Loading -> {
                            binding.ssignupBtn.isEnabled = false
                            binding.ssignupBtn.text = "Signing up..."
                        }

                        is AuthResult.Success -> {
                            binding.ssignupBtn.isEnabled = true
                            binding.ssignupBtn.text = "Sign up"
                            viewModel.resetAuthState()
                            Toast.makeText(requireContext(), "Sign up Successful", Toast.LENGTH_SHORT).show()
                            findNavController().navigate(R.id.action_signup_to_login)
                        }

                        is AuthResult.Error -> {
                            binding.ssignupBtn.isEnabled = true
                            binding.ssignupBtn.text = "Sign up"
                            Snackbar.make(binding.ssignupBtn, result.message, Snackbar.LENGTH_SHORT).show()
                            viewModel.resetAuthState()
                        }

                        null -> Unit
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
