package com.example.watchme

import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SplashScreenEspressoTest {

    @get:Rule
    val activityRule = ActivityScenarioRule(SplashScreen::class.java)

    @Test
    fun splashScreen_displaysLogoAndTitle() {
        onView(withId(R.id.logo_container)).check(matches(isDisplayed()))
        onView(withId(R.id.app_title)).check(matches(isDisplayed()))
    }

    @Test
    fun splashScreen_displaysTaglineAndProgress() {
        onView(withId(R.id.app_tagline)).check(matches(isDisplayed()))
        onView(withId(R.id.splash_progress)).check(matches(isDisplayed()))
    }
}
