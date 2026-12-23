package com.spiritua.tessera.security

import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.spiritua.tessera.R
import com.spiritua.tessera.TesseraApp
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/**
 * Biométrie forte (classe 3 : empreinte ou visage certifié) via androidx.biometric, AVEC
 * BiometricPrompt.CryptoObject (AUD-16) : la réussite n'est acceptée que si le matériel a réellement
 * autorisé la clé biométrique (Keystore, authentification à chaque usage) à déchiffrer la clé du
 * coffre local ([VaultKeys]). Un « succès » injecté par instrumentation ne déchiffre rien.
 *
 * - Clé biométrique déjà inscrite : déchiffrement de l'enveloppe de la clé du coffre.
 * - Pas encore inscrite (création du code, mise à jour) : inscription, qui exige elle aussi une
 *   authentification réelle (la clé ne chiffre qu'après la biométrie) ; coffre ouvert requis.
 * - Empreinte ajoutée depuis : clé invalidée par Android → enveloppe effacée, échec ; elle est
 *   refaite après le code ([invalidated] permet d'afficher la raison).
 */
object BiometricGate {

    /** Vrai si la dernière tentative a trouvé la clé invalidée (nouvelle empreinte enregistrée). */
    @Volatile var invalidated: Boolean = false
        private set

    fun isAvailable(activity: FragmentActivity): Boolean =
        BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    private fun keys(activity: FragmentActivity): VaultKeys = (activity.application as TesseraApp).container.vaultKeys

    /** La biométrie peut-elle être demandée maintenant (inscrite, ou coffre ouvert pour l'inscrire) ? */
    fun canPrompt(activity: FragmentActivity): Boolean {
        val k = keys(activity)
        return isAvailable(activity) && (k.hasBioWrap || k.isUnlocked)
    }

    /**
     * Affiche l'invite biométrique système.
     * @param onResult true seulement si la clé matérielle a été réellement débloquée.
     */
    fun prompt(activity: FragmentActivity, onResult: (Boolean) -> Unit) {
        val keys = keys(activity)
        val wrap = keys.bioWrap()
        val prepared: Pair<Cipher, Boolean>? = try {
            if (wrap != null) {
                val key = KeystoreVault.bioKey(create = false)
                if (key == null) {
                    keys.dropBio()
                    null
                } else {
                    val c = Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, wrap.first))
                    c to false
                }
            } else if (!keys.isUnlocked) {
                null
            } else {
                KeystoreVault.deleteBioKey()
                val key = KeystoreVault.bioKey(create = true)
                if (key == null) null else Cipher.getInstance("AES/GCM/NoPadding").also { it.init(Cipher.ENCRYPT_MODE, key) } to true
            }
        } catch (e: KeyPermanentlyInvalidatedException) {
            // Empreinte ou visage ajouté : l'ancienne clé ne vaut plus rien (refaite après le code).
            invalidated = true
            keys.dropBio()
            KeystoreVault.deleteBioKey()
            null
        } catch (e: Exception) {
            null
        }
        if (prepared == null) {
            onResult(false)
            return
        }
        val (cipher, enrolling) = prepared
        if (!enrolling) invalidated = false
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val c = result.cryptoObject?.cipher
                    if (c == null) { onResult(false); return }
                    val ok = runCatching {
                        if (enrolling) {
                            val dk = keys.key() ?: return@runCatching false
                            val ct = c.doFinal(dk)
                            keys.saveBioWrap(c.iv, ct)
                            invalidated = false
                            true
                        } else {
                            keys.acceptBio(c.doFinal(wrap!!.second))
                        }
                    }.getOrDefault(false)
                    onResult(ok)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onResult(false)
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.biometric_title))
            .setSubtitle(activity.getString(R.string.biometric_subtitle))
            .setNegativeButtonText(activity.getString(R.string.biometric_cancel))
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setConfirmationRequired(false)
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }
}
