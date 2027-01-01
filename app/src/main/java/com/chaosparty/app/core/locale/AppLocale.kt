package com.chaosparty.app.core.locale

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** One app language: BCP-47 tag (as listed in res/xml/locales_config.xml), its name in its own script, content folder code. */
data class AppLanguage(val tag: String, val nativeName: String, val code: String)

/**
 * App language: "system" (follow the phone) or one of [languages].
 *
 * Android 13+ stores the choice in the system per-app language setting (LocaleManager), so the picker in
 * Settings → Apps → Chaos Party → Language and the in-app picker are the same setting; locales_config.xml lists the
 * languages there. Older versions keep it in plain SharedPreferences, applied in attachBaseContext.
 */
object AppLocale {
    const val SYSTEM = "system"

    /** The 18 shipped languages. UI strings: res/values-<x>; prompt packs: assets/content/i18n/<code>. */
    val languages = listOf(
        AppLanguage("en", "English", "en"),
        AppLanguage("ta", "தமிழ்", "ta"),
        AppLanguage("hi", "हिन्दी", "hi"),
        AppLanguage("te", "తెలుగు", "te"),
        AppLanguage("kn", "ಕನ್ನಡ", "kn"),
        AppLanguage("ml", "മലയാളം", "ml"),
        AppLanguage("bn", "বাংলা", "bn"),
        AppLanguage("mr", "मराठी", "mr"),
        AppLanguage("es", "Español", "es"),
        AppLanguage("pt-BR", "Português (Brasil)", "pt"),
        AppLanguage("id", "Bahasa Indonesia", "id"),
        AppLanguage("fr", "Français", "fr"),
        AppLanguage("de", "Deutsch", "de"),
        AppLanguage("ru", "Русский", "ru"),
        AppLanguage("ar", "العربية", "ar"),
        AppLanguage("zh", "中文", "zh"),
        AppLanguage("ja", "日本語", "ja"),
        AppLanguage("ko", "한국어", "ko"),
    )
    /** Content language codes ("en", "ta", …, "pt", "id"). */
    val supported = languages.map { it.code }
    private const val PREFS = "app_locale"
    private const val KEY = "language"

    /**
     * Content code for a locale language/tag: "pt-BR"/"pt-PT"/"pt" → "pt"; legacy Java "in" → "id"; unsupported → null.
     */
    fun codeFor(tagOrLanguage: String): String? {
        val lang = tagOrLanguage.substringBefore('-').substringBefore('_').lowercase()
        val norm = if (lang == "in") "id" else lang
        return norm.takeIf { it in supported }
    }

    /** Saved choice: a tag from [languages] or [SYSTEM]. */
    fun saved(context: Context): String {
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            if (locales != null && !locales.isEmpty) return tagFor(locales[0]) ?: SYSTEM
            // An older pre-13 choice (or one made before this setting existed) is moved into the system setting once.
            val legacy = prefs(context).getString(KEY, SYSTEM) ?: SYSTEM
            if (legacy != SYSTEM) { apply(context, legacy); return legacy }
            return SYSTEM
        }
        return prefs(context).getString(KEY, SYSTEM) ?: SYSTEM
    }

    /** Stores the choice. On Android 13+ the system then recreates the activity; below, call recreate() yourself. */
    fun save(context: Context, language: String) = apply(context, language)

    private fun apply(context: Context, language: String) {
        prefs(context).edit().putString(KEY, language).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales =
                if (language == SYSTEM) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(language)
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun tagFor(locale: Locale): String? = codeFor(locale.language)?.let { code -> languages.first { it.code == code }.tag }

    /** The content language actually used: the saved choice, else the phone's language when supported, else English. */
    fun resolve(saved: String, systemLanguage: String = Resources.getSystem().configuration.locales[0].language): String =
        codeFor(saved).takeIf { saved != SYSTEM } ?: codeFor(systemLanguage) ?: "en"

    /** Context whose resources use the chosen language (needed below Android 13; a no-op above it). */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val saved = prefs(base).getString(KEY, SYSTEM) ?: SYSTEM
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
    /** Language for prompt text: one of [AppLocale.supported]. */
    fun contentLanguage(): String = AppLocale.resolve(saved())
}
