package com.chaosparty.app.core.locale

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App language: "system", "en", "ta" (Tamil) or "hi" (Hindi).
 * Kept in plain SharedPreferences because the activity needs it synchronously in attachBaseContext.
 */
object AppLocale {
    const val SYSTEM = "system"
    val supported = listOf("en", "ta", "hi")
    private const val PREFS = "app_locale"
    private const val KEY = "language"

    fun saved(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, SYSTEM) ?: SYSTEM

    fun save(context: Context, language: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, language).apply()
    }

    /** The language actually used: the saved choice, or the phone's language when it is supported. */
    fun resolve(saved: String, systemLanguage: String = Resources.getSystem().configuration.locales[0].language): String =
        if (saved in supported) saved else systemLanguage.takeIf { it in supported } ?: "en"

    /** Context whose resources use the chosen language. */
    fun wrap(base: Context): Context {
        val saved = saved(base)
        if (saved == SYSTEM) return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(saved))
        return base.createConfigurationContext(config)
    }
}

/** Injectable view of [AppLocale] for view models and repositories. */
@Singleton
class LocaleStore @Inject constructor(@ApplicationContext private val context: Context) {
    fun saved(): String = AppLocale.saved(context)
    fun set(language: String) = AppLocale.save(context, language)
    /** Language for prompt text: "en", "ta" or "hi". */
    fun contentLanguage(): String = AppLocale.resolve(saved())
}
