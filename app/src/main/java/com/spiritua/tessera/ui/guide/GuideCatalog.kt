package com.spiritua.tessera.ui.guide

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import com.spiritua.tessera.R
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.fleurs.Accord
import com.spiritua.tessera.ui.screens.EmojiScreen
import com.spiritua.tessera.ui.screens.MessageUi

// =====================================================================================================
// Les tutoriels. Chaque étape : écran, texte, durée, geste, zone en lumière. Positions en dp dans le
// repère du téléphone (412 × 915), relevées sur les captures des écrans réels (app/build/nuit-captures).
// Pour mettre à jour un tutoriel après un changement d'écran : corriger ici la position ou l'écran de l'étape.
// =====================================================================================================

/** Glissé linéaire adouci entre [from] et [to] pendant [a]..[b] ms (temps local). */
private fun glisse(from: Offset, to: Offset, t: StepTime, a: Float, b: Float): Offset = from + (to - from) * t.between(a, b)

object GuideCatalog {

    // ------------------------------------------------------------------------------------------- 1. Compte
    private val compte = Tutoriel(
        "compte", R.string.guide_t1_titre, R.string.guide_t1_resume, R.drawable.guide_couv_01,
        listOf(
            Etape(
                Ecran("inscription") { t -> EcranInscription("", saisie("camille.roux@gmail.com", t, 1000f, 60f), "", false) },
                R.string.guide_t1_e1, 5_000, Geste.Toucher(pt(200f, 378f), 800f), zone(21f, 350f, 370f, 56f),
            ),
            Etape(
                Ecran("inscription") { t -> EcranInscription(saisie("camille_r", t, 800f, 90f), "camille.roux@gmail.com", "", false) },
                R.string.guide_t1_e2, 4_500, Geste.Toucher(pt(200f, 255f), 600f), zone(21f, 228f, 370f, 56f),
            ),
            Etape(
                Ecran("inscription") { t -> EcranInscription("camille_r", "camille.roux@gmail.com", saisie("Seine-nuit-2026", t, 700f, 70f), t.after(2_700f)) },
                R.string.guide_t1_e3, 5_500, Geste.Taper(listOf(pt(200f, 500f), pt(33f, 598f)), 500f, 2_200f), zone(13f, 470f, 386f, 165f),
            ),
            Etape(
                Ecran("code") { t -> EcranCode(saisis = if (t.ms < 700f) 0 else (((t.ms - 700f) / 420f).toInt() + 1).coerceAtMost(6), bio = false) },
                R.string.guide_t1_e4, 5_500,
                Geste.Taper("250817".map { ClavierCode.touche(it) }, 700f, 420f), zone(21f, 128f, 370f, 50f),
            ),
            Etape(
                Ecran("code") { t -> EcranCode(saisis = 6, bio = t.after(1_000f)) },
                R.string.guide_t1_e5, 4_500, Geste.Toucher(pt(356f, 238f), 1_000f), zone(21f, 205f, 370f, 68f),
            ),
            Etape(
                Ecran("deverrouillage") { _ -> EcranCode(saisis = 0, bio = true, setup = false) },
                R.string.guide_t1_e6, 4_500, Geste.Toucher(ClavierCode.touche('b'), 1_400f),
            ),
        ),
    )

    // ------------------------------------------------------------------------------------------- 2. Proche
    private val proche = Tutoriel(
        "proche", R.string.guide_t2_titre, R.string.guide_t2_resume, R.drawable.guide_couv_02,
        listOf(
            Etape(Ecran("proches") { _ -> EcranProches() }, R.string.guide_t2_e1, 4_500, Geste.Toucher(pt(105f, 195f), 3_300f), zone(13f, 300f, 386f, 222f)),
            Etape(
                Ecran("monqr") { t -> EcranMonQr((261 - (t.ms / 1000f).toInt()).coerceAtLeast(0)) },
                R.string.guide_t2_e2, 5_000, Geste.Montrer(pt(300f, 553f)), zone(60f, 185f, 292f, 290f),
            ),
            Etape(
                Ecran("monqr") { t -> EcranMonQr((256 - (t.ms / 1000f).toInt()).coerceAtLeast(0)) },
                R.string.guide_t2_e3, 4_500, Geste.Montrer(pt(320f, 612f)), zone(21f, 582f, 370f, 64f),
            ),
            Etape(
                Ecran("proches-pseudo") { t -> EcranProches(pseudo = if (t.after(700f)) saisie("nora.b", t, 1_300f, 110f) else null) },
                R.string.guide_t2_e4, 5_000, Geste.Toucher(pt(305f, 195f), 700f),
            ),
            Etape(
                Ecran("proches-demande") { _ -> EcranProches(demande = true) },
                R.string.guide_t2_e5, 4_500, Geste.Toucher(pt(358f, 311f), 2_400f), zone(13f, 265f, 386f, 90f),
            ),
            Etape(Ecran("proches-fin") { _ -> EcranProches(ajoutee = true) }, R.string.guide_t2_e6, 4_500, Geste.Montrer(pt(350f, 338f)), zone(13f, 300f, 386f, 74f)),
        ),
    )

    // ------------------------------------------------------------------------------------------- 3. Message scellé
    private const val TEXTE_EX = "Marché d'Aligre samedi ?"
    private val maintenant3 = Demo.at(22, 49, 30)
    private fun envoye() = MessageUi("m6", true, Kind.TEXT, ReadMode.MURMURE, Demo.at(22, 49), cipher = Demo.chiffre(6, 60))

    private val message = Tutoriel(
        "message", R.string.guide_t3_titre, R.string.guide_t3_resume, R.drawable.guide_couv_03,
        listOf(
            Etape(Ecran("liste") { _ -> EcranConversations() }, R.string.guide_t3_e1, 4_500, Geste.Toucher(pt(200f, 296f), 2_600f), zone(13f, 260f, 386f, 72f)),
            Etape(
                Ecran("conv") { t -> EcranConversation(messagesLea(), maintenant3, Bas.Composeur(saisie(TEXTE_EX, t, 900f, 55f))) },
                R.string.guide_t3_e2, 5_000, Geste.Toucher(pt(180f, 868f), 700f), zone(60f, 842f, 296f, 54f),
            ),
            Etape(
                Ecran("conv") { t ->
                    val n = listOf(900f, 2_000f, 3_100f).count { t.after(it) }
                    EcranConversation(messagesLea(), maintenant3, Bas.Composeur(TEXTE_EX, ReadMode.entries[n % 3]))
                },
                R.string.guide_t3_e3, 5_500, Geste.Taper(List(3) { pt(136f, 821f) }, 900f, 1_100f), zone(66f, 806f, 150f, 30f),
            ),
            Etape(
                Ecran("conv") { t ->
                    if (!t.after(800f)) EcranConversation(messagesLea(), maintenant3, Bas.Composeur(TEXTE_EX))
                    else EcranConversation(messagesLea() + envoye(), maintenant3, scellage = "m6", volMs = t.ms - 800f)
                },
                R.string.guide_t3_e4, 4_500, Geste.Toucher(pt(378f, 868f), 800f),
            ),
            Etape(
                Ecran("conv-lea") { t ->
                    // Il touche : les lettres se trient sur place.
                    val ouvert = t.after(2_000f)
                    EcranConversation(
                        listOf(MessageUi("r6", false, Kind.TEXT, ReadMode.MURMURE, Demo.at(22, 49), cipher = Demo.chiffre(6, 60), canOpen = true, clair = if (ouvert) TEXTE_EX else null, secondes = 30, etapeTri = if (ouvert) t.ms - 2_000f else null)),
                        maintenant3, titre = "Camille Roux", couleur = Demo.HUGO,
                    )
                },
                R.string.guide_t3_e5, 4_500, Geste.Toucher(pt(90f, 122f), 2_000f), zone(6f, 92f, 292f, 116f),
            ),
            Etape(
                Ecran("conv-lea") { _ ->
                    EcranConversation(
                        listOf(MessageUi("r6", false, Kind.TEXT, ReadMode.MURMURE, Demo.at(22, 49), cipher = Demo.chiffre(6, 60), canOpen = true)),
                        maintenant3, titre = "Camille Roux", couleur = Demo.HUGO,
                    )
                },
                R.string.guide_t3_e6, 4_500, Geste.Montrer(pt(206f, 80f)), zone(30f, 64f, 352f, 30f),
            ),
        ),
    )

    // ------------------------------------------------------------------------------------------- 4. Médias
    private val maintenant4 = Demo.at(22, 46)
    private fun recusMedias(video: Boolean = false) = listOf(
        MessageUi("p1", false, Kind.TEXT, ReadMode.MURMURE, Demo.at(22, 40), cipher = Demo.chiffre(21, 90), canOpen = true),
        MessageUi("p2", false, Kind.IMAGE, ReadMode.ECLAIR, Demo.at(22, 44), cipher = Demo.chiffre(22, 400), canOpen = true),
    ) + if (video) listOf(MessageUi("p3", false, Kind.VIDEO, ReadMode.MURMURE, Demo.at(22, 45), cipher = Demo.chiffre(23, 400), canOpen = true)) else emptyList()

    private val DOIGT_A = pt(120f, 300f)
    private val DOIGT_B = pt(290f, 430f)
    private val PINCE = Geste.Pincer(pt(206f, 360f), 70f, 230f, 900f, 2_900f)

    private val medias = Tutoriel(
        "medias", R.string.guide_t4_titre, R.string.guide_t4_resume, R.drawable.guide_couv_04,
        listOf(
            Etape(
                Ecran("conv4") { t -> EcranConversation(recusMedias(), maintenant4, Bas.Composeur(pieces = t.after(700f))) },
                R.string.guide_t4_e1, 5_000, Geste.Toucher(pt(34f, 868f), 700f), zone(5f, 712f, 402f, 92f),
            ),
            Etape(
                Ecran("conv4") { _ -> EcranConversation(recusMedias(), maintenant4) },
                R.string.guide_t4_e2, 4_500, Geste.Toucher(pt(100f, 225f), 2_600f), zone(6f, 165f, 202f, 150f),
            ),
            Etape(
                Ecran("ouverture") { t -> EcranOuverture(assemblage = t.between(1_000f, 3_600f), doigt = null, sousLeDoigt = false, secondes = 30, total = 30) },
                R.string.guide_t4_e3, 5_000, Geste.Toucher(pt(206f, 607f), 900f),
            ),
            Etape(
                Ecran("ouverture") { t ->
                    val actif = t.after(900f)
                    EcranOuverture(1f, if (actif) glisse(DOIGT_A, DOIGT_B, t, 900f, 3_800f) else null, sousLeDoigt = true, secondes = 27 - (t.ms / 1000f).toInt(), total = 30)
                },
                R.string.guide_t4_e4, 5_000, Geste.Glisser(DOIGT_A, DOIGT_B, 900f, 3_800f),
            ),
            Etape(
                Ecran("ouverture") { t ->
                    val g = PINCE
                    // Le cercle suit le milieu des deux doigts (un peu au-dessus) et grandit avec l'écart.
                    EcranOuverture(
                        1f, if (t.after(g.fromMs - 200f)) g.centre else null, sousLeDoigt = true, secondes = 23 - (t.ms / 1000f).toInt(), total = 30,
                        rayon = 62f + 0.55f * (g.ecart(t) - g.ecartDebut),
                    )
                },
                R.string.guide_t4_e4b, 4_500, PINCE,
            ),
            Etape(
                Ecran("ouverture") { t ->
                    val s = (4 - (t.ms / 1000f).toInt()).coerceAtLeast(0)
                    EcranOuverture(1f, null, sousLeDoigt = false, secondes = s, total = 30, rebrouille = t.after(4_300f))
                },
                R.string.guide_t4_e5, 5_500, Geste.Montrer(pt(375f, 36f)), zone(342f, 4f, 66f, 64f),
            ),
            Etape(
                Ecran("conv4-vocal") { t ->
                    when {
                        !t.after(700f) -> EcranConversation(recusMedias(), maintenant4)
                        !t.after(3_800f) -> EcranConversation(recusMedias(), maintenant4, Bas.Enregistrement(((t.ms - 700f) / 1000f).toInt(), 0.5f + 0.5f * kotlin.math.sin(t.ms / 130f)))
                        else -> EcranConversation(
                            recusMedias() + MessageUi("v1", true, Kind.VOICE, ReadMode.MURMURE, Demo.at(22, 46), cipher = Demo.chiffre(31, 600), size = 3 * 32_000L),
                            maintenant4,
                        )
                    }
                },
                R.string.guide_t4_e6, 6_000, Geste.Taper(listOf(pt(378f, 868f), pt(378f, 868f)), 700f, 3_100f),
            ),
            Etape(
                Ecran("conv4-video") { t -> EcranConversation(recusMedias(video = true), maintenant4, Bas.Composeur(pieces = true)) },
                R.string.guide_t4_e7, 5_000, Geste.Toucher(pt(278f, 754f), 1_400f), zone(244f, 714f, 70f, 84f),
            ),
        ),
    )

    // ------------------------------------------------------------------------------------------- 5. Retirer
    private val maintenant5 = Demo.at(22, 48, 48)
    private fun aRetirer(retire: Boolean = false) = MessageUi("r4", true, Kind.TEXT, ReadMode.MURMURE, Demo.at(22, 47), cipher = Demo.chiffre(14, 110), retracted = retire)
    private fun conv5(retire: Boolean = false) = messagesLea() + aRetirer(retire)

    private val retrait = Tutoriel(
        "retrait", R.string.guide_t5_titre, R.string.guide_t5_resume, R.drawable.guide_couv_05,
        listOf(
            Etape(Ecran("conv5") { _ -> EcranConversation(conv5(), maintenant5) }, R.string.guide_t5_e1, 4_500, Geste.Montrer(pt(330f, 360f)), zone(190f, 320f, 216f, 96f)),
            Etape(
                Ecran("conv5") { t -> EcranConversation(conv5(), maintenant5 + t.ms.toLong(), retrait = if (t.after(900f)) aRetirer() else null) },
                R.string.guide_t5_e2, 5_000, Geste.Toucher(pt(320f, 362f), 900f),
            ),
            Etape(
                Ecran("conv5") { t -> EcranConversation(conv5(retire = t.after(1_900f)), maintenant5 + 5_000L + t.ms.toLong(), retrait = if (t.after(1_900f)) null else aRetirer()) },
                R.string.guide_t5_e3, 4_500, Geste.Toucher(pt(206f, 800f), 1_600f), zone(16f, 770f, 380f, 60f),
            ),
            Etape(
                Ecran("conv5-lea") { _ ->
                    EcranConversation(
                        listOf(MessageUi("x4", false, Kind.TEXT, ReadMode.MURMURE, Demo.at(22, 47), retracted = true)),
                        maintenant5, titre = "Camille Roux", couleur = Demo.HUGO,
                    )
                },
                R.string.guide_t5_e4, 4_500, Geste.Montrer(pt(140f, 124f)), zone(6f, 88f, 272f, 100f),
            ),
            Etape(
                Ecran("conv5-masque") { _ -> EcranConversation(conv5(), maintenant5, luVisible = false) },
                R.string.guide_t5_e5, 5_000, Geste.Montrer(pt(330f, 400f)), zone(110f, 320f, 296f, 100f),
            ),
        ),
    )

    // ------------------------------------------------------------------------------------------- 6. Emojis
    // Sélecteur d'emojis (300 dp au-dessus du composeur) : trois emojis de la première ligne de la grille.
    private val EMOJIS_T6 = listOf(pt(42f, 643f), pt(98f, 643f), pt(152f, 643f))
    private val ZONE_EMOJIS = zone(8f, 482f, 396f, 324f)
    private val emojis = Tutoriel(
        "emojis", R.string.guide_t6_titre, R.string.guide_t6_resume, R.drawable.guide_couv_06,
        listOf(
            Etape(
                Ecran("conv6") { t -> EcranConversation(messagesLea(), maintenant3, Bas.Composeur(emojis = t.after(1_000f))) },
                R.string.guide_t6_e1, 4_500, Geste.Toucher(pt(318f, 868f), 1_000f), zone(290f, 845f, 58f, 46f),
            ),
            Etape(
                Ecran("conv6") { _ -> EcranConversation(messagesLea(), maintenant3, Bas.Composeur(emojis = true)) },
                R.string.guide_t6_e2, 5_500, Geste.Taper(EMOJIS_T6, 900f, 1_300f), ZONE_EMOJIS,
            ),
            Etape(
                Ecran("conv6-reagir") { _ -> EcranConversation(conv5(), maintenant5, retrait = aRetirer()) },
                R.string.guide_t6_e3, 5_000, Geste.Toucher(pt(110f, 732f), 2_000f), zone(16f, 704f, 380f, 56f),
            ),
            Etape(Ecran("emojis") { _ -> EmojiScreen(onBack = {}) }, R.string.guide_t6_e4, 5_000, Geste.Montrer(pt(206f, 300f))),
        ),
    )

    // ------------------------------------------------------------------------------------------- 7. Appels
    private val appels = Tutoriel(
        "appels", R.string.guide_t7_titre, R.string.guide_t7_resume, R.drawable.guide_couv_07,
        listOf(
            Etape(
                Ecran("conv7") { _ -> EcranConversation(messagesLea(), maintenant3) },
                R.string.guide_t7_e1, 5_000, Geste.Taper(listOf(pt(324f, 32f), pt(378f, 32f)), 1_000f, 1_500f), zone(296f, 6f, 112f, 54f),
            ),
            Etape(Ecran("appel") { _ -> EcranAppel(mots = false, statut = stringResource(R.string.connexion_chiffree)) }, R.string.guide_t7_e2, 4_500, Geste.Aucun, zone(13f, 392f, 386f, 130f)),
            Etape(Ecran("appel-mots") { t -> EcranAppel(mots = true, statut = minSec(7_000 + t.ms.toInt())) }, R.string.guide_t7_e3, 6_000, Geste.Montrer(pt(206f, 511f)), zone(13f, 392f, 386f, 164f)),
            Etape(
                Ecran("appel-mots") { t -> EcranAppel(mots = true, statut = minSec(13_000 + t.ms.toInt()), muet = t.after(1_500f)) },
                R.string.guide_t7_e4, 5_000, Geste.Toucher(pt(69f, 698f), 1_500f), zone(13f, 665f, 386f, 200f),
            ),
            Etape(Ecran("entrant") { _ -> EcranAppelEntrant() }, R.string.guide_t7_e5, 5_000, Geste.Toucher(pt(324f, 795f), 2_600f), zone(13f, 675f, 386f, 200f)),
        ),
    )

    // ------------------------------------------------------------------------------------------- 8. Cercles
    private val cercles = Tutoriel(
        "cercles", R.string.guide_t8_titre, R.string.guide_t8_resume, R.drawable.guide_couv_08,
        listOf(
            Etape(Ecran("cercles") { _ -> EcranCercles() }, R.string.guide_t8_e1, 5_000, Geste.Montrer(pt(206f, 250f)), zone(13f, 112f, 386f, 336f)),
            Etape(Ecran("cercles") { _ -> EcranCercles() }, R.string.guide_t8_e2, 4_500, Geste.Toucher(pt(206f, 647f), 2_200f), zone(13f, 618f, 386f, 58f)),
            Etape(Ecran("coffre") { _ -> EcranCoffre(parts = 0) }, R.string.guide_t8_e3, 5_000, Geste.Aucun, zone(13f, 102f, 386f, 420f)),
            Etape(Ecran("coffre") { t -> EcranCoffre(parts = listOf(900f, 2_100f, 3_300f).count { t.after(it) }) }, R.string.guide_t8_e4, 6_000, Geste.Aucun, zone(13f, 102f, 386f, 420f)),
            Etape(Ecran("coffre-serveur") { _ -> EcranCoffre(parts = 3, serveur = true) }, R.string.guide_t8_e5, 5_000, Geste.Aucun, zone(13f, 470f, 386f, 84f)),
        ),
    )

    // ------------------------------------------------------------------------------------------- 9. Bouclier
    private val bouclier = Tutoriel(
        "bouclier", R.string.guide_t9_titre, R.string.guide_t9_resume, R.drawable.guide_couv_09,
        listOf(
            Etape(Ecran("bouclier") { _ -> EcranBouclier() }, R.string.guide_t9_e1, 4_500, Geste.Aucun, zone(13f, 88f, 386f, 160f)),
            Etape(Ecran("bouclier") { _ -> EcranBouclier() }, R.string.guide_t9_e2, 5_000, Geste.Toucher(pt(206f, 707f), 3_800f), zone(13f, 512f, 386f, 214f)),
            Etape(Ecran("lier") { _ -> EcranLier() }, R.string.guide_t9_e3, 5_000, Geste.Aucun, zone(78f, 198f, 256f, 258f)),
            Etape(Ecran("lier") { _ -> EcranLier() }, R.string.guide_t9_e4, 4_500, Geste.Aucun, zone(13f, 514f, 386f, 94f)),
            Etape(
                Ecran("bouclier-retrait") { t -> EcranBouclier(confirmer = t.after(900f) && !t.after(3_400f), retire = t.after(3_400f)) },
                R.string.guide_t9_e5, 5_000, Geste.Taper(listOf(pt(357f, 644f), pt(357f, 644f)), 900f, 1_800f), zone(13f, 605f, 386f, 74f),
            ),
            Etape(Ecran("journal") { _ -> EcranJournal() }, R.string.guide_t9_e6, 5_000, Geste.Aucun, zone(21f, 262f, 370f, 392f)),
        ),
    )

    // ------------------------------------------------------------------------------------------- 10. Ambiance
    private const val Y_AMB = 70f // décalage de la ligne « Guide » ajoutée sous la carte de profil
    private val ambiance = Tutoriel(
        "ambiance", R.string.guide_t10_titre, R.string.guide_t10_resume, R.drawable.guide_couv_10,
        listOf(
            Etape(Ecran("reglages") { _ -> EcranReglages() }, R.string.guide_t10_e1, 4_500, Geste.Aucun, zone(13f, 218f + Y_AMB, 386f, 232f)),
            Etape(Ecran("ciel") { t -> EcranCiel(heure = (17.5f + 14.25f * t.between(400f, 5_600f)) % 24f, lune = 4.5f) }, R.string.guide_t10_e2, 6_000, Geste.Aucun),
            Etape(
                Ecran("reglages") { t -> EcranReglages(parallaxe = !(t.after(900f) && !t.after(2_500f))) },
                R.string.guide_t10_e3, 5_000, Geste.Taper(listOf(pt(357f, 307f + Y_AMB), pt(357f, 307f + Y_AMB)), 900f, 1_600f), zone(13f, 280f + Y_AMB, 386f, 56f),
            ),
            Etape(
                Ecran("reglages") { t -> EcranReglages(vibrations = !t.after(1_200f)) },
                R.string.guide_t10_e4, 4_500, Geste.Toucher(pt(357f, 360f + Y_AMB), 1_200f), zone(13f, 336f + Y_AMB, 386f, 48f),
            ),
            Etape(Ecran("reglages") { _ -> EcranReglages() }, R.string.guide_t10_e5, 5_000, Geste.Montrer(pt(357f, 412f + Y_AMB)), zone(13f, 386f + Y_AMB, 386f, 58f)),
        ),
    )

    // ------------------------------------------------------------------------------------------- 11. Signaler
    private val signaler = Tutoriel(
        "signaler", R.string.guide_t11_titre, R.string.guide_t11_resume, R.drawable.guide_couv_11,
        listOf(
            Etape(
                Ecran("conv11") { _ -> EcranConversation(messagesLea(), maintenant3, titre = "Théo Garnier", couleur = Demo.THEO) },
                R.string.guide_t11_e1, 5_000, Geste.Toucher(pt(150f, 32f), 1_800f), zone(56f, 6f, 236f, 54f),
            ),
            Etape(
                Ecran("signalement") { t -> EcranSignalement(coches = 0, motif = if (t.after(2_200f)) 1 else -1, bloquer = true, defile = 330f * t.between(300f, 1_300f)) },
                R.string.guide_t11_e2, 5_000, Geste.Toucher(pt(33f, 245f), 2_200f),
            ),
            Etape(
                Ecran("signalement") { t -> EcranSignalement(coches = listOf(1_400f, 2_600f).count { t.after(it) }, motif = 1, bloquer = true, defile = 330f - 170f * t.between(0f, 900f)) },
                R.string.guide_t11_e3, 5_000, Geste.Taper(listOf(pt(33f, 181f), pt(33f, 229f)), 1_400f, 1_200f),
            ),
            Etape(
                Ecran("signalement") { t -> EcranSignalement(coches = 2, motif = 1, bloquer = true, defile = 160f + 400f * t.between(0f, 1_000f)) },
                R.string.guide_t11_e4, 5_000, Geste.Toucher(pt(206f, 385f), 2_600f), zone(13f, 196f, 386f, 206f),
            ),
        ),
    )

    // ------------------------------------------------------------------------------------------- 12. Supprimer
    private val supprimer = Tutoriel(
        "supprimer", R.string.guide_t12_titre, R.string.guide_t12_resume, R.drawable.guide_couv_12,
        listOf(
            Etape(
                Ecran("reglages-bas") { t -> EcranReglages(defile = 1_440f * t.between(200f, 2_000f)) },
                R.string.guide_t12_e1, 5_000, Geste.Toucher(pt(110f, 414f), 3_000f), zone(13f, 390f, 386f, 48f),
            ),
            Etape(Ecran("suppr1") { _ -> EcranSuppression1() }, R.string.guide_t12_e2, 5_000, Geste.Toucher(pt(206f, 856f), 3_800f), zone(13f, 95f, 386f, 655f)),
            Etape(
                Ecran("suppr2") { t ->
                    EcranSuppression2(saisie(stringResource(R.string.delete_confirm_word), t, 700f, 110f), saisie("250817", t, 2_400f, 160f))
                },
                R.string.guide_t12_e3, 5_500, Geste.Aucun, zone(13f, 95f, 386f, 240f),
            ),
            Etape(
                Ecran("suppr3") { t -> EcranSuppression3(saisie("Seine-nuit-2026", t, 500f, 60f)) },
                R.string.guide_t12_e4, 5_000, Geste.Toucher(pt(206f, 307f), 3_000f),
            ),
        ),
    )

    // ------------------------------------------------------------------------------------------- 13. Guetteur
    private const val Y_SECU = 520f // défilement qui amène la section Sécurité à l'écran
    private val guetteur = Tutoriel(
        "guetteur", R.string.guide_t13_titre, R.string.guide_t13_resume, R.drawable.guide_couv_13,
        listOf(
            Etape(
                Ecran("reglages-secu") { t -> EcranReglages(defile = Y_SECU * t.between(200f, 1_600f), guetteur = t.after(2_800f)) },
                R.string.guide_t13_e1, 5_500, Geste.Toucher(pt(357f, 558f), 2_800f), zone(13f, 528f, 386f, 60f),
            ),
            Etape(
                Ecran("reglages-secu") { t ->
                    val s = com.spiritua.tessera.guetteur.Sensibilite.entries
                    EcranReglages(defile = Y_SECU, guetteur = true, sensibilite = if (t.after(1_200f) && !t.after(2_800f)) s[1] else s[2])
                },
                R.string.guide_t13_e2, 5_500, Geste.Taper(listOf(pt(206f, 644f), pt(322f, 644f)), 1_200f, 1_600f), zone(20f, 590f, 372f, 86f),
            ),
            Etape(
                Ecran("guetteur") { t -> EcranGuetteur(t.between(900f, 2_600f), t.after(2_700f), t.ms - 2_700f) },
                R.string.guide_t13_e3, 6_500,
            ),
            Etape(
                Ecran("guetteur-point") { _ -> EcranGuetteur(0f, false, 0f) },
                R.string.guide_t13_e4, 5_000, Geste.Montrer(pt(372f, 40f)), zone(376f, 0f, 36f, 26f),
            ),
            Etape(Ecran("guetteur-point") { _ -> EcranGuetteur(0f, false, 0f) }, R.string.guide_t13_e5, 5_000),
        ),
    )

    // ------------------------------------------------------------------------------------------- 14. Anneau
    private val anneau = Tutoriel(
        "anneau", R.string.guide_t14_titre, R.string.guide_t14_resume, R.drawable.guide_couv_14,
        listOf(
            Etape(Ecran("conversations") { _ -> EcranConversations() }, R.string.guide_t14_e1, 5_000, Geste.Toucher(pt(366f, 320f), 3_800f), zone(338f, 284f, 58f, 64f)),
            Etape(Ecran("anneau") { _ -> EcranAnneau(4) }, R.string.guide_t14_e2, 5_000, Geste.Toucher(pt(155f, 530f), 3_800f)),
            Etape(Ecran("petale-choix") { _ -> EcranChoixPetale() }, R.string.guide_t14_e3, 5_000, Geste.Toucher(pt(304f, 575f), 3_800f), zone(12f, 520f, 388f, 110f)),
            Etape(
                Ecran("petale-camera") { t -> EcranAppareilPhoto(if (t.ms in 1_600f..4_800f) (t.ms - 1_600f).toLong() else null) },
                R.string.guide_t14_e4, 6_000, Geste.Glisser(pt(206f, 845f), pt(206f, 845f), 1_600f, 4_800f),
            ),
            Etape(Ecran("anneau") { t -> EcranAnneau(if (t.after(900f)) 5 else 4) }, R.string.guide_t14_e5, 6_000),
            Etape(
                Ecran("anneau-fleur") { t -> if (t.ms < 2_100f) EcranAnneau(5 + (t.ms / 700f).toInt()) else EcranFleurEclose(Accord.AUCUN) },
                R.string.guide_t14_e6, 6_000,
            ),
            Etape(
                Ecran("anneau-fleur") { t -> EcranFleurEclose(if (t.after(3_000f)) Accord.ATTENTE_LUI else Accord.AUCUN) },
                R.string.guide_t14_e7, 6_500, Geste.Toucher(pt(206f, 749f), 3_000f),
            ),
        ),
    )

    // ------------------------------------------------------------------------------------------- 15. Champ de fleurs
    private val champ = Tutoriel(
        "champ", R.string.guide_t15_titre, R.string.guide_t15_resume, R.drawable.guide_couv_15,
        listOf(
            Etape(
                Ecran("champ-monte") { t -> EcranChampMonte(t.between(1_200f, 2_600f)) },
                R.string.guide_t15_e1, 5_000, Geste.Glisser(pt(206f, 843f), pt(206f, 260f), 1_200f, 2_600f),
            ),
            Etape(
                Ecran("champ") { t -> EcranChamp(if (t.ms < 1_000f) 0 else ((t.ms - 1_000f) / 1_500f).toInt() + 1) },
                R.string.guide_t15_e2, 6_000, Geste.Taper(List(3) { pt(310f, 400f) }, 1_000f, 1_500f),
            ),
            Etape(Ecran("champ") { t -> EcranChamp(4, maLuciole = t.after(1_800f)) }, R.string.guide_t15_e3, 5_000, Geste.Toucher(pt(348f, 665f), 1_800f)),
            Etape(
                Ecran("champ") { t -> EcranChamp(4, maLuciole = true, fils = if (t.ms < 1_200f) null else if (t.ms < 3_400f) 1 else 2) },
                R.string.guide_t15_e4, 6_500, Geste.Taper(listOf(pt(348f, 746f), pt(371f, 871f)), 1_200f, 2_200f),
            ),
            Etape(
                Ecran("champ-prive") { t -> EcranChamp(2, amis = false, accord = if (t.after(3_600f)) Accord.AUCUN else Accord.PUBLIQUE) },
                R.string.guide_t15_e5, 6_000, Geste.Toucher(pt(90f, 869f), 3_600f),
            ),
        ),
    )

    val tous: List<Tutoriel> = listOf(compte, proche, message, medias, anneau, champ, retrait, emojis, appels, cercles, bouclier, ambiance, signaler, supprimer, guetteur)

    /** Parcours « Premiers pas » : l'essentiel enchaîné (environ 2 minutes). */
    val premiersPas: List<String> = listOf("proche", "message", "medias", "appels")

    const val PARCOURS = "premiers-pas"

    fun parId(id: String): Tutoriel? = tous.firstOrNull { it.id == id }
}
