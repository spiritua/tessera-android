package com.spiritua.tessera.position

import java.util.Locale

/** Position ponctuelle, toujours valide : créée par [creer] ou [lire]. [precisionM] : rayon d'incertitude, en mètres. */
class Position private constructor(val latitude: Double, val longitude: Double, val precisionM: Int?) {

    /** Forme transmise (RFC 5870), cinq décimales : environ un mètre. */
    fun geo(): String = point() + (precisionM?.let { ";u=$it" } ?: "")

    /** Lien pour une appli de cartes, repère compris. Uniquement les nombres validés, aucun texte du correspondant. */
    fun lienCarte(): String = point() + "?q=" + point().removePrefix("geo:")

    private fun point() = String.format(Locale.ROOT, "geo:%.5f,%.5f", latitude, longitude)

    override fun equals(other: Any?) = other is Position && geo() == other.geo()
    override fun hashCode() = geo().hashCode()
    override fun toString() = "Position" // jamais les coordonnées dans un journal

    companion object {
        private val GEO = Regex("^geo:(-?[0-9]{1,2}\\.[0-9]{5}),(-?[0-9]{1,3}\\.[0-9]{5})(?:;u=([0-9]{1,6}))?$")

        fun creer(latitude: Double, longitude: Double, precisionM: Int? = null): Position? {
            // Les comparaisons sont fausses pour NaN : refusé.
            if (!(latitude >= -90.0 && latitude <= 90.0 && longitude >= -180.0 && longitude <= 180.0)) return null
            return Position(latitude, longitude, precisionM?.coerceIn(0, 999_999))
        }

        fun lire(geo: String): Position? {
            val (lat, lon, u) = GEO.matchEntire(geo)?.destructured ?: return null
            return creer(lat.toDouble(), lon.toDouble(), u.toIntOrNull())
        }
    }
}
