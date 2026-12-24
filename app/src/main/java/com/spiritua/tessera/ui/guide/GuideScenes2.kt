package com.spiritua.tessera.ui.guide

import com.spiritua.tessera.ui.screens.MessageUi
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.spiritua.tessera.R
import com.spiritua.tessera.ui.auth.SetupJournalView
import com.spiritua.tessera.ui.components.Backdrop
import com.spiritua.tessera.ui.components.DangerButton
import com.spiritua.tessera.ui.components.GhostButton
import com.spiritua.tessera.ui.components.GlassCard
import com.spiritua.tessera.ui.components.LField
import com.spiritua.tessera.ui.components.LocalSkyMoment
import com.spiritua.tessera.ui.components.LueurButton
import com.spiritua.tessera.ui.components.NavCapsule
import com.spiritua.tessera.ui.components.SectionTitle
import com.spiritua.tessera.ui.components.SettingRow
import com.spiritua.tessera.ui.components.TField
import com.spiritua.tessera.ui.components.TSwitch
import com.spiritua.tessera.ui.components.TopBar
import com.spiritua.tessera.ui.nuit.CarteListe
import com.spiritua.tessera.ui.nuit.ClesCoffre
import com.spiritua.tessera.ui.nuit.EnTeteRetour
import com.spiritua.tessera.ui.nuit.LigneReglage
import com.spiritua.tessera.ui.nuit.MargeCarte
import com.spiritua.tessera.ui.nuit.Sep
import com.spiritua.tessera.ui.screens.ActiveCallView
import com.spiritua.tessera.ui.screens.AjoutQrView
import com.spiritua.tessera.ui.screens.AppareilUi
import com.spiritua.tessera.ui.screens.CercleUi
import com.spiritua.tessera.ui.screens.CheckRow
import com.spiritua.tessera.ui.screens.CirclesListView
import com.spiritua.tessera.ui.screens.ConstatUi
import com.spiritua.tessera.ui.screens.Constellation
import com.spiritua.tessera.ui.screens.DeletionIntro
import com.spiritua.tessera.ui.screens.DemandeProcheView
import com.spiritua.tessera.ui.screens.DevicesView
import com.spiritua.tessera.ui.screens.IncomingCallView
import com.spiritua.tessera.ui.screens.MembreUi
import com.spiritua.tessera.ui.screens.ProcheEtat
import com.spiritua.tessera.ui.screens.ProcheLigne
import com.spiritua.tessera.ui.screens.ProchesView
import com.spiritua.tessera.ui.screens.ReglagesActions
import com.spiritua.tessera.ui.screens.ReglagesUi
import com.spiritua.tessera.ui.screens.SettingsView
import com.spiritua.tessera.ui.screens.ShieldView
import com.spiritua.tessera.ui.theme.TColors
import com.spiritua.tessera.ui.theme.TType

// =====================================================================================================
// Écrans des démonstrations (2/2) : proches, appels, Cercles, Bouclier, Réglages, signalement, suppression.
// =====================================================================================================

/** Contenu plus haut que l'écran, décalé vers le haut de [defile] dp (défilement piloté par le temps). */
@Composable
fun Defile(defile: Float, hauteur: Dp, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(hauteur)
                .offset { IntOffset(0, (-defile * density).toInt()) },
        ) { content() }
    }
}

// ------------------------------------------------------------------------------------------------- 2. Proches

private fun prochesExemple(nouvelle: Boolean) = buildList {
    if (nouvelle) add(ProcheLigne("n", "Nora Belkacem", "@nora.b", ProcheEtat.VuEnVrai, Color(0xFF2E3B55)))
    add(ProcheLigne("h", "Hugo Lefèvre", "@hugo.lfv", ProcheEtat.VuEnVrai, Color(0xFF45384E)))
    add(ProcheLigne("l", "Léa Martin", "@lea.mtn", ProcheEtat.VuEnVrai, Color(0xFF3B4A3A)))
    add(ProcheLigne("m", "Maman", "@sylvie.r", ProcheEtat.ParPseudo, Color(0xFF4A3B36)))
}

/** « Vos proches » : [demande] carte de demande reçue ; [pseudo] panneau @pseudo ouvert avec la saisie ; [ajoutee] liste finale. */
@Composable
fun EcranProches(demande: Boolean = false, pseudo: String? = null, ajoutee: Boolean = false) {
    val panel: (@Composable ColumnScope.() -> Unit)? = if (pseudo == null) null else { {
        LField(pseudo, {}, label = stringResource(R.string.b2_pseudo_label), placeholder = stringResource(R.string.pseudo_exact))
        Spacer(Modifier.height(13.dp))
        LueurButton(stringResource(R.string.envoyer_demande), Modifier.fillMaxWidth(), enabled = pseudo.length >= 3) {}
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.b2_pseudo_aide), style = TType.Aide)
    } }
    ProchesView(
        proches = prochesExemple(ajoutee),
        onScanQr = {}, onPseudo = {}, onProche = {}, onBack = {},
        bottomSpace = 34.dp,
        demandes = {
            if (demande) DemandeProcheView(
                "nora.b", viaQr = true, busy = false, error = null, onAccept = {}, onRefuse = {},
                modifier = Modifier.padding(bottom = 13.dp), teinte = Color(0xFF2E3B55),
            )
        },
        pseudoPanel = panel,
    )
}

/** QR fictif de même forme qu'un vrai QR de contact (contenu sans valeur). */
const val QR_EXEMPLE = "TESSERA2|k3Xw9QpL2mVb7RtY5nZc8HdF4sJa|camille_r|A1b2C3d4E5f6G7h8I9j0K1l2M3n4O5p6Q7r8S9t0U1v2|0|w3X4y5Z6a7B8c9D0e1F2gw"

@Composable
fun EcranMonQr(secondes: Int) {
    AjoutQrView(handle = "camille_r", payload = QR_EXEMPLE, secondsLeft = secondes, hidden = false, onShowAgain = {}, onBack = {}, onScan = {})
}

// ------------------------------------------------------------------------------------------------- 7. Appels

@Composable
fun EcranAppel(mots: Boolean, statut: String, muet: Boolean = false, hautParleur: Boolean = true) {
    ActiveCallView(
        name = "Léa Martin", status = statut, live = mots,
        words = if (mots) listOf(stringResource(R.string.guide_ex_mot1), stringResource(R.string.guide_ex_mot2), stringResource(R.string.guide_ex_mot3), stringResource(R.string.guide_ex_mot4)) else emptyList(),
        muted = muet, speakerOn = hautParleur, cameraOn = false, note = null, ended = false,
        onReduce = {}, onMute = {}, onSpeaker = {}, onCamera = {}, onMessage = {}, onHangUp = {}, onClose = {},
    )
}

@Composable
fun EcranAppelEntrant() {
    IncomingCallView(
        name = "Léa Martin", handle = "@lea.mtn", video = false, note = null,
        replies = listOf(stringResource(R.string.b2_reponse_rappelle), stringResource(R.string.b2_reponse_ecris_moi)), onReply = {},
        onReject = {}, onAccept = {},
    )
}

// ------------------------------------------------------------------------------------------------- 8. Cercles

private fun m(i: String, c: Long) = MembreUi(i, Color(c))

@Composable
fun EcranCercles() {
    Box(Modifier.fillMaxSize()) {
        CirclesListView(
            circles = listOf(
                CercleUi("bat", "Les Batignolles", listOf(m("H", 0xFF6E5A80), m("N", 0xFF46608A), m("L", 0xFF5E7A58), m("C", 0xFF5E5080)), stringResource(R.string.guide_ex_cercle1), vault = 3 to 5),
                CercleUi("roux", "Famille Roux", emptyList(), stringResource(R.string.guide_ex_cercle2)),
                CercleUi("atelier", "Atelier céramique", emptyList(), stringResource(R.string.guide_ex_cercle3)),
            ),
            invitedCount = 0, subtitle = stringResource(R.string.b3_cercles_sous_titre, 3, 8), canCreate = true,
            onBack = null, onOpen = {}, onNew = {},
        )
        NavCapsule(current = "cercles", onTab = {}, onSeal = {}, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

/** Coffre à plusieurs clés : cinq membres, [parts] parts données ; [k] nécessaires. Le cadenas s'ouvre à k. */
@Composable
fun EcranCoffre(parts: Int, k: Int = 3, n: Int = 5, serveur: Boolean = false) {
    Backdrop {
        Column(Modifier.fillMaxSize()) {
            EnTeteRetour(stringResource(R.string.coffre_sami), stringResource(R.string.coffre_plusieurs_cles_sur, k, n), onBack = {})
            Column(Modifier.padding(horizontal = MargeCarte).padding(top = 21.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                GlassCard(Modifier.fillMaxWidth(), reflet = true, padding = 21.dp) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Constellation(
                            listOf(m("S", 0xFF6E5A80), m("C", 0xFF5E5080), m("N", 0xFF46608A), m("L", 0xFF5E7A58), m("H", 0xFF7A5E52)),
                            box = 220.dp,
                        )
                        Spacer(Modifier.height(13.dp))
                        ClesCoffre(parts.coerceAtMost(n), n, stringResource(R.string.coffre_plusieurs_cles_sur, parts, n))
                        Spacer(Modifier.height(13.dp))
                        val etat = when {
                            parts >= k -> stringResource(R.string.coffre_peut_ouvrir, stringResource(R.string.coffre_sami))
                            parts > 0 -> stringResource(R.string.cle_fausse_avec_parts_coffre, parts)
                            else -> stringResource(R.string.cle_coffre_est_decoupee_parts, n, k - 1)
                        }
                        Text(etat, style = TType.T13.copy(color = if (parts >= k) TColors.Lueur else TColors.Texte2), modifier = Modifier.fillMaxWidth())
                    }
                }
                if (serveur) {
                    Spacer(Modifier.height(13.dp))
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.cle_coffre_ete_decoupee_5), style = TType.T13)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------- 9. Bouclier

@Composable
fun EcranBouclier(confirmer: Boolean = false, retire: Boolean = false) {
    Box(Modifier.fillMaxSize()) {
        ShieldView(
            heroTitle = stringResource(R.string.b3_tout_est_scelle),
            heroDetail = stringResource(R.string.b3_rien_a_faire),
            checks = listOf(
                ConstatUi(stringResource(R.string.b3_chiffrement_bout_en_bout), "Signal"),
                ConstatUi(stringResource(R.string.captures_enregistrement_bloques)),
                ConstatUi(stringResource(R.string.b3_verrouillage_sortie)),
                ConstatUi(stringResource(R.string.b3_code_empreinte)),
                ConstatUi(stringResource(R.string.b3_efface_24h), stringResource(R.string.b3_partout), clock = true),
            ),
            devices = {
                DevicesView(
                    devices = buildList {
                        add(AppareilUi("Pixel 8", stringResource(R.string.guide_ex_ce_telephone), current = true))
                        if (!retire) add(AppareilUi("Galaxy Tab S9", stringResource(R.string.appareil_lie, "2"), current = false, tablet = true, confirming = confirmer, onRevoke = {}))
                    },
                    note = null, canLink = true, onLink = {}, info = null,
                )
            },
        )
        NavCapsule(current = "bouclier", onTab = {}, onSeal = {}, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

/** Lier un appareil (téléphone principal) : QR de liaison et consignes. */
@Composable
fun EcranLier() {
    Backdrop {
        Column(Modifier.fillMaxSize()) {
            TopBar(stringResource(R.string.lier_appareil), stringResource(R.string.tablette_ou_2e_telephone_face), onBack = {})
            Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.n1_sur_nouvel_appareil_connecte), style = TType.T13)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.n2_scanne_ce_qr_avec), style = TType.T13)
                }
                Spacer(Modifier.height(21.dp))
                QrDessin(QR_EXEMPLE + "|lien", Modifier.size(250.dp).clip(RoundedCornerShape(21.dp)).background(TColors.Ivoire).padding(16.dp))
                Spacer(Modifier.height(13.dp))
                Text(stringResource(R.string.ne_montre_personne_autre_il), style = TType.Aide, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(21.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.il_recoit_desormais_nouveaux_messages), style = TType.T13)
                }
            }
        }
    }
}

/** QR dessiné (zxing), modules encre sur ivoire. */
@Composable
fun QrDessin(contenu: String, modifier: Modifier = Modifier) {
    val matrix = remember(contenu) {
        runCatching {
            QRCodeWriter().encode(contenu, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0))
        }.getOrNull()
    }
    Canvas(modifier) {
        val mtx = matrix ?: return@Canvas
        val cell = size.minDimension / mtx.width
        for (y in 0 until mtx.height) for (x in 0 until mtx.width) {
            if (mtx.get(x, y)) drawRect(TColors.Encre, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

/** Journal de diagnostic (Réglages) au-dessus d'un voile. */
@Composable
fun EcranJournal() {
    Backdrop {
        Box(Modifier.fillMaxSize().background(Color(0x9E03050A)), contentAlignment = Alignment.Center) {
            Box(Modifier.padding(horizontal = 21.dp)) {
                SetupJournalView(text = stringResource(R.string.guide_ex_journal), copied = false, onCopy = {}, onClear = {}, onClose = {})
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------- 10. Réglages

/** Section Ambiance pilotée par la démonstration (les vraies préférences ne sont jamais modifiées). */
@Composable
fun AmbianceDemo(ciel: Boolean, parallaxe: Boolean, vibrations: Boolean) {
    CarteListe {
        LigneReglage(stringResource(R.string.np_ciel_vivant), stringResource(R.string.np_ciel_vivant_detail), trailing = { TSwitch(ciel, {}) })
        Sep()
        LigneReglage(stringResource(R.string.np_parallaxe), stringResource(R.string.np_parallaxe_detail), trailing = { TSwitch(parallaxe, {}, enabled = ciel) })
        Sep()
        LigneReglage(stringResource(R.string.np_vibrations), trailing = { TSwitch(vibrations, {}) })
        Sep()
        LigneReglage(stringResource(R.string.b3_reduire_animations), stringResource(R.string.b3_reduire_animations_detail), trailing = { TSwitch(false, {}, enabled = false) })
    }
}

@Composable
fun EcranReglages(ciel: Boolean = true, parallaxe: Boolean = true, vibrations: Boolean = true, defile: Float = 0f, guetteur: Boolean = false, sensibilite: com.spiritua.tessera.guetteur.Sensibilite = com.spiritua.tessera.guetteur.Sensibilite.HAUTE) {
    Defile(defile, 2600.dp) {
        SettingsView(
            ui = ReglagesUi(
                name = "camille_r", subtitle = "@camille_r",
                readVisible = true, shorthand = false, peek = true, biometric = true, wipeOnFails = false, relayOnly = null,
                mutedCount = 1, devicesCount = 2, version = "1.0", guetteur = guetteur, guetteurSensibilite = sensibilite,
            ),
            a = ReglagesActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
            ambiance = { AmbianceDemo(ciel, parallaxe, vibrations) },
            language = { com.spiritua.tessera.ui.screens.LanguageSetting() },
            fastDelivery = { LigneReglage(stringResource(R.string.livraison_rapide), stringResource(R.string.desactivee_verification_toutes_15_min), trailing = { TSwitch(false, {}) }) },
            confirmWipe = false, onConfirmWipe = {},
        )
    }
}

/** Ciel de la liste des conversations à l'heure [heure] (crépuscule, nuit, aube). */
@Composable
fun EcranCiel(heure: Float, lune: Float) {
    val base = LocalSkyMoment.current ?: CielGuide
    CompositionLocalProvider(LocalSkyMoment provides base.copy(hour = heure, moonAge = lune)) { EcranConversations() }
}

// ------------------------------------------------------------------------------------------------- 11. Signalement

/** Écran de signalement (mêmes éléments que ReportScreen), défilé de [defile] dp. */
@Composable
fun EcranSignalement(coches: Int, motif: Int, bloquer: Boolean, defile: Float) {
    val name = "@theo.g"
    val motifs = listOf(R.string.spam, R.string.harcelement, R.string.contenu_illegal, R.string.usurpation_identite, R.string.mise_danger_mineur, R.string.autre_2)
    val types = listOf(R.string.texte, R.string.photo, R.string.vocal)
    Backdrop {
        Defile(defile, 1500.dp) {
            Column(Modifier.fillMaxSize()) {
                TopBar(stringResource(R.string.signaler, name), stringResource(R.string.tu_choisis_ce_moderation_verra), onBack = {})
                Column(Modifier.padding(horizontal = 20.dp)) {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.comment_ca_marche), style = TType.Heading)
                        Text(
                            stringResource(R.string.personne_chez_luciole_ne_peut) + stringResource(R.string.puis_rescelles_pour_seule_cle) +
                                stringResource(R.string.n10_signalements_par_24_h),
                            style = TType.Body,
                        )
                    }
                    SectionTitle(stringResource(R.string.messages_joints_10, coches))
                    types.forEachIndexed { i, t ->
                        CheckRow(i < coches, {}, "${i + 1}. ${stringResource(t)} · 23/12 ${21 + i}:1${i}")
                    }
                    SectionTitle(stringResource(R.string.motif))
                    motifs.forEachIndexed { i, r -> CheckRow(motif == i, {}, stringResource(r)) }
                    Spacer(Modifier.height(8.dp))
                    GlassCard(Modifier.fillMaxWidth()) {
                        SettingRow(stringResource(R.string.bloquer_aussi, name), stringResource(R.string.nouvelle_cle_boite_il_ne), trailing = { TSwitch(bloquer, {}) })
                    }
                    Spacer(Modifier.height(14.dp))
                    DangerButton(stringResource(R.string.envoyer_signalement), Modifier.fillMaxWidth()) {}
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------- 12. Suppression

@Composable
private fun EnTeteSuppression(step: Int, content: @Composable ColumnScope.() -> Unit) {
    Backdrop {
        Column(Modifier.fillMaxSize()) {
            EnTeteRetour(stringResource(R.string.supprimer_mon_compte), stringResource(R.string.action_definitive_etape_sur_3, "$step"), onBack = {})
            Column(Modifier.padding(horizontal = MargeCarte).padding(top = 13.dp), content = content)
        }
    }
}

@Composable
fun EcranSuppression1() = EnTeteSuppression(1) { DeletionIntro(onLegal = {}, onContinue = {}) }

@Composable
fun EcranSuppression2(mot: String, code: String) = EnTeteSuppression(2) {
    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.confirme_deux_fois), style = TType.T26)
        Text(stringResource(R.string.ecris_supprimer_majuscules_puis_code), style = TType.T13, modifier = Modifier.padding(top = 5.dp))
        Spacer(Modifier.height(13.dp))
        TField(mot, {}, stringResource(R.string.delete_confirm_word))
        Spacer(Modifier.height(8.dp))
        TField(code, {}, stringResource(R.string.code_secret), password = true)
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GhostButton(stringResource(R.string.annuler), Modifier.weight(1f)) {}
        DangerButton(stringResource(R.string.valider), Modifier.weight(1f)) {}
    }
}

@Composable
fun EcranSuppression3(motDePasse: String) = EnTeteSuppression(3) {
    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.derniere_verification), style = TType.T26)
        Text(stringResource(R.string.saisis_mot_passe_luciole_pour), style = TType.Body)
        Spacer(Modifier.height(10.dp))
        TField(motDePasse, {}, stringResource(R.string.mot_passe), password = true)
    }
    Spacer(Modifier.height(12.dp))
    DangerButton(stringResource(R.string.supprimer_definitivement), Modifier.fillMaxWidth()) {}
}

// ------------------------------------------------------------------------------------------------- 13. Guetteur

/**
 * Un message ouvert ; un téléphone se lève pour filmer ([leve] 0..1) ; à [alerte], tout se remélange
 * ([depuisAlerte] ms) et l'annonce s'affiche.
 */
@Composable
fun EcranGuetteur(leve: Float, alerte: Boolean, depuisAlerte: Float) {
    val etape = if (alerte) (2300f - depuisAlerte * 2.6f).coerceAtLeast(0f) else 2300f
    val clair = stringResource(R.string.guide_ex_secret)
    val fini = alerte && etape <= 0f
    val m = MessageUi("g1", false, com.spiritua.tessera.data.Kind.TEXT, com.spiritua.tessera.domain.ReadMode.MURMURE, Demo.at(22, 41), opened = true, cipher = Demo.chiffre(1, 180), canOpen = true, clair = if (fini) null else clair, secondes = 24, etapeTri = etape)
    Box(Modifier.fillMaxSize()) {
        EcranConversation(listOf(m), Demo.at(22, 42))
        // Le téléphone de quelqu'un d'autre, vu de dos, qui se lève face à l'écran.
        Box(
            Modifier.align(Alignment.TopCenter).offset(x = 60.dp, y = (930f - 560f * leve).dp).rotate(-7f).size(190.dp, 392.dp)
                .clip(RoundedCornerShape(30.dp)).background(Color(0xFF23262E)).border(2.dp, Color(0xFF565C69), RoundedCornerShape(30.dp)),
        ) {
            Column(Modifier.padding(16.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF14161B)).padding(9.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(2) { Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF05060A)).border(2.dp, Color(0xFF6D7482), CircleShape), Alignment.Center) { Box(Modifier.size(12.dp).clip(CircleShape).background(Color(0xFF2A3A5C))) } }
            }
        }
        if (alerte) Text(
            stringResource(R.string.guetteur_alerte_telephone), style = TType.Body.copy(color = TColors.Texte), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 268.dp, start = 24.dp, end = 24.dp).clip(RoundedCornerShape(21.dp)).background(TColors.Nuit3)
                .border(1.dp, TColors.FiletVerre, RoundedCornerShape(21.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
        )
        // Point vert d'Android : la caméra est allumée.
        Box(Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 12.dp).size(10.dp).clip(CircleShape).background(Color(0xFF35C759)))
    }
}
