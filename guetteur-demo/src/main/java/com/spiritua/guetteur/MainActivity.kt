package com.spiritua.guetteur

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.spiritua.tessera.guetteur.Detecteur
import com.spiritua.tessera.guetteur.Oeil
import com.spiritua.tessera.guetteur.Sensibilite

/** Autotest du moteur de Luzelle (mêmes sources, même R8) sur des images connues, puis caméra. */
class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val v = TextView(this).apply { textSize = 18f; setPadding(40, 200, 40, 40) }
        setContentView(v)
        fun dire(s: String) { Log.i("GUETTEUR", s); runOnUiThread { v.append(s + "\n") } }
        Thread {
            try {
                val d = Detecteur(this)
                val duree = LongArray(6)
                for (n in listOf("tel", "duo", "astro", "vide")) {
                    val i = BitmapFactory.decodeStream(assets.open("essai/$n.png"))
                    val t = SystemClock.elapsedRealtime()
                    val tel = d.telephone(i); val vis = d.visages(i)
                    dire("AUTOTEST $n telephone=%.3f visages=%s ms=%d".format(java.util.Locale.US, tel, vis.joinToString { "%.3f".format(java.util.Locale.US, it) }, SystemClock.elapsedRealtime() - t))
                }
                d.close()
                runOnUiThread {
                    Oeil(this, this, Sensibilite.HAUTE, { dire("ALERTE $it") }, { dire("ERREUR CAMERA") }).ouvrir()
                    v.postDelayed({ dire("CAMERA 8 s sans erreur") }, 8000)
                }
            } catch (e: Throwable) { dire("ECHEC $e") }
        }.start()
    }
}
