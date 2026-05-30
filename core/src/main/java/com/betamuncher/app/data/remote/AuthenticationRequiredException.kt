package com.betamuncher.app.data.remote

/**
 * Thrown when Google Play rejects the stored session (redirect or sign-in page).
 */
class AuthenticationRequiredException : Exception("Google sign-in required")
