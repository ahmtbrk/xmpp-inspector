package io.github.ahmtbrk.xmppinspector.internal

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build

/**
 * Keeps the on/off choice across app restarts.
 * Until the app makes a choice, the default comes from the manifest meta-data [ENABLED_BY_DEFAULT_KEY].
 */
internal object XmppInspectorSettings {

    const val ENABLED_BY_DEFAULT_KEY = "io.github.ahmtbrk.xmppinspector.ENABLED_BY_DEFAULT"

    private const val PREFS_NAME = "io.github.ahmtbrk.xmppinspector"
    private const val ENABLED_KEY = "enabled"

    private var preferences: SharedPreferences? = null

    @Volatile
    var isEnabled: Boolean = false
        private set

    fun init(context: Context) {
        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        this.preferences = preferences
        isEnabled = preferences.getBoolean(ENABLED_KEY, enabledByDefault(context))
    }

    fun setEnabled(enabled: Boolean) {
        isEnabled = enabled
        preferences?.edit()?.putBoolean(ENABLED_KEY, enabled)?.apply()
    }

    private fun enabledByDefault(context: Context): Boolean {
        val metaData = runCatching {
            val packageManager = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(
                    context.packageName,
                    PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
                ).metaData
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData
            }
        }.getOrNull()
        return metaData?.getBoolean(ENABLED_BY_DEFAULT_KEY, true) ?: true
    }
}
