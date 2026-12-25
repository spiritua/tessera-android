package com.spiritua.tessera.ui.navigation

import kotlinx.serialization.Serializable

/** Destinations type-safe (Navigation Compose 2.8+), comme WorldGreen. */
@Serializable data class LegalRoute(val doc: String? = null)
@Serializable data object HomeRoute
@Serializable data object MosaicRoute
@Serializable data object RequestsRoute
@Serializable data object ShieldRoute
@Serializable data class ConversationRoute(val linkId: String)
@Serializable data class OpenMessageRoute(val messageId: String)
@Serializable data class SealRoute(val linkId: String)
@Serializable data object CircleRoute
@Serializable data object MultiKeyRoute
@Serializable data class CallRoute(val linkId: String, val video: Boolean)
@Serializable data class ContactRoute(val linkId: String)
@Serializable data object SettingsRoute
@Serializable data object AnimalRoute
/** Sauvegarde chiffrée ; [proposer] : ouverte d'elle-même sur un nouveau téléphone. */
@Serializable data class SauvegardeRoute(val proposer: Boolean = false)
/** Contenu reçu du menu « Partager » d'Android : choix des destinataires. */
@Serializable data object PartageRoute
@Serializable data object LexiconRoute
@Serializable data object EmojiRoute

// Parcours d'accueil (avant connexion)
@Serializable data object OnboardingRoute
@Serializable data object LoginRoute
@Serializable data object SignupRoute
@Serializable data object VerifyEmailRoute

// Contacts et médias réels (mode serveur)
@Serializable data object AddContactRoute
/** Scan d'un QR Luzelle : ajout d'un contact, ou vérification d'un contact existant ([linkId]). */
@Serializable data class ScanRoute(val linkId: String? = null)
@Serializable data class CameraRoute(val linkId: String)
@Serializable data object ForgotPasswordRoute
@Serializable data class GoogleProfileRoute(val email: String)

// Vidéo scellée et suppression du compte
@Serializable data class VideoCameraRoute(val linkId: String)
@Serializable data object DeleteAccountRoute
// Appareils liés et signalement avec preuves (agent « appareils »)
@Serializable data object LinkDeviceRoute
/** Signalement de [linkId] ; [messageId] = message à partir duquel on signale (pré-coché). */
@Serializable data class ReportRoute(val linkId: String, val messageId: String? = null)
// Cercles, coffres de Cercle, défis puzzle, partage avec consentement (module circles)
@Serializable data class CircleRoomRoute(val circleId: String)
/** Infos du Cercle : membres, vérifications, invitations, coffres, départ. */
@Serializable data class CircleInfoRoute(val circleId: String)
/** Pièce jointe d'un Cercle en plein écran (sans « Circle » dans le nom : le geste du mode simple y est coupé, comme pour OpenMessageRoute). */
@Serializable data class PieceCercleRoute(val messageId: String)
@Serializable data object CircleNewRoute
@Serializable data class VaultRoute(val vaultId: String)
@Serializable data class VaultNewRoute(val circleId: String)
@Serializable data class ChallengesRoute(val linkId: String)
@Serializable data class ChallengePlayRoute(val challengeId: String)
@Serializable data class ShareAskRoute(val messageId: String)

/** Ajouter un proche par QR (Nuit de Paris B2). */
@Serializable data object AddQrRoute

/** Guide « Apprendre Luzelle » : [start] null = bibliothèque, "premiers-pas" = parcours, sinon l'id d'un tutoriel. */
@Serializable data class GuideRoute(val start: String? = null)
