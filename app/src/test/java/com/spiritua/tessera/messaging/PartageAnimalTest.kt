package com.spiritua.tessera.messaging

import com.spiritua.tessera.data.Contact
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartageAnimalTest {
    private val c = Contact(uid = "u", handle = "lea", ik = "")

    /** Cas vécu : envoyé à un proche resté sur l'ancienne version, qui l'a ignoré. */
    @Test fun `l image deja envoyee est renvoyee une fois avec la demande`() {
        assertTrue(Messenger.animalAEnvoyer(c.copy(animalEnvoye = "chat-paris"), "chat-paris"))
        assertFalse(Messenger.animalAEnvoyer(c.copy(animalEnvoye = "chat-paris", animalDemande = 1), "chat-paris"))
    }

    @Test fun `un proche qui demande la mienne la recoit, puis le silence`() {
        assertTrue(Messenger.animalAEnvoyer(c.copy(animalEnvoye = null, animalDemande = 1), "chat-paris"))
        assertFalse(Messenger.animalAEnvoyer(c.copy(animalEnvoye = null, animalDemande = 1), ""))
        assertTrue(Messenger.animalAEnvoyer(c.copy(animalEnvoye = "chat-paris", animalDemande = 1), ""))
    }
}
