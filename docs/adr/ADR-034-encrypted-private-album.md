# ADR-034: Encrypted private album container

**Status**: Accepted, amended 2026-10-28 and 2026-12-26; authenticated media-master and index/session functional cuts verified; full private acceptance pending
**Date**: 2026-08-19; implementation reconciliation 2026-09-09
**Ticket**: M6-T01

## Context

Private photos and videos remain outside the public library index. Protection must distinguish UI authorization, actual Keystore authorization and encryption of the separate private index.

## Implemented container and export policy

New imports and portable restores publish version-3 authenticated streaming containers in `PrivateAlbumCrypto` (Tink). The complete header, including the exact plaintext length, is authenticated as associated data; short or long input fails verification. Version-1 and version-2 originals remain readable and are not rewritten by master-key protection. The version-2 writer remains for compatibility and encrypted-only unknown-length import staging: the provider is read once, then verified staging supplies the measured length for final v3 encryption. No plaintext staging is introduced. AES-256 per-container data keys are wrapped with the private master and recorded in the private Room index; portable restore generates fresh destination data keys. Export verifies plaintext integrity and uses `PendingMediaWriter`; portable archives use an independent password. No shared thumbnail cache, timeline/search/ML inclusion or Android backup/device-transfer of the private files is permitted.

Container format, key-wrapper format and Room schema versions are independent. At the time of that cut the global/private Room schemas were 31/4; private migration 3→4 adds export receipts, not a media-container rewrite. The earlier authenticated-master/index cuts below used global29/private3. Focused v3 evidence is retained in `docs/evidence/private-sized-container/VERIFICATION.txt`: cryptographic/cleanup JVM checks, API35 import/viewer/export/restore (13.989s) and injected directory-sync failure (3.686s). These are bounded fixture results, not physical power-loss or final whole-product acceptance.

## Authenticated media-master decision

New UI setup and explicitly confirmed existing-vault migration use a fresh UUID alias under `lightforge.privatealbum.auth.v1.`. AES-GCM keys require actual OS authentication, with a 30-second authorization window and `AUTH_BIOMETRIC_STRONG | AUTH_DEVICE_CREDENTIAL`. StrongBox is requested where advertised; unavailable StrongBox falls back to the Android Keystore provider. No TEE/hardware-backed property is asserted without device `KeyInfo` evidence.

The device-credential-compatible, timed configuration does not promise invalidation on biometric enrollment. Removing/resetting the secure screen lock can invalidate keys; the UI requires an explicit confirmation and recommends an encrypted export beforehand. A successful prompt alone is not proof of key usability: callers perform real cryptographic operations before granting private access, publishing protection success or retiring the old master. Expired authorization leads to an explicit reauthentication path, not key creation.

## Resumable publication and recovery

Private Room3 adds a singleton migration record and encrypted key-wrapper staging. Durable INIT ownership precedes target-key creation. Completed wrappers persist in small batches; expiry/interruption retains them and never modifies media containers. A final transaction compares current IDs/count/source wrapper BLOBs, updates only the two wrapped-key fields, switches the metadata alias and records commitment. Concurrent old bindings reject publication after that switch.

Production SQLCipher uses WAL and FULL synchronous commits. Retirement checks effective durability, committed metadata and a real operation with the target key before deleting the prior alias. Cancellation first persists its intention, then retires only the uncommitted target and removes staging; committed migration is finalized rather than reversed. Missing committed targets never regenerate. Both cleanup paths can continue from recorded state.

## Authenticated index and revocable session

The independent random 32-byte SQLCipher password remains unchanged. An explicitly confirmed protection action upgrades its bounded v1 device-only wrapper to a v2 AES-GCM record using the authenticated media-master alias and separate, database/alias-bound AAD. Candidate decryption is verified before atomic publication; readback and directory durability precede deletion of the deterministic legacy index alias. A published v2 record is authoritative even when retirement is interrupted. Retry verifies v2 and finishes retirement; it never falls back to v1 or regenerates a missing committed key. Global/private Room schemas remain 29/3 in this cut.

Production creates a stable, initially Locked repository without reading the private index. After the platform prompt, each opening constructs a fresh SQLCipher/Room instance and exercises the committed media master before publishing Ready. Revocation synchronously closes admission, advances the epoch and cancels sensitive operations. Physical close waits for admitted atomic commit/reconciliation work, then closes SQLCipher and clears the opener-owned password reference. Cancelled queued openings also schedule independent cleanup. The 30-second Keystore authorization window applies to new cryptographic operations; it is not an automatic 30-second UI-session timeout. Background, route exit, explicit lock and disposal revoke the session.

Bound media keys and restore reviews carry the admission epoch. Queued operations capture it before IO dispatch; stale bindings/reviews do not adopt a later authentication. Long decryption observes cancellation. Snapshot observations release their leases rather than retaining a database indefinitely. Stable portable transfer workers share their journal registry across database replacement. Prepared ciphertext publication/discard remains database-independent; locking discards sensitive review/password state, not an already prepared encrypted export.

Focused evidence: `docs/evidence/private-index-session/VERIFICATION.txt`. API30 real credential fixture preserves one JPEG/container and the SQLCipher password while upgrading the wrapper, proves old handles close, rejects expired opening after 32 seconds, reauthenticates, reads original bytes and retains/discards the same prepared ciphertext through the original journal. Owned UUID aliases were removed before restoring credential None. Bootstrap UI verifies enabled Unlock without setup/index IO. JVM lease/record regressions cover cancellation, stale queued opening/use, atomic finalization, observer refresh and strict format parsing. These fixtures do not claim actual main-app process death, physical-device, theme/localization/accessibility, video seeking or release acceptance; those remain in final combined acceptance.

## Platform references

- [Key generation and authentication parameters](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder)
- [Biometric or device-credential authentication](https://developer.android.com/identity/sign-in/biometric-auth)

## Amendment (2026-10-28)

Legacy vault key migration no longer waits for an explicitly confirmed protection action. After each successful unlock, `PrivateLegacyMigrationPolicy.shouldMigrateOnUnlock` starts the same resumable migration through `protectKeys(automatic = true)` in `PrivateAlbumContent`. It does this once per unlock while the status is not `Protected`, and it resumes a `Pending` journal. A failure leaves the legacy vault usable, and the migration is retried on the next unlock. The explicit protection action still exists.

"Explicitly confirmed existing-vault migration" and the "explicitly confirmed protection action" for the index wrapper now also cover this automatic start after unlock.

## Amendment (2026-12-26): recovery code

Android deletes authentication-bound Keystore keys when the screen lock is removed. Until now that made every item unreadable, although its files stayed on the phone. The album now has a second way in, a recovery code, which the person keeps outside the app.

- The code is a random 128-bit seed plus a checksum (`PrivateRecoveryCode`). It wraps the SQLCipher index password (a record file in `noBackupFilesDir`) and the data key of every item (`private_recovery_wrappers`). Media containers are never rewritten.
- The seed is also wrapped by the authenticated master, so an unlocked album can show the same code again. Nothing on the phone holds the seed in a readable form.
- Private Room is version 5. Migration 4→5 only adds `private_recovery` and `private_recovery_wrappers`. Imports and portable restores store the recovery wrapper in the same transaction as the item.
- The person can save the code in a text file, or in their password manager through AndroidX Credential Manager (Google Password Manager stores it in the Google account). Drive was rejected because it needs OAuth and an app registration. Block Store was rejected because the person cannot see or manage what it keeps.
- Restoring requires proof that the old key is gone, the code, and a new authentication. Rewrapped keys are published in one transaction under a new authenticated master. The code stays valid afterwards.

Limits: anyone who has both the code and access to the app's private files can decrypt the album, so the code is as sensitive as the photos. It is useful only on the same phone while the app stays installed. The portable encrypted archive remains the answer to a lost phone or an uninstall.

## Amendment (2026-12-27): stored connection key

SQLCipher computes PBKDF2-HMAC-SHA512 with 256,000 iterations on every connection. On a Razr that took about 3.4 seconds per unlock, and it adds nothing here: the index password is already 32 random bytes.

- `PrivateIndexConnectionKey` computes the same key once and gives it to SQLCipher in its raw format, together with the salt of the file. The database format does not change, and the password alone still opens it.
- The computed key is stored in `noBackupFilesDir/private-index-<identity>.fast`, encrypted with AES-GCM under a key derived from the index password. The database name and the salt are bound to it. Whoever can read it already has the password, so it does not weaken the authenticated wrapper.
- The copy is disposable. If it is missing, damaged, or belongs to another password or salt, the key is computed again. Starting over deletes it.
- Unlocking no longer runs a second master-key probe when the index record is wrapped by that same master, because opening the index already used it. Import, export and the viewer skip the probe when they use the key right after resolving it.
