package com.spiritua.tessera.intrusion


import com.spiritua.tessera.crypto.CryptoEngine
import com.spiritua.tessera.data.*
import com.spiritua.tessera.devices.*
import com.spiritua.tessera.messaging.*
import com.spiritua.tessera.security.*
import com.spiritua.tessera.transport.*
import kotlinx.coroutines.flow.*
import java.security.MessageDigest
import java.util.*

/** Banc du test d’intrusion du 28 décembre 2026 : vrais Messenger, MessageService et DeviceManager, faux serveur obéissant à l’attaquant. */
internal val b64=Base64.getEncoder()
internal fun rnd(n:Int)=ByteArray(n).also{java.security.SecureRandom().nextBytes(it)}
internal object NoHw:HardwareCipher{override fun encrypt(plain:ByteArray,aad:ByteArray)=ByteArray(12)+plain+ByteArray(16);override fun decrypt(blob:ByteArray,aad:ByteArray)=blob.copyOfRange(12,blob.size-16)}
/** Faux Signal fidèle sur ce qui compte : TOFU, remplacement de clé accepté en réception, session par adresse, message à usage unique. */
internal class Moteur(val dev:()->Int={1}):CryptoEngine{
  val mine=rnd(32)+byteArrayOf(5); val pairs=HashMap<String,ByteArray>(); val cur=HashMap<String,String>(); val sids=HashMap<String,HashSet<String>>(); val vus=HashSet<String>(); val recu=HashSet<String>(); var n=0
  private fun a(p:String,d:Int)="$p.$d"
  override fun ensureIdentity()=Unit; override fun hasIdentity()=true
  override fun publicBundle()=CryptoEngine.PublicBundle(1,dev(),mine,1,ByteArray(33),ByteArray(64),1,ByteArray(1568),ByteArray(64))
  override fun generateOneTimePreKeys(count:Int)=CryptoEngine.OneTimeKeys(emptyList(),emptyList()); override fun fingerprint()=""
  override fun hasSession(peerId:String,deviceId:Int)=a(peerId,deviceId) in cur
  override fun startSession(peerId:String,bundle:CryptoEngine.PublicBundle){val s=UUID.randomUUID().toString();val k=a(peerId,bundle.deviceId);pairs[k]=bundle.identityKey;cur[k]=s;sids.getOrPut(k){HashSet()}+=s;recu-=k}
  override fun encrypt(peerId:String,plaintext:ByteArray,deviceId:Int):CryptoEngine.Envelope{val k=a(peerId,deviceId);val s=cur.getValue(k);val t=if(k in recu)2 else 3;return CryptoEngine.Envelope(t,mine+"$s|%08d".format(n++).toByteArray()+plaintext)}
  override fun decrypt(peerId:String,envelope:CryptoEngine.Envelope,deviceId:Int):ByteArray{val k=a(peerId,deviceId);val h=String(envelope.body,33,45);val s=h.substringBefore('|');val id=envelope.body.copyOf(33);check(vus.add(b64.encodeToString(id)+h)){"rejeu"}
    if(envelope.type==3){pairs[k]=id;cur[k]=s;sids.getOrPut(k){HashSet()}+=s}else check(s in sids[k].orEmpty()&&pairs[k].contentEquals(id)){"pas de session"};recu+=k;return envelope.body.copyOfRange(78,envelope.body.size)}
  override fun sealTo(recipientIdentityKey:ByteArray,plain:ByteArray)=recipientIdentityKey+plain
  override fun openSealed(sealed:ByteArray):ByteArray{require(sealed.copyOf(33).contentEquals(mine));return sealed.copyOfRange(33,sealed.size)}
  private fun sg(k:ByteArray,m:ByteArray)=MessageDigest.getInstance("SHA-512").digest(k+m)
  override fun sign(message:ByteArray)=sg(mine,message); override fun verify(identityKey:ByteArray,message:ByteArray,signature:ByteArray)=sg(identityKey,message).contentEquals(signature)
  override fun peerIdentity(peerId:String)=pairs[a(peerId,1)]; override fun peerIdentityChanged(peerId:String)=false
  override fun trustPeerIdentity(peerId:String,identityKey:ByteArray){val k=a(peerId,1);if(pairs[k]!=null&&!pairs[k].contentEquals(identityKey))cur.remove(k);pairs[k]=identityKey}
  override fun preKeyMessageIdentity(body:ByteArray)=body.copyOf(33); override fun safetyNumber(myId:String,peerId:String,peerIdentityKey:ByteArray)=""; override fun wipe()=Unit
  override fun deviceIdentity(peerId:String,deviceId:Int)=pairs[a(peerId,deviceId)]; override fun resetDevice(peerId:String,deviceId:Int){pairs.remove(a(peerId,deviceId));cur.remove(a(peerId,deviceId))}
}
internal class Serveur{val cles=HashMap<String,ByteArray>();val pseudos=HashMap<String,String>()
  /** Triés par identifiant : ordre par défaut de Firestore quand la requête n'a pas d'orderBy. */
  val boites=HashMap<String,TreeMap<String,InboxItem>>();val demandes=HashMap<String,TreeMap<String,InboxItem>>();val envois=HashMap<String,Int>();val listes=HashMap<String,RemoteList>()
  fun boite(u:String)=boites.getOrPut(u){TreeMap()};fun dem(u:String)=demandes.getOrPut(u){TreeMap()}
  fun fenetre(u:String)=boite(u).values.sortedByDescending{it.sentAt}.take(Schema.INBOX_LIMIT.toInt()); fun fenetreDem(u:String)=dem(u).values.sortedByDescending{it.sentAt}.take(Schema.REQUEST_LIST_LIMIT.toInt())}
internal class Net(val s:Serveur,val moi:String,val boite:()->String={moi}):Transport by LocalDemoTransport(){
  override val isRemote=true; override fun qrSlot()=0
  override suspend fun fetchIdentityKey(uid:String)=s.cles[uid]; override suspend fun compteSansCles(uid:String)=uid !in s.cles; override suspend fun lookupHandle(handle:String)=s.pseudos[handle]
  override suspend fun fetchKeys(uid:String)=s.cles[uid]?.let{CryptoEngine.PublicBundle(1,1,it,1,ByteArray(33),ByteArray(64),1,ByteArray(1568),ByteArray(64))}
  fun u(){s.envois[moi]=(s.envois[moi]?:0)+1}
  override suspend fun send(toUid:String,accessKey:ByteArray,envelope:ByteArray,retractHash:ByteArray):Result<String>{u();val id=Ids.random();s.boite(toUid)[id]=InboxItem(id,envelope,System.currentTimeMillis(),"s");return Result.success(id)}
  override suspend fun deleteFromInbox(messageId:String):Result<Unit>{s.boite(boite()).remove(messageId);return Result.success(Unit)}
  override suspend fun sendContactRequest(toUid:String,envelope:ByteArray):Result<Unit>{u();val id=Ids.random();s.dem(toUid)[id]=InboxItem(id,envelope,System.currentTimeMillis(),"s");return Result.success(Unit)}
  override suspend fun deleteContactRequest(requestId:String):Result<Unit>{s.dem(moi).remove(requestId);return Result.success(Unit)}
  override suspend fun sendQrContactRequest(toUid:String,envelope:ByteArray,slot:Int,token:String):Result<Unit>{u();val h=ContactQr.tokenHash(token);s.dem(toUid)[h]=InboxItem(h,envelope,System.currentTimeMillis(),"s",token);return Result.success(Unit)}
  override suspend fun publishQrToken(slot:Int,tokenHash:String)=Result.success(0L)
}
internal class Tel(val s:Serveur,val uid:String,val pseudo:String,publier:Boolean=true,val dev:Int=1){
  val dir=java.nio.file.Files.createTempDirectory("att").toFile(); fun f(n:String)=EncryptedFileStore(dir.resolve(n),n,null,NoHw)
  val c=Moteur{dev}; val compte=AccountStore(f("c")).also{a->a.update{it.copy(uid=uid,handle=pseudo)}}; val fv=f("v"); val vault=VaultRepository(fv)
  val net=Net(s,uid,{if(dev==1)uid else "$uid/d$dev"}); val svc=MessageService(c,net,{uid},{dev}); val bk=f("b").also{it.put(Messenger.ACCESS_KEY,rnd(32))}
  var q:String?=null; val m=Messenger(c,net,svc,vault,compte,bk,Quarantine({q},{q=it})){Result.success(Unit)}
  init{if(publier){s.cles[uid]=c.mine;s.pseudos[pseudo]=uid}}
  fun ami(o:Tel,v:Boolean=false)=vault.upsertContact(Contact(o.uid,o.pseudo,b64.encodeToString(o.c.mine),b64.encodeToString(ByteArray(32)),Contact.ACTIVE,verified=v))
  suspend fun relever()=m.processInbox(s.fenetre(if(dev==1)uid else "$uid/d$dev")); suspend fun demandes()=m.processRequests(s.fenetreDem(uid))
  suspend fun texte(o:Tel)=vault.conversation(o.uid).filter{!it.fromMe}.map{String(m.openPayload(it).getOrThrow())}
  /** Client modifié : contenu quelconque, identifiant de document choisi. */
  suspend fun brut(v:Tel,x:SealedContent,id:String=Ids.random(),boite:String=v.uid){if(!c.hasSession(v.uid))c.startSession(v.uid,v.c.publicBundle());net.u();s.boite(boite)[id]=InboxItem(id,svc.seal(v.uid,x,v.c.mine),System.currentTimeMillis(),"s")}
}
internal fun sc(k:String,t:String?=null)=SealedContent(Ids.random(),k,t,sentAt=System.currentTimeMillis())
