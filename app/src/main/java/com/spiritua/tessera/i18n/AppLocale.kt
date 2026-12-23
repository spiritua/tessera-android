package com.spiritua.tessera.i18n

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Langue de l'appli : « Système » (par défaut), Français ou English.
 *
 * - Android 13+ (API 33) : préférence par appli native (LocaleManager). Android recrée l'activité et
 *   la langue choisie apparaît aussi dans Réglages Android → Applis → Luciole → Langue.
 * - Android 8 à 12 : préférence gardée dans les SharedPreferences (non sensible : « fr » ou « en »),
 *   appliquée par [wrap] dans MainActivity.attachBaseContext, puis l'activité est recréée.
 *
 * Aucune dépendance ajoutée (pas d'AppCompat) : AppCompatDelegate.setApplicationLocales exigerait
 * AppCompatActivity et un thème AppCompat, alors que MainActivity est une FragmentActivity.
 * Langues proposées : celles embarquées (androidResources.localeFilters = fr, en).
 */
object AppLocale {
    const val SYSTEM = ""
    const val FR = "fr"
    const val EN = "en"
    private val SUPPORTED = setOf(FR, EN)

    private const val PREFS = "tessera_locale"
    private const val KEY = "lang"

    @Volatile private var cachedTag: String? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Choix actuel : [SYSTEM], [FR] ou [EN]. */
    fun current(context: Context): String {
        cachedTag?.let { return it }
        val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            if (locales == null || locales.isEmpty) SYSTEM else locales[0].language
        } else {
            prefs(context).getString(KEY, SYSTEM) ?: SYSTEM
        }
        val clean = if (tag in SUPPORTED) tag else SYSTEM
        cachedTag = clean
        return clean
    }

    /** À appeler quand la configuration change (langue modifiée dans les réglages d'Android 13+). */
    fun invalidate() { cachedTag = null }

    /** Applique un nouveau choix ; l'activité est recréée (sans verrouiller la session). */
    fun set(activity: Activity, tag: String) {
        val clean = if (tag in SUPPORTED) tag else SYSTEM
        prefs(activity).edit().putString(KEY, clean).apply()
        cachedTag = clean
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.getSystemService(LocaleManager::class.java)?.applicationLocales =
                if (clean == SYSTEM) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(clean)
        } else {
            activity.recreate()
        }
    }

    /** Android 8 à 12 : contexte de l'activité dans la langue choisie (inchangé sur Android 13+). */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = current(base)
        val locale = if (tag == SYSTEM) Resources.getSystem().configuration.locales[0] else Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        if (tag == SYSTEM) return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }
}
