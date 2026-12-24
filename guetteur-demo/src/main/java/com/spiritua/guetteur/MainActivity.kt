package com.spiritua.guetteur

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.random.Random

private val Inter = FontFamily(Font(R.font.inter_regular), Font(R.font.inter_medium, FontWeight.Medium), Font(R.font.inter_semibold, FontWeight.SemiBold))
private val Serif = FontFamily(Font(R.font.cormorant_garamond_medium, FontWeight.Medium))
private val Ivoire = Color(0xFFF6EEC8); private val Texte = Color(0xFFEFEADB); private val Texte2 = Color(0xFFB3BCCB)
private val Or = Color(0xFFE8C77E); private val Lueur = Color(0xFFD0EC68); private val Danger = Color(0xFFFF8587); private val Nuit3 = Color(0xFF18213A)
private fun corps(c: Color = Texte, t: Int = 16, w: FontWeight = FontWeight.Normal) = TextStyle(fontFamily = Inter, fontSize = t.sp, lineHeight = (t * 1.45).sp, color = c, fontWeight = w)

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { Ecran() }
    }
}

@Composable
private fun Ecran() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var permis by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var refus by remember { mutableStateOf(false) }
    var ouvert by remember { mutableStateOf(false) }
    var releve by remember { mutableStateOf<Releve?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var sens by remember { mutableStateOf(Sensibilite.MOYENNE) }
    var apercu by remember { mutableStateOf(false) }
    val journal = remember { mutableStateListOf<String>() }
    val demander = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> permis = ok; refus = !ok; if (ok) ouvert = true }

    if (ouvert && permis) {
        val oeil = remember { Oeil(context, owner, { r ->
            val avant = releve?.alerte
            if (r.alerte != null && avant == null) journal.add(0, java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.FRANCE).format(java.util.Date()) + " · " + if (r.alerte == Raison.TELEPHONE) "téléphone" else "deuxième visage")
            releve = r
        }, { erreur = it }) }
        DisposableEffect(oeil) { oeil.ouvrir(); onDispose { oeil.fermer(); releve = null } }
        SideEffect { oeil.sensibilite = sens; oeil.apercu = apercu }
    }
    val alerte = releve?.alerte
    val lisible = ouvert && alerte == null

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF0B1222), Color(0xFF080C18), Color(0xFF05070D)))).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Le Guetteur", style = TextStyle(fontFamily = Serif, fontSize = 34.sp, fontWeight = FontWeight.Medium, color = Ivoire))
        Text(when {
            !ouvert -> "Ouvre le message, puis demande à quelqu’un de filmer ton écran."
            alerte == Raison.TELEPHONE -> "Téléphone détecté : tout est rebrouillé."
            alerte == Raison.VISAGE -> "Deuxième visage détecté : tout est rebrouillé."
            releve == null && erreur == null -> "La caméra avant démarre…"
            else -> "Le Guetteur surveille. Tu peux lire."
        }, style = corps(if (alerte != null) Danger else Texte2))
        Message(lisible)
        Bouton(if (ouvert) "Fermer le message" else "Ouvrir le message") {
            if (ouvert) ouvert = false else if (permis) ouvert = true else demander.launch(Manifest.permission.CAMERA)
        }
        if (refus) Text("Sans la caméra, le Guetteur ne voit rien. Autorise-la dans les réglages d’Android, rubrique Applis.", style = corps(Or, 14))
        erreur?.let { Text(it, style = corps(Danger, 14)) }

        val r = releve
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xCC161E32)).border(1.dp, Color(0x1AD6E0F0), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 6.dp)) {
            Ligne("Visages", if (r == null) "–" else "${r.visages.size}", (r?.visages?.size ?: 0) > 1)
            Ligne("Téléphone levé", if (r == null) "–" else if (r.telephones.isNotEmpty()) "oui, ${(r.vue.telephone * 100).toInt()} %" else "non", r?.telephones?.isNotEmpty() == true)
            Ligne("Point infrarouge (essai)", if (r == null) "–" else if (r.vue.infrarouge) "possible" else "non", r?.vue?.infrarouge == true, Or)
        }
        Text("Sensibilité", style = corps(Texte, 16, FontWeight.Medium))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xB8060912)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (s in Sensibilite.entries) Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (s == sens) Nuit3 else Color.Transparent).clickable(role = Role.RadioButton) { sens = s }, Alignment.Center) { Text(s.nom, style = corps(if (s == sens) Ivoire else Texte2, 15, FontWeight.Medium)) }
        }
        Bouton(if (apercu) "Masquer ce qu’il voit" else "Montrer ce qu’il voit", second = true) { apercu = !apercu }
        if (apercu && r?.image != null) {
            val img = r.image
            Box(Modifier.fillMaxWidth().aspectRatio(img.width / img.height.toFloat()).clip(RoundedCornerShape(16.dp))) {
                Image(img.asImageBitmap(), "Image de la caméra avant", Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) {
                    fun cadre(q: android.graphics.RectF, c: Color) = drawRect(c, Offset(q.left * size.width, q.top * size.height), Size(q.width() * size.width, q.height() * size.height), style = Stroke(3.dp.toPx()))
                    r.visages.forEach { cadre(it, Lueur) }; r.telephones.forEach { cadre(it, Danger) }
                }
            }
            Text("Vert : visage. Rouge : téléphone. Analyse en ${r.ms} ms.", style = corps(Texte2, 14))
        }
        if (journal.isNotEmpty()) {
            Text("Alertes", style = corps(Texte, 16, FontWeight.Medium))
            journal.take(6).forEach { Text(it, style = corps(Texte2, 14)) }
        }
        Text("Rien n’est enregistré, et cette appli n’a pas accès à Internet.", style = corps(Texte2, 14))
    }
}

@Composable
private fun Ligne(nom: String, valeur: String, actif: Boolean, couleur: Color = Danger) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(nom, style = corps(), modifier = Modifier.weight(1f))
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (actif) couleur else Color(0xFF3A465C)))
        Text(valeur, style = corps(if (actif) couleur else Texte2, 15, FontWeight.Medium), modifier = Modifier.padding(start = 10.dp).widthIn(min = 82.dp), textAlign = TextAlign.End)
    }
}

@Composable
private fun Bouton(t: String, second: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(27.dp)).background(if (second) Nuit3 else Lueur).clickable(role = Role.Button, onClick = onClick), Alignment.Center) {
        Text(t, style = corps(if (second) Texte else Color(0xFF0E1406), 16, FontWeight.SemiBold))
    }
}

private const val CLAIR = "Le code du portail est changé. On se voit ce soir à 20 h, n’en parle à personne."
private const val ABC = "abcdefghijklmnopqrstuvwxyzéèà"

/** Un message et une photo. Le rebrouillage est immédiat ; le retour à la lecture est progressif. */
@Composable
private fun Message(lisible: Boolean) {
    val p by animateFloatAsState(if (lisible) 1f else 0f, tween(if (lisible) 900 else 90), label = "tri")
    val rang = remember { List(CLAIR.length) { Random(it * 31 + 7).nextFloat() } }
    val faux = remember { CLAIR.mapIndexed { i, c -> if (c == ' ') ' ' else ABC[Random(i * 17 + 3).nextInt(ABC.length)] } }
    val texte = CLAIR.mapIndexed { i, c -> if (rang[i] < p) c else faux[i] }.joinToString("")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(21.dp, 21.dp, 21.dp, 8.dp)).background(Color(0xCC161E32)).border(1.dp, if (lisible) Or.copy(alpha = 0.5f) else Color(0x17D6E0F0), RoundedCornerShape(21.dp, 21.dp, 21.dp, 8.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(texte, style = corps(if (lisible) Texte else Texte2, 17), minLines = 3)
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))) {
            if (p > 0f) Image(painterResource(R.drawable.photo), "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Canvas(Modifier.fillMaxSize()) {
                val c = 14.dp.toPx(); val g = Random(5); var y = 0f
                while (y < size.height) { var x = 0f
                    while (x < size.width) { val teinte = g.nextFloat(); if (g.nextFloat() >= p) drawRect(androidx.compose.ui.graphics.lerp(Color(0xFF14203A), Color(0xFFB79A62), teinte * teinte), Offset(x, y), Size(c + 1, c + 1)); x += c }
                    y += c }
            }
        }
    }
}
