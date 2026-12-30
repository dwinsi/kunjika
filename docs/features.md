#  Kunjika Features

[![Version](https://img.shields.io/badge/version-2.0.0-F59E0B?style=flat-square&labelColor=07090E&color=F59E0B)](../RELEASE_NOTES.md)
[![Theme](https://img.shields.io/badge/theme-Obsidian%20Gold%20%26%20Midnight%20Indigo-F59E0B?style=flat-square&labelColor=1E1B4B&color=F59E0B)](features.md)
[![Generator](https://img.shields.io/badge/generator-4--in--1%20Smart%20Engine-818CF8?style=flat-square&labelColor=1E1B4B&color=818CF8)](features.md)
[![Sync](https://img.shields.io/badge/sync-Offline%20Web%20Drop-34D399?style=flat-square&labelColor=064E3B&color=34D399)](features.md)

Kunjika combines local encrypted storage and offline transfer options with a modern interface. Bluetooth and receiving-device security remain part of the user's security boundary.

---

##  Key Modules

### 1. Smart Generator Engine (4-in-1)
Kunjika features an intelligent, multi-mode cryptographic generator designed for diverse authentication scenarios:

- **Password Mode**:
  - Real-time bit-entropy calculation and "Time-to-Crack" estimation.
  - Granular character set controls (uppercase, lowercase, digits, symbols).
  - Ambiguity filter (excludes confusing characters like `l`, `1`, `I`, `O`, `0`).
- **Passphrase Mode**:
  - Cryptographically secure Diceware-style generation using an offline 10,000-word dictionary.
  - Configurable word counts (3 to 8 words) and custom separators (`-`, `_`, `.`, ` `).
- **Numeric PIN Mode**:
  - High-entropy random numeric passcode generation of custom length (4 to 12 digits).
- **TOTP Secret Generation Mode**:
  - Generates RFC 6238-compliant 160-bit Base32 secret keys for setting up two-factor authentication.
  - One-tap copy or direct bookmarking into the vault.
- **Manual Generation Workflow & History**:
  - Passwords and tokens are generated strictly upon explicit user request ("Generate" / "Regenerate"), avoiding clutter and accidental overwrites.
  - **Persistent Generation History**: Access timestamped records of recently generated credentials with instant copy and reuse actions.

---

### 2. The Secure Vault
- **Master-Bound Encrypted Storage**: SQLCipher encrypts the database using a random 256-bit passphrase wrapped under your Master PIN/Passphrase via **Argon2id**. Password, TOTP-secret, **and notes** fields also use AAD-bound AES-256-GCM field encryption (`VaultCrypto`).
- **Built-In TOTP Authenticator**: Integrated two-factor authenticator displaying animated circular countdown timers without needing external apps like Google Authenticator.
- **Categorization & Filtering**: Organize credentials by **Personal**, **Work**, **Finance**, **Social**, **Streaming**, and **Other** with instant search, favorite pinning, and credential strength indicators.
- **Encrypted Notes & High-Security Entries**: Vault notes are field-encrypted alongside passwords and TOTP secrets. Entries marked **High Security** enforce biometric or Master credential step-up verification before reveal/copy and are excluded from silent Autofill.

---

### 3. Encrypted QR Sync (Phone-to-Phone)
Securely transfer credentials between two mobile devices without Bluetooth, Wi-Fi, cell service, or cloud intermediaries.

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'darkMode': true,
    'background': '#07090E',
    'actorBkg': '#0F141C',
    'actorBorder': '#F59E0B',
    'actorTextColor': '#FDE68A',
    'actorLineColor': '#818CF8',
    'signalColor': '#F59E0B',
    'signalTextColor': '#F8FAFC',
    'labelBoxBkgColor': '#0F141C',
    'labelBoxBorderColor': '#818CF8',
    'labelTextColor': '#F8FAFC',
    'loopTextColor': '#FDE68A',
    'noteBkgColor': '#1E1B4B',
    'noteBorderColor': '#818CF8',
    'noteTextColor': '#E0E7FF',
    'activationBorderColor': '#F59E0B',
    'activationBkgColor': '#131A26',
    'sequenceNumberColor': '#07090E'
  }
}}%%
sequenceDiagram
    participant S as Sender Device
    participant R as Receiver Device
    S->>S: Encrypt Payload (AES-256-GCM)
    Note over S: Derive Key via PBKDF2-HMAC-SHA-256 (600,000 iterations) from random 16-Digit Code
    S->>S: Generate Dynamic QR Code
    S->>S: Display QR + 16-Digit Transfer Code separately
    R->>S: Scan QR Code via CameraX
    Note over R: Prompt User for 16-Digit Transfer Code
    R->>R: Derive Key & Authenticate Payload
    Note over R: Save Decrypted Item to Vault
```

> [!NOTE]
> **Encrypted QR Sequence**: The payload is encrypted with AES-256-GCM using PBKDF2-HMAC-SHA-256 (600,000 iterations) and a random 16-digit transfer code. The QR and code are shown in separate views; do not photograph or share both.

---

### 4. Direct Web Drop (Phone-to-PC Wireless Sync)
Eliminates manual typing of 32+ character high-entropy passwords on desktop and laptop computers without cloud accounts or relays.

- **No cloud relay during transfer**: Once the companion page is loaded, it communicates directly with the phone over Bluetooth. Loading the hosted page requires internet access; the Android app itself does not require ordinary internet access. Use a trusted computer, browser, and page source.
- **Ephemeral ECDH P-256 and HKDF-SHA-256**: The session key is derived from both public keys and a one-minute session ID.
- **Pairing code confirmation**: Biometric approval starts BLE advertising. Compare the six-digit codes on both screens, confirm on the browser, then approve sending on the phone.
- **Explicit connection steps**: After scanning the QR, authorize pairing on the phone; then click **Pair Bluetooth** on the computer and select the phone in the browser's device picker.
- **Per-session BLE service UUID**: The phone advertises a random service UUID only after biometric approval.
- **No automatic clipboard copy**: The browser displays the password masked and copies only after a user action. Clipboard history may retain copied content.
- **QR scanner reliability**: The app scans QR codes only and handles each detected code once. Expired sessions must be refreshed on the companion page.
- **Best-effort memory cleanup**: Closing the view clears visible fields and drops references; JavaScript cannot guarantee memory erasure.
- **Tamper-evident audit trail**: Web Drop writes an event to a local signed hash chain, with the limits described in the security guide.

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'darkMode': true,
    'background': '#07090E',
    'actorBkg': '#0F141C',
    'actorBorder': '#F59E0B',
    'actorTextColor': '#FDE68A',
    'actorLineColor': '#818CF8',
    'signalColor': '#F59E0B',
    'signalTextColor': '#F8FAFC',
    'labelBoxBkgColor': '#0F141C',
    'labelBoxBorderColor': '#818CF8',
    'labelTextColor': '#F8FAFC',
    'loopTextColor': '#FDE68A',
    'noteBkgColor': '#1E1B4B',
    'noteBorderColor': '#818CF8',
    'noteTextColor': '#E0E7FF',
    'activationBorderColor': '#F59E0B',
    'activationBkgColor': '#131A26',
    'sequenceNumberColor': '#07090E'
  }
}}%%
sequenceDiagram
    autonumber
    participant Browser as  Web Companion (Browser)
    participant Phone as  Kunjika App (Android)
    participant BLE as  Web Bluetooth (GATT)

    Browser->>Browser: Generate Ephemeral P-256 ECDH Keypair
    Browser->>Browser: Render One-minute QR (Session ID + PubKey + BLE Service UUID)
    Phone->>Browser: Scan QR with CameraX
    Phone->>Phone: Validate session; derive transcript-bound HKDF keys
    Phone->>Phone: User biometric approval before BLE advertising
    Phone->>BLE: Start GATT server with per-session UUID
    Browser->>BLE: Connect & Subscribe to Characteristic e9a30002
    BLE->>Browser: Phone public key; derive and display pairing code
    User->>Browser: Compare codes and confirm on browser
    User->>Phone: Compare codes and approve send
    Phone->>BLE: Stream Chunked AES-256-GCM Ciphertext (with Retries)
    Browser->>Browser: Decrypt with WebCrypto & Display Masked Password
    Phone->>Phone: Record EXPORT_BLE in local signed audit chain
    User->>Browser: Close transfer view for best-effort visible-field cleanup
```

---

### 5. Security Audit & Environmental Health
The Security Audit suite provides proactive threat detection and integrity analysis:

- **Vulnerability Scanner**: Identifies weak passwords, reused credentials, old credentials (>90 days), and missing 2FA configurations.
- **Real-Time Root Detection**: Deep checks for `su` binaries across system paths (`/sbin/su`, `/system/xbin/su`, `/data/local/su`), `test-keys` OS builds, and execution probe verification.
- **Emulator Environment Detection**: Heuristic detection of emulated virtual machines (goldfish/ranchu hardware, generic build props, QEMU signatures).
- **Keystore Security Level**: Reports Android's declared security level (software, TEE, or StrongBox when available); this is not independent attestation.
- **Signed Audit Chain**: One-tap chain validation with consistent Keystore HMAC digests detects some changes, though it cannot reliably detect complete deletion, tail truncation, or app compromise.

---

### 6. Visual Identity & Dual-Theme Engine
- **Obsidian Gold & Midnight Indigo (Default Luxury Dark)**:
  - Deep Obsidian surface (`#07090E`), elevated card layers (`#0F141C`, `#18202E`).
  - Warm 24k Gold accents (`#F59E0B`, `#FBBF24`) and Cryptographic Indigo (`#818CF8`, `#6366F1`).
- **Platinum Silver (Light Mode)**:
  - Clean metallic surfaces (`#F8FAFC`, `#CBD5E1`) with high-contrast typography.
- **Glossy UI Components**:
  - `GlossyCard`, `GlossyButton`, `GlossyBadge`, and `GlossyTextField` with specular top-shine gradients, frosted glass borders, and smooth spring animations.
- **Web Companion Matching Themes**:
  - Seamless theme toggle on desktop browser matching the mobile visual identity.

---

### 7. System Integration & Access Control
- **Master PIN / Passphrase & Hardware Biometrics**: Supports numeric PINs or full alphanumeric Master Passphrases (6+ characters) protected with **Argon2id**. Optional `BIOMETRIC_STRONG` (Class 3) biometric unlock cryptographically unwraps the vault key via Android Keystore `CryptoObject`. Changing the Master credential requires verifying the current credential.
- **Strict Anti-Coercion Duress Mode**: Entering the Duress PIN never opens the real SQLCipher database and isolates Vault, Audit, Ledger, Generator History, Backup Exports, and Autofill from real credentials.
- **Upgraded Native Android Autofill**: Supports web domain matching, native Android `packageName` matching, locked-vault unlock trampoline (`AutofillAuthActivity`), and `SaveInfo` / `onSaveRequest` to save new logins.
- **Screen Capture & Accessibility Mitigation**: App-wide `FLAG_SECURE`, tapjacking touch filtering (`filterTouchesWhenObscured`), and `ACCESSIBILITY_DATA_SENSITIVE_YES` (Android 14+).
- **Argon2id Encrypted Offline Backups (v3)**: Portable `.kunjika` JSON backups encrypted with Argon2id + AES-256-GCM (AAD-bound, backward compatible with legacy v1/v2 PBKDF2 backups). Unencrypted local database key PDFs were removed in v2.0.0.

---

##  Feature Roadmap
- [x] TOTP Authenticator & Generator
- [x] Encrypted Generation History
- [x] Local signed audit chain (consistent HMAC digests)
- [x] Encrypted QR Sync (Phone-to-Phone)
- [x] Direct Web Drop (Web Bluetooth + transcript-based pairing confirmation)
- [x] Argon2id Master PIN / Passphrase KDF & Master-Bound Vault Key Wrapping
- [x] Hardware-verified `BIOMETRIC_STRONG` `CryptoObject` vault key unwrapping
- [x] Strict Duress / Decoy Vault isolation & enforced High-Security step-up auth
- [x] Native Android Autofill (web domains, app packages, locked-vault auth, save support)
- [x] Obsidian Gold & Platinum Dual-Theme System
- [x] Real-Time Local Root & Emulator Detection
- [ ] Multi-Vault Separation
- [ ] Secure Notes File Attachment
- [ ] Dedicated Desktop Browser Extension
