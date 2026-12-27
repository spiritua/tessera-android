# Luzelle Privacy Policy

> **Draft document — to be reviewed by a lawyer before publication.**
> Version 0.9, 27 December 2026 (Rings and flowers; name Luzelle, formerly Luciole and Tessera; location sent on request; edited messages and the version kept for a report; "typing"; optional encrypted backup; Metered call relay, off at launch; Circles of up to 13 people, with attachments and polls; evidence attached to reports and signed messages; Cloud Functions server functions and STUN servers for calls; automatic server-side deletion). The French version prevails in case of discrepancy.

## 1. In one minute

- **We cannot read your messages.** Text, images, voice notes, files and calls are end-to-end encrypted on your phone (Signal protocol). Only you and your recipients have the keys. The only exception: messages that a recipient chooses to attach to a report (section 3.5).
- **We collect the minimum**: your e-mail address, your @handle, your public keys and technical metadata (who writes to which mailbox, when, approximate size).
- **No phone number, no address book, no location tracking, no advertising, no analytics.** Your location is read only if you send it yourself in a message, once; it leaves sealed and we never receive it in clear (section 3.10).
- **Every message disappears within 24 hours at most.** Only the petals of a Ring last a little longer: up to 48 hours, on the phones only (section 3).
- **Optional backup of your contacts**: if you turn it on, it is encrypted with a key that only you hold; we cannot read it (section 3.9).
- **Hosting**: Google Firebase. The database is in Europe (region "eur3"); Google's sign-in service (Firebase Authentication) processes data in the United States.

## 2. Controller

Boris Arnaud TABWE ESSOME, private individual, publisher of the Luzelle app.
Contact for any question about your data: **borisessome16@gmail.com**.

## 3. Data we process

### 3.1 Your account (Firebase Authentication)

- e-mail address and its verification status;
- password, stored only as a hash by Google (the Publisher never knows it);
- technical account identifier, creation and last sign-in dates;
- IP address and browser/device information ("user agent") logged by Google at sign-in;
- if Google sign-in is offered and you choose it: your e-mail address and, where applicable, the name and photo of your Google account, sent by Google.

### 3.2 Your profile and directory entry (Cloud Firestore)

- your @handle, your "I am 15 or older" declaration and the profile creation date;
- the @handle → account identifier mapping. Any signed-in user who knows your exact @handle can look it up; there is no list and no fuzzy search.

### 3.3 Your public keys

Your public identity key, public pre-keys and their signatures, your registration ID and the date of the last key change. Any signed-in user can read them, because they are needed to start an encrypted conversation with you. **Your private keys never leave your phone.**

### 3.4 Your encrypted mailbox

- messages addressed to you, as **encrypted envelopes** of fixed sizes (steps from 256 bytes to 64 KiB), with arrival time, deletion deadline and a technical state (sealed, opened, withdrawal requested, withdrawn). **The sender is not recorded in the stored envelope**;
- encrypted contact requests;
- attachments (photos, voice notes, files, videos), encrypted and split into fixed-size chunks;
- the hash of your access key (which stops strangers from dropping messages) and your "read" receipt setting with the date it was changed;
- sharing authorisations (author, beneficiary, recipient, content hash and signature), valid for 10 minutes;
- for Circles (3 to 13 people): the owner's identifier, the list of members and invited people, the messages encrypted separately for each member and, for a vault, the opening threshold and the encrypted envelope. The Circle's name, photos, voice notes, files, videos, polls, votes and mentions are encrypted: the server cannot read them. **Votes are not anonymous**: Circle members see who voted for what.

### 3.5 Abuse prevention

- a per-account usage counter (number of actions over 10 minutes and 24 hours, volume of attachments sent over 24 hours, and a technical label naming the last object created, e.g. the destination mailbox of the last message);
- if you turn on "Show when you are typing", a separate counter (number of signals over 10 minutes and 24 hours, and a technical label naming the last signal);
- reports: reporter's identifier, reported account's identifier, reason and date, and a counter limiting each account to 10 reports per 24 hours;
- **evidence attached to a report, if the reporter chooses to**: 1 to 10 messages they received from the reported person, decrypted on their phone then **encrypted again for the Publisher's moderation key only**, which is kept offline. It may contain the text and attachments of those messages (768 KiB at most in total), the @handles and identifiers of both people, the reported person's public identity key, a comment from the reporter and each message's sender commitment. Neither Google nor any other user can read it; the Publisher opens it only to handle the report;
- **sender commitments**: every message in a one-to-one conversation (text, photo, voice note, file) carries, inside the encryption, a signature by its sender over a hash of the content, the sender, the recipient, the message identifier and its date. It is computed again each time the message is edited. It lets moderation check that a message attached to a report was really sent by the reported person. Consequence: **a message signed this way cannot be denied** towards its recipient, who can prove to a third party (in particular to moderation) that its sender wrote it;
- **edited messages**: a text can be edited by its author for 5 minutes. If you had already read it, your phone also keeps the old version, encrypted, with its signature, until the message is erased as usual (24 hours). It is not shown to you again and is only used to be attached, if you decide so, to a report. The author is told so when editing. A message not yet read, or in Flash mode, leaves no old version. **In a Circle, the old version is never kept**, not even for a report;
- **Rings and flowers**: a photo or video placed on a Ring (a "petal") travels end-to-end encrypted, like an attachment, and the server keeps it for no more than 24 hours. Both phones keep it, encrypted, during the 24 hours of the Ring and then the 24 hours of the flower it becomes. A flower stays between the two people. It is shown to their contacts only if every person whose pictures appear in it has agreed; each of them then sends it, encrypted, to their own contacts, with the @handles and profile pictures of the people who placed pictures in it. The fireflies and comments of a flower that is shown are seen, with their author's @handle, by everyone who sees the flower, and disappear with it. Consent can be withdrawn at any time; someone who has already seen the flower may have kept a copy.

### 3.6 Technical data processed by Google

- **Connection metadata**: on every request Google sees your device's IP address, your account identifier, the time and volume of traffic;
- **Firebase App Check / Play Integrity**: a token proving the app is genuine, valid for 7 days at most (30 days at most with replay protection);
- **Firebase Cloud Messaging**: one notification token per device, stored on the server and readable only by your account and by the server function that sends wake-ups. A wake-up contains nothing (no content, no name, no sender, no message type): your phone then fetches its encrypted messages itself. At most one wake-up every 10 seconds per device.
- **"Typing" (optional, off by default)**: if you and your contact both turn on "Show when you are typing", your phone drops, while you type, a short encrypted signal that only this contact can open. They then see that you have the conversation open. Google can know when you are typing, to which account, and that this account has the conversation on screen; never what you type. Each signal replaces the previous one. With the setting off, nothing is sent.
- **Calls**: to set up a call, your phone queries public STUN servers (Google and Cloudflare) to discover its public IP address; these servers see your IP address and the time, never the sound, the picture or who you are calling. When possible, the call then goes directly from one phone to the other (peer-to-peer), end-to-end encrypted: the person you call therefore sees your IP address.
- **Call relay (Metered)**: this relay is off when the Service launches; the Publisher can turn it on or off without an app update. While it is off, no call goes through it and Metered receives nothing. **When it is on** and a direct connection is impossible (often on 4G), or if you turn on "Calls: always relay", the call goes through a relay server (TURN) of Metered, a Canadian company. For this, your phone asks a server function for temporary credentials, then contacts the relay when the call is set up, even if the direct connection is used in the end. Metered only sees **encrypted streams**, the **IP addresses** and ports, the temporary credential (the same one for several users), the time and the volume; never the sound or the picture. Your account identifier is not sent to it. With "always relay", your IP address is not sent to the person you call and the STUN servers are not used. If the relay is off or unavailable, some calls do not go through, and "always relay" refuses them.

### 3.7 What stays only on your phone

Your private keys, the decrypted content of your messages, your contact list (except for the encrypted copy in your backup, if you turn it on, section 3.9), your code (never stored: only a derivation is used to protect the keys) and biometric data (handled by Android; the app never has access to it). The app makes no other cloud backup.

If you turn on the Lookout, the front camera switches on while a message is open, to spot a phone or a second face. Images are analysed in memory on your phone and erased at once: they are neither stored nor sent, and no face is recognised or compared. The Lookout is off by default.

The camera is used to scan QR codes and to take photos or record videos you choose to send; the microphone is used for voice notes, video sound and calls. These captures are encrypted on your phone before anything is sent. A video is first compressed (720p and 60 seconds at most) into a temporary file in the app's private storage, erased as soon as it is encrypted; its metadata (location, recording date) is removed. On playback, the video is decrypted in memory, piece by piece, and never stored in clear.

### 3.8 What we do not collect

Phone number, address book, readable location or tracking of your movements, advertising ID, usage statistics, crash reports, the content of your messages (except evidence that a recipient attaches to a report, section 3.5).

### 3.9 Your encrypted backup (optional)

It is off by default. If you create it (Settings → Backup), your phone encrypts a copy of your contact list and stores it in our database; it then updates it when it changes.

- **What it contains**: your contacts (@handle, account identifier, public key, verification, block, mute, date added, profile picture), your @handle and your profile picture, a few settings (shorthand typing, "read" status, reveal under the finger, call relay) and the list of your Circles (name, owner, number of members). **Never**: your messages, your private keys, your code, your Circle vaults.
- **We cannot read it.** It only opens with your 30-character recovery key, created on your phone, shown once and never sent. If you lose it, nobody can recover it; you can create another one from your phone.
- **What Google sees**: that a backup exists for your account, its date, its version number and its size, rounded to 16, 64 or 256 KiB.
- **On a new phone**, restoring sends a new request to your contacts: they see that your key has changed and must accept it.
- **Deleting it**: Settings → Backup → "Delete the backup".

### 3.10 Your location (only if you send it)

- **On request, once.** Your phone measures your location when you confirm sending it in a one-to-one conversation, never before, never in the background and never repeatedly. Android asks for your permission at that moment; you can grant an approximate location only, or refuse.
- **Sealed.** It travels in an end-to-end encrypted message, like a text, and is erased within 24 hours. The Publisher and Google never receive it in clear, and nothing tells the server that this message contains a location. Exception: if your recipient attaches this message to a report (section 3.5), the Publisher reads it to handle that report.
- **Your maps app.** Luzelle does not display a map. If you tap "Open in maps", the location is passed to the maps app on your phone, which handles it under its own rules. A warning is shown the first time.

## 4. Purposes and legal bases

- **Providing the Service** (account, @handle, keys, message delivery, attachments, Circles, calls and their relay, encrypted backup if you turn it on, location if you send it, "typing" signal if you turn it on, 24-hour deletion): performance of the contract formed by the Terms of Use (Article 6(1)(b) GDPR).
- **Securing the Service and fighting abuse** (e-mail verification, App Check, quotas, handling reports and reviewing attached evidence, sender commitments, suspending accounts): legitimate interest of the Publisher and users in a safe service (Article 6(1)(f) GDPR).
- **Complying with legal obligations and requests from authorities**: legal obligation (Article 6(1)(c) GDPR).

We do no profiling, no advertising and no automated decision-making with legal effects.

## 5. Who receives your data

- **Google**, the Publisher's processor for hosting (Firebase: Authentication, Cloud Firestore, Cloud Messaging, App Check) and for the **server functions** (Google Cloud Functions, region europe-west1, Belgium) that send notification wake-ups, issue the temporary credentials for the call relay when it is on, sign out all your sessions at your request and run the daily clean-up; these functions receive no content in clear. Framework: "Firebase Data Processing and Security Terms" and Google Cloud terms. Google's sub-processors: firebase.google.com/terms/subprocessors.
- **Cloudflare** and **Google**, for the public STUN servers used by calls (`stun.cloudflare.com`, `stun.l.google.com`): they only receive your phone's IP address when a call is set up (section 3.6).
- **Metered** (Next Path Software Consulting Inc., Ontario, Canada), for the call relay, only when it is on: it carries encrypted streams and sees the IP addresses, the time and the volume (section 3.6). Framework: its data processing agreement (metered.ca/gdpr), which is part of its terms.
- **Other users**: your @handle and public keys; your contacts receive what you send them; your "read" status if you keep it visible; Circle members see the member list and each person's vote in polls.
- **The maps app on your phone**, only when you open a location in it (section 3.10).
- **Authorities** with legal power, on a lawful request. The Publisher can only disclose what it holds: it does not hold the decrypted content of your messages, apart from evidence attached to a report.

Your data is never sold or rented.

## 6. Where your data is

- The Cloud Firestore database is hosted in the European multi-region "eur3".
- Firebase Authentication processes account data **exclusively in the United States**. Firebase Cloud Messaging and App Check are global services. The server functions (Cloud Functions) run in the European Union (europe-west1, Belgium). Google's and Cloudflare's STUN servers are global. Metered's relay, when it is on, relies on main facilities in Canada and on servers in several regions of the world.
- Transfers outside the EU made by Google rely on Google LLC's certification under the **EU–US Data Privacy Framework** and, failing that, on the European Commission's **Standard Contractual Clauses** included in Firebase's terms. The validity of the framework is being challenged before the Court of Justice of the EU; this section will be updated if its status changes. For Cloudflare, its data processing addendum (cloudflare.com/cloudflare-customer-dpa) provides for the same framework for the United States and the standard contractual clauses for other transfers. For Metered, its policy relies, for data sent to Canada, on the European Commission's adequacy decision; its processing agreement states that the relay may also go through countries without an adequacy decision.

## 7. How long

- **Messages, requests, attachments**: unreadable 24 hours after sending (the server refuses to serve them), then physically deleted by their owner's app and, on the server, by Cloud Firestore's **automatic deletion** (TTL) at each item's deadline, backed up by a daily clean-up task. This automatic deletion usually happens within 24 hours of the deadline, so expired content — still encrypted and unreadable — may remain stored for about one more day.
- **Old version of a message edited after being read**: on the recipient's phone only, until the message is erased (24 hours); never in a Circle.
- **"Typing" signal**: replaced by the next one, worthless after 30 seconds, then removed by the server's automatic deletion.
- **Sharing authorisations**: valid 10 minutes, then deleted by the app and by the server's automatic deletion.
- **Account, profile, @handle, public keys, settings**: as long as your account exists; deleted immediately when you delete your account in the app (Settings → "Delete my account"), or within 30 days of an e-mail request. Google then erases its backups within 180 days at most.
- **Encrypted backup** (if you created one): as long as your account exists or until you delete it. Each update replaces the previous one. When you delete it, its content is erased; a version number and a date remain, which prevent an old copy from being put back, and are deleted with the account.
- **Abuse counters** (actions, reports, "typing" signal): deleted with the account if they have not been used for 24 hours. Otherwise, so that an account cannot reset its counters by deleting them, they are kept, after erasing the technical label that could name a recipient: only numbers and dates remain (and, for reports, the random number of the last one), not linked to any profile or address. A daily task erases them automatically as soon as all their windows have expired, at the latest 3 days after the account is deleted.
- **Notification token**: as long as the device is signed in; deleted on sign-out, on account deletion, or automatically if it has not been renewed for 60 days (the app renews it at least every 30 days).
- **Google's sign-in logs (IP address)**: a few weeks, according to Google.
- **Reports and attached evidence**: up to 12 months after they are handled, for the security of the Service and the possible defence of legal claims; they are deleted automatically 12 months after they are filed.
- **Call relay, when it is on**: Metered states that it keeps connection data, including IP addresses, for 30 days.
- **On your phone**: messages are erased at the latest 24 hours after sending; petals and flowers, at the latest 48 hours after the Ring began; everything else until you delete the app or use "Sign out and erase everything from this phone".

## 8. Security

End-to-end encryption (Signal protocol: PQXDH then Double Ratchet), sealed envelopes without sender, padded message sizes, keys stored in the phone's hardware keystore (Android Keystore, StrongBox when available), encrypted local database, code and biometrics, screenshot blocking, encrypted network traffic (TLS), strict server-side access rules tested against more than a hundred attacks. No system is invulnerable; if a data breach puts you at risk, the Publisher will notify the CNIL and, where required, the people affected.

## 9. Minors

The Service is for people aged 15 or over. Under French law, a person aged 15 or over can consent alone to the processing of their data for an online service. Some features are reserved for adults.

## 10. Your rights

You have the rights of access, rectification, erasure, restriction, objection (for processing based on legitimate interest) and portability, and, under French law, the right to give instructions about your data after your death.

- To exercise them, write to **borisessome16@gmail.com** from your account's e-mail address, stating your @handle. You will get an answer within one month (extendable by two months for complex requests, with prior notice).
- Rectification of your e-mail address or @handle can be requested at the same address; account deletion is described on the "Account and data deletion" page.
- Since the Publisher never holds your messages in readable form (apart from evidence attached to a report), it cannot provide their content. The same applies to the content of your encrypted backup.

If you believe your rights are not respected, you can lodge a complaint with the **CNIL** (French data protection authority): www.cnil.fr, 3 place de Fontenoy, TSA 80715, 75334 Paris Cedex 07, France — or with the authority of your EU country of residence.

## 11. Changes

Any significant change to this policy is announced in the app before it takes effect. The version date is shown at the top of this document.
