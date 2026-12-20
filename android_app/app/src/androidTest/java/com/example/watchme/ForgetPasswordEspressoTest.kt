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
class ForgetPasswordEspressoTest {

    @get:Rule
    val activityRule = ActivityScenarioRule(MainActivity::class.java)

    @Test
    fun clickingForgotPassword_navigatesToForgetPasswordScreen() {
        onView(withId(R.id.forget_password_tv)).perform(click())
        onView(withId(R.id.email_edt)).check(matches(isDisplayed()))
        onView(withId(R.id.reset_btn)).check(matches(isDisplayed()))
        onView(withId(R.id.back_to_login_tv)).check(matches(isDisplayed()))
    }

    @Test
    fun forgetPasswordScreen_typingEmailAndReturningToLogin() {
        onView(withId(R.id.forget_password_tv)).perform(click())

        onView(withId(R.id.email_edt))
            .perform(typeText("reset@example.com"), closeSoftKeyboard())
            .check(matches(withText("reset@example.com")))

        onView(withId(R.id.back_to_login_tv)).perform(click())
        onView(withId(R.id.login_btn)).check(matches(isDisplayed()))
    }
}
