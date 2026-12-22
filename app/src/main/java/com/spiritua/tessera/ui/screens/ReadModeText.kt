package com.spiritua.tessera.ui.screens

import com.spiritua.tessera.R
import com.spiritua.tessera.domain.Expiry
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.i18n.Tr

/**
 * Libellés localisés des règles du domaine (domain/ reste du Kotlin pur, testé en JVM sans Android).
 */
val ReadMode.localLabel: String
    get() = Tr.s(
        when (this) {
            ReadMode.MURMURE -> R.string.mode_murmure
            ReadMode.SOUFFLE -> R.string.mode_souffle
            ReadMode.ECLAIR -> R.string.mode_eclair
        },
    )

val ReadMode.localDetail: String
    get() = when (this) {
        ReadMode.MURMURE -> Tr.s(R.string.mode_seconds, 30)
        ReadMode.SOUFFLE -> Tr.s(R.string.mode_seconds, 60)
        ReadMode.ECLAIR -> Tr.s(R.string.mode_one_view)
    }

/** Chip de mode : « Murmure 30 s », « Éclair · 1 vue ». */
val ReadMode.chipLabel: String
    get() = if (singleView) Tr.s(R.string.mode_chip_single, localLabel) else "$localLabel $localDetail"

/** Même découpage que [Expiry.label] (« disparaît dans 23 h »…), dans la langue de l'appli. */
fun expiryLabel(sentAt: Long, now: Long): String {
    val r = Expiry.remaining(sentAt, now)
    val h = r / 3_600_000
    val m = (r / 60_000) % 60
    return when {
        r <= 0 -> Tr.s(R.string.expiry_erased)
        h >= 1 -> Tr.s(R.string.expiry_hours, h)
        m >= 1 -> Tr.s(R.string.expiry_minutes, m)
        else -> Tr.s(R.string.expiry_less_minute)
    }
}
