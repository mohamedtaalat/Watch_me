package com.example.watchme

import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AuthNavigationEspressoTest {

    @get:Rule
    val activityRule = ActivityScenarioRule(MainActivity::class.java)

    @Test
    fun loginScreen_displaysEmailPasswordAndButtons() {
        onView(withId(R.id.email_edt)).check(matches(isDisplayed()))
        onView(withId(R.id.password_edt)).check(matches(isDisplayed()))
        onView(withId(R.id.login_btn)).check(matches(isDisplayed()))
        onView(withId(R.id.signup_btn)).check(matches(isDisplayed()))
    }

    @Test
    fun typingEmailAndPassword_updatesInputFields() {
        onView(withId(R.id.email_edt))
            .perform(typeText("user@example.com"), closeSoftKeyboard())
            .check(matches(withText("user@example.com")))

        onView(withId(R.id.password_edt))
            .perform(typeText("secret123"), closeSoftKeyboard())
            .check(matches(withText("secret123")))
    }

    @Test
    fun clickingSignupButton_navigatesToSignupScreen() {
        onView(withId(R.id.signup_btn)).perform(click())
        onView(withId(R.id.ssignup_btn)).check(matches(isDisplayed()))
        onView(withId(R.id.slogin_btn)).check(matches(isDisplayed()))
    }
}
