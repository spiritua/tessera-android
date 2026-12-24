package com.spiritua.tessera.calls

import com.spiritua.tessera.messaging.Messenger
import com.spiritua.tessera.messaging.SealedContent
import com.spiritua.tessera.transport.Transport

/** Ce que le moteur d'appel attend de la messagerie : envoyer un signal scellé, nommer un contact, écouter la boîte. */
interface CanalAppel {
    val enLigne: Boolean
    suspend fun envoyer(uid: String, signal: SealedContent): Result<Unit>
    fun nom(uid: String): String
    /** Écoute la boîte jusqu'à annulation (la réponse doit arriver même appli verrouillée). */
    suspend fun ecouter()
}

/** Canal réel : messages scellés Signal. */
class CanalMessagerie(private val messenger: Messenger, private val transport: Transport) : CanalAppel {
    override val enLigne: Boolean get() = transport.isRemote
    override suspend fun envoyer(uid: String, signal: SealedContent) = messenger.sendCallSignal(uid, signal)
    override fun nom(uid: String) = messenger.displayName(uid)
    override suspend fun ecouter() {
        transport.inbox().collect { items -> runCatching { messenger.processInbox(items) } }
    }
}
