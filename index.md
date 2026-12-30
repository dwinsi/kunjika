---
layout: default
---

# Kunjika

### Local-first password manager and authenticator for Android

[![Version](https://img.shields.io/badge/version-2.0.0-F59E0B?style=flat-square&labelColor=07090E&color=F59E0B)](./RELEASE_NOTES.html)
[![Platform](https://img.shields.io/badge/platform-Android%208%2B%20(API%2026)-818CF8?style=flat-square&labelColor=1E1B4B&color=818CF8)](https://developer.android.com)
[![License](https://img.shields.io/badge/license-MIT-FBBF24?style=flat-square&labelColor=07090E&color=FBBF24)](./LICENSE)

**Local-first vault. No Kunjika account or cloud sync required.** Kunjika stores an encrypted vault on your Android device. You choose when to copy, export, or transfer selected information.

[Install from Google Play](https://play.google.com/store/apps/details?id=com.kunjika.app) · [Read the user guide](./docs/user-guide.html) · [Privacy policy](./PRIVACY_POLICY.html)

## What Kunjika does

- Store account logins in an encrypted local database.
- Generate passwords, multi-word passphrases, numeric PINs, and TOTP setup secrets.
- Use Android Autofill with supported websites and native Android apps, including locked-vault unlock prompts and saving new logins.
- Save TOTP secrets with vault entries and generate rotating verification codes.
- Organize entries by category, mark favorites, search, add field-encrypted notes, and enforce step-up verification on High-Security entries.
- Review password strength, reuse, age, and missing TOTP coverage.
- Create Argon2id + AES-256-GCM passphrase-protected encrypted backups.
- Transfer a selected credential between Android devices using encrypted QR.
- Use Web Drop to send a selected credential over Bluetooth to a browser after pairing-code comparison and phone approval.
- Set a Master PIN or alphanumeric Master Passphrase, enroll hardware-verified `BIOMETRIC_STRONG` vault key unwrapping, and configure an isolated Duress PIN that opens a decoy vault without opening the real database.
- View local device security checks and a local signed audit chain.

## Local-first by design

Kunjika does not provide accounts, cloud synchronization, analytics, or Play Integrity network calls. The Android app manifest removes `INTERNET` and `ACCESS_NETWORK_STATE`. Selected data can still be shared by user action through Android Autofill, clipboard, encrypted backups, QR, and Bluetooth.

The vault uses SQLCipher and field-level AES-256-GCM (for passwords, TOTP secrets, notes, and history) keyed by a random 256-bit key bundle wrapped under your Master PIN/Passphrase via **Argon2id** (with optional `BIOMETRIC_STRONG` Android Keystore hardware unwrapping). The database opens only after Master authentication and closes with keys zeroized on lock. Android Keystore hardware backing depends on the device; a rooted or otherwise compromised OS can still compromise apps running on it.

## Web Drop

Web Drop uses Bluetooth Low Energy for the transfer after the companion page is loaded. It uses ephemeral P-256 ECDH, HKDF-SHA-256, AES-GCM, and a six-digit comparison code shown on both devices. The user compares the codes, confirms in the browser, and approves sending on the phone.

The hosted companion page is mutable, and the browser must decrypt the credential to display it. Copying is user initiated; clipboard managers can retain copied values. Closing the transfer view clears visible fields and drops references on a best-effort basis, but JavaScript cannot guarantee memory erasure. Use a trusted computer, browser, and companion page.

## Data protection and recovery

Encrypted vault exports (v3) use **Argon2id + AES-256-GCM** with your custom passphrase and can be imported on another device (with backward compatibility for legacy PBKDF2 backups). Keep the export and its passphrase separately. Unencrypted local database key PDFs were removed in v2.0.0.

Kunjika's security checks are advisory. Root and emulator heuristics can miss compromised environments. The local signed audit chain can help detect some edits but is not immutable and cannot guarantee detection of deletion, rollback, or app compromise. `FLAG_SECURE` blocks ordinary screenshots and hides the recents preview, but cannot stop every capture method.

## Project resources

- [User guide](./docs/user-guide.html)
- [Feature guide](./docs/features.html)
- [Security design and limitations](./docs/security.html)
- [Architecture](./docs/architecture.html)
- [Release notes](./RELEASE_NOTES.html)
- [Web Drop companion](./web-companion/)
- [Project website](https://dwinsi.github.io/kunjika/)
- [Report a bug or request a feature](https://github.com/dwinsi/kunjika/issues)

Kunjika is open-source software licensed under MIT. See [LICENSE](./LICENSE).
