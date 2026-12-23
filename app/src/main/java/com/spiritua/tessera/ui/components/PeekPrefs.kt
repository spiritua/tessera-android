package com.spiritua.tessera.ui.components

import android.content.Context
import com.spiritua.tessera.puzzle.PeekLensMath

/** Taille choisie du cercle de révélation, mémorisée sur ce téléphone seulement (jamais synchronisée). */
object PeekPrefs {
    private const val FILE = "peek_lens"
    private const val KEY = "fraction"

    fun load(context: Context): Float =
        runCatching { context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).getFloat(KEY, PeekLensMath.DEFAULT) }
            .getOrDefault(PeekLensMath.DEFAULT).let(PeekLensMath::clamp)

    fun save(context: Context, fraction: Float) {
        runCatching {
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putFloat(KEY, PeekLensMath.clamp(fraction)).apply()
        }
    }
}
