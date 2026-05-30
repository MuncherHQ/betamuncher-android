package com.betamuncher.app.data.remote

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class CookieStore(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "cookie_store",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    fun saveCookies(cookies: String) {
        prefs.edit().putString(KEY_COOKIES, cookies).commit()
    }

    fun getCookies(): String? = prefs.getString(KEY_COOKIES, null)

    fun hasCookies(): Boolean = getCookies() != null

    fun clear() {
        prefs.edit().clear().commit()
    }

    companion object {
        private const val KEY_COOKIES = "play_cookies"
    }
}
