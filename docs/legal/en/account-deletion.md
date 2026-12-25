# Account and data deletion — Luzelle

> **Draft document — to be reviewed by a lawyer before publication.**
> Version 0.5, 25 December 2026. App: **Luzelle** (formerly Luciole and Tessera) — Developer: **Boris Arnaud TABWE ESSOME**.

This page explains how to delete your Luzelle account and its associated data, what is deleted, what is kept and for how long. You do not need to reinstall the app to make a request.

## 1. Delete your account

**In the app (recommended, immediate)**

1. Open Luzelle, then **Settings → Account → "Delete my account"**.
2. Read what will be deleted, then confirm **twice**: type "SUPPRIMER" (French for "DELETE"), then enter your Luzelle **secret code**.
3. Prove it is you: your account **password**, or signing in with **Google** again, depending on how you sign in.
4. The app then deletes your data from the server, then your sign-in account, then erases this phone entirely. If the network drops, start again: steps already done are not repeated.

**By e-mail (if you no longer have access to the app)**

1. Write to **borisessome16@gmail.com** **from the e-mail address of your Luzelle account**.
2. Subject: "Luzelle account deletion".
3. State your @handle.

We may ask you to confirm, so that nobody else can delete your account. Deletion is carried out **within 30 days** and you receive a confirmation by e-mail.

## 2. Erase this phone only

Settings → Account → "Sign out and erase everything from this phone" immediately destroys your keys, code and messages on this phone. **It deletes neither your account nor your encrypted backup on the server**: to do that, use "Delete my account" above.

**Delete only your encrypted backup**: Settings → Backup → "Delete the backup". Its content is erased from the server; a version number and a date remain until the account is deleted, to prevent an old copy from being put back.

## 3. What is deleted

- your sign-in account (e-mail address, password hash, account identifier);
- your profile and @handle (which becomes available again);
- your public keys and pre-keys;
- your mailbox: received messages and contact requests (encrypted), settings, access-key hash;
- the encrypted attachments you sent and sharing authorisations involving you;
- the app's temporary videos and files on this phone, and all of its local content (keys, code, contacts, messages);
- your linked devices: signed list, public keys and their mailboxes on the server;
- your encrypted backup, if you created one;
- your notification tokens (one per device);
- your abuse-prevention counters (sending, report cap and "typing" signal), if they have not been used for 24 hours (see below).

**Circles**: the app makes you leave your Circles (those you own are dissolved and their messages erased) and declines pending invitations. Automatic removal from Circle vaults is not available yet: your share stays encrypted and useless without the other members; ask by e-mail to have it removed.

## 4. What may remain, and for how long

- **Messages you sent to other people**: they sit, encrypted, in their recipients' mailboxes; they become unreadable 24 hours after sending and are deleted by the recipient's app.
- **Abuse-prevention counters** (sends, reports, "typing" signal; numbers and dates, no content): if they were used in the last 24 hours, they cannot be deleted right away — otherwise any account could reset its counters by deleting them in order to send spam. The technical label that could name a recipient is erased at once; the report counter only keeps the random number of the last report. They are then no longer linked to any profile or e-mail address, and a daily automatic task erases them as soon as all their windows have expired, **at the latest 3 days** after the account is deleted.
- **Reports** (made by you or about you): kept up to 12 months after they are handled, for the security of the Service, and deleted automatically 12 months after they are filed. They may contain, if the reporting person attached them, copies of messages they received, encrypted for the moderation team only.
- **Google's backups and logs**: Google erases deleted data from its backup systems within 180 days at most; its sign-in logs (IP address) are kept for a few weeks.
- **Legal obligation**: if a judicial authority asked for certain data to be preserved before your request, it may be kept for as long as the law requires.

The Publisher never holds the decrypted content of your messages, so there is no readable copy to delete on its side. It cannot read your encrypted backup either.

## 5. Questions

borisessome16@gmail.com — see also the Privacy Policy.
