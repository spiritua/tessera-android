package com.spiritua.tessera.security

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest

/**
 * Demande au clavier du téléphone de ne rien apprendre de ce qui est tapé dans Luzelle (dictionnaire personnel, copie
 * dans le cloud du clavier). Posé à la racine : tous les champs, présents et à venir, en héritent. C'est une demande :
 * Gboard et SwiftKey la suivent, un clavier malveillant n'y est pas tenu.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ClavierDiscret(contenu: @Composable () -> Unit) {
    InterceptPlatformTextInput(
        interceptor = { demande, suite ->
            suite.startInputMethod(object : PlatformTextInputMethodRequest {
                override fun createInputConnection(outAttributes: EditorInfo): InputConnection =
                    demande.createInputConnection(outAttributes).also { sansApprentissage(outAttributes) }
            })
        },
        content = contenu,
    )
}

internal fun sansApprentissage(e: EditorInfo) { e.imeOptions = e.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING }
