package com.spiritua.tessera.i18n

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.util.Locale

/**
 * Textes localisés hors Compose (services, messages d'erreur, notifications, journaux), dans la langue
 * choisie par [AppLocale]. Dans les écrans, on utilise stringResource / pluralStringResource.
 * Initialisé par TesseraApp.onCreate ; sans contexte (tests JVM), renvoie « #id ».
 */
object Tr {
    @Volatile private var app: Context? = null
    @Volatile private var cache: Pair<String, Resources>? = null

    fun init(context: Context) { app = context.applicationContext }

    /** À appeler quand la langue ou la configuration change. */
    fun invalidate() { cache = null; AppLocale.invalidate() }

    private fun res(): Resources? {
        val c = app ?: return null
        val tag = AppLocale.current(c)
        if (tag == AppLocale.SYSTEM) return c.resources
        cache?.let { (t, r) -> if (t == tag) return r }
        val config = Configuration(c.resources.configuration)
        config.setLocales(LocaleList(Locale.forLanguageTag(tag)))
        val r = c.createConfigurationContext(config).resources
        cache = tag to r
        return r
    }

    fun s(@StringRes id: Int, vararg args: Any?): String {
        val r = res() ?: return "#$id"
        return if (args.isEmpty()) r.getString(id) else r.getString(id, *args)
    }

    fun p(@PluralsRes id: Int, count: Int, vararg args: Any?): String {
        val r = res() ?: return "#$id"
        return if (args.isEmpty()) r.getQuantityString(id, count) else r.getQuantityString(id, count, *args)
    }
}
