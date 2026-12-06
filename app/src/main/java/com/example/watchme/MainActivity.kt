package com.example.watchme

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import com.example.watchme.data.AuthRepository
import com.example.watchme.databinding.ActivityMainBinding
import com.google.android.material.snackbar.Snackbar

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val authRepository = AuthRepository()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.main.setPadding(systemBars.left, systemBars.top, systemBars.right, 0)
            insets
        }

        setupBottomNavigation()

        if (savedInstanceState == null && authRepository.isUserLoggedIn()) {
            val navHostFragment = supportFragmentManager
                .findFragmentById(R.id.fragmentContainerView2) as? NavHostFragment
            val navController = navHostFragment?.navController
            if (navController != null && navController.currentDestination?.id == R.id.login) {
                val navOptions = NavOptions.Builder()
                    .setPopUpTo(R.id.app_nav, true)
                    .build()
                navController.navigate(R.id.homePage, null, navOptions)
            }
        }
    }

    private fun setupBottomNavigation() {
        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.fragmentContainerView2) as? NavHostFragment
        val navController = navHostFragment?.navController ?: return

        // Sync navigation bar selection with current destination
        navController.addOnDestinationChangedListener { _, destination, _ ->
            when (destination.id) {
                R.id.homePage -> binding.bottomNavigation.menu.findItem(R.id.nav_home)?.isChecked = true
                R.id.assistantFragment -> binding.bottomNavigation.menu.findItem(R.id.nav_assistant)?.isChecked = true
                R.id.watchlistFragment -> binding.bottomNavigation.menu.findItem(R.id.nav_watchlist)?.isChecked = true
                R.id.profileFragment -> binding.bottomNavigation.menu.findItem(R.id.nav_profile)?.isChecked = true
                R.id.login, R.id.signup, R.id.forgetPassword -> {
                    // Deselect items when on auth screens
                    binding.bottomNavigation.menu.findItem(R.id.nav_home)?.isChecked = false
                    binding.bottomNavigation.menu.findItem(R.id.nav_assistant)?.isChecked = false
                    binding.bottomNavigation.menu.findItem(R.id.nav_watchlist)?.isChecked = false
                    binding.bottomNavigation.menu.findItem(R.id.nav_profile)?.isChecked = false
                    binding.bottomNavigation.menu.findItem(R.id.nav_logout)?.isChecked = false
                }
            }
        }

        binding.bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> navigateIfAuthenticated(navController, R.id.homePage)
                R.id.nav_assistant -> navigateIfAuthenticated(navController, R.id.assistantFragment)
                R.id.nav_watchlist -> navigateIfAuthenticated(navController, R.id.watchlistFragment)
                R.id.nav_profile -> navigateIfAuthenticated(navController, R.id.profileFragment)

                R.id.nav_logout -> {
                    val wasLoggedIn = authRepository.isUserLoggedIn()
                    if (wasLoggedIn) {
                        authRepository.logout()
                        Snackbar.make(
                            binding.bottomNavigation,
                            getString(R.string.msg_logged_out),
                            Snackbar.LENGTH_SHORT
                        )
                            .setAnchorView(binding.bottomNavigation)
                            .show()
                    }

                    // Return to login screen and clear backstack
                    if (navController.currentDestination?.id != R.id.login) {
                        val navOptions = NavOptions.Builder()
                            .setPopUpTo(R.id.app_nav, true)
                            .build()
                        navController.navigate(R.id.login, null, navOptions)
                    }

                    binding.bottomNavigation.menu.findItem(R.id.nav_home)?.isChecked = false
                    binding.bottomNavigation.menu.findItem(R.id.nav_assistant)?.isChecked = false
                    binding.bottomNavigation.menu.findItem(R.id.nav_watchlist)?.isChecked = false
                    binding.bottomNavigation.menu.findItem(R.id.nav_profile)?.isChecked = false
                    false // Keep logout unselected as an action
                }

                else -> false
            }
        }
    }

    private fun navigateIfAuthenticated(navController: NavController, destinationId: Int): Boolean {
        return if (authRepository.isUserLoggedIn()) {
            if (navController.currentDestination?.id != destinationId) {
                val navOptions = NavOptions.Builder()
                    .setLaunchSingleTop(true)
                    .build()
                navController.navigate(destinationId, null, navOptions)
            }
            true
        } else {
            Snackbar.make(
                binding.bottomNavigation,
                getString(R.string.msg_login_required),
                Snackbar.LENGTH_LONG
            )
                .setAnchorView(binding.bottomNavigation)
                .setAction("Log in") {
                    if (navController.currentDestination?.id != R.id.login) {
                        navController.navigate(R.id.login)
                    }
                }
                .show()
            false
        }
    }
}
