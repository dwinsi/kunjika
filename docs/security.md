#  Security Deep-Dive

[![Version](https://img.shields.io/badge/version-2.0.0-F59E0B?style=flat-square&labelColor=07090E&color=F59E0B)](../RELEASE_NOTES.md)
[![Theme](https://img.shields.io/badge/theme-Obsidian%20Gold%20%26%20Midnight%20Indigo-F59E0B?style=flat-square&labelColor=1E1B4B&color=F59E0B)](features.md)
[![Encryption](https://img.shields.io/badge/encryption-SQLCipher%20%2B%20AES--GCM-F59E0B?style=flat-square&labelColor=1E1B4B&color=F59E0B)](security.md)
[![Network](https://img.shields.io/badge/design-local--first-34D399?style=flat-square&labelColor=064E3B&color=34D399)](security.md)
[![Audit](https://img.shields.io/badge/audit-local%20signed%20chain-818CF8?style=flat-square&labelColor=1E1B4B&color=818CF8)](security.md)

Kunjika is designed for local-first use. The Android manifest removes the app's `INTERNET` permission, but Bluetooth, operating-system services, clipboard integrations, backups, and a receiving computer remain part of the security boundary. Keystore hardware backing depends on the device and is not guaranteed everywhere.

---

##  Encryption Strategy: "Double-Lock" Architecture

Kunjika does not simply encrypt the database file; it encrypts every sensitive field *before* it is written to an encrypted database.

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'darkMode': true,
    'background': '#07090E',
    'mainBkg': '#0F141C',
    'primaryColor': '#131A26',
    'primaryTextColor': '#F8FAFC',
    'primaryBorderColor': '#F59E0B',
    'lineColor': '#818CF8',
    'clusterBkg': '#0F141C',
    'clusterBorder': '#2B374A',
    'edgeLabelBackground': '#18202E'
  }
}}%%
graph LR
    P[Plaintext Password / TOTP / Notes] --> E1[AES-256-GCM + AAD]
    subgraph VK ["VaultKeyMaterial (Unwrapped in RAM, Zeroized on Lock)"]
        FK[256-bit Field Key]
        DBK[256-bit SQLCipher Passphrase]
    end
    subgraph WRAP ["Key Wrapping (At Rest in DataStore)"]
        MP[Master PIN / Passphrase] --> A2[Argon2id KEK]
        A2 --> ENV[AES-256-GCM Wrapped Envelope]
        BIO[BIOMETRIC_STRONG Keystore Key] -.-> ENV2[Optional Biometric Wrapped Copy]
    end
    ENV --> VK
    ENV2 -.-> VK
    FK --> E1
    E1 --> C[Field Ciphertext]
    C --> E2[SQLCipher DB]
    DBK --> E2
    E2 --> D[(Encrypted SQLite File on Disk)]

    classDef gold fill:#131A26,stroke:#F59E0B,stroke-width:1.5px,color:#FDE68A;
    classDef indigo fill:#1E1B4B,stroke:#818CF8,stroke-width:1.5px,color:#E0E7FF;
    classDef emerald fill:#064E3B,stroke:#34D399,stroke-width:1.5px,color:#A7F3D0;
    classDef storage fill:#18202E,stroke:#FBBF24,stroke-width:2px,color:#FDE68A;

    class P,C,E1,E2 gold;
    class FK,DBK emerald;
    class MP,A2,ENV,BIO,ENV2 indigo;
    class D storage;

    style VK fill:#052e25,stroke:#34D399,stroke-width:2px,color:#A7F3D0
    style WRAP fill:#151238,stroke:#818CF8,stroke-width:2px,color:#C7D2FE
```

> [!NOTE]
> **At-rest protection (v2.0.0)**: The random 256-bit SQLCipher passphrase and 256-bit field encryption key (`VaultKeyMaterial`) are wrapped using **Argon2id** + AES-256-GCM under the user's Master PIN/Passphrase (and optionally wrapped separately under a `BIOMETRIC_STRONG` Android Keystore key). The database is not opened until authentication succeeds and is closed with in-memory keys zeroized upon lock. Existing v1.x installs migrate automatically on first Master unlock.

### 1. Hardware Security Module (Android KeyStore)
Cryptographic keys in Android Keystore are used for hardware-bound biometric unwrapping and local audit signing. Hardware backing is device-dependent and is reported only when the platform confirms TEE or StrongBox:
- **Biometric Key (`KunjikaBiometricKey`)**: AES-256-GCM key with `setUserAuthenticationRequired(true)` and `setInvalidatedByBiometricEnrollment(true)` that wraps/unwraps `VaultKeyMaterial` via `BiometricPrompt.CryptoObject`.
- **Identity Key (`KunjikaIdentityKey`)**: Elliptic curve (`secp256r1`) key used to sign local audit-chain blocks.
- **Ledger HMAC Key (`KunjikaLedgerHmacKey`)**: HMAC-SHA256 key used to protect vault metadata in audit blocks.

### 2. Database & Field Protection (SQLCipher + VaultCrypto)
- **Master-Credential-Bound Vault Key**: SQLCipher and field-level AES-256-GCM encryption (passwords, TOTP secrets, notes, and generator history) derive their access strictly from `VaultKeyMaterial`, wrapped under **Argon2id** (19 MiB memory, 3 iterations, parallelism 1) using the user's Master PIN or alphanumeric Master Passphrase.
- **PIN / Passphrase Verification**: Newly set credentials use Argon2id with constant-time comparison and exponential monotonic-clock lockout after 5 failures. Legacy PBKDF2 hashes upgrade automatically on successful unlock. Changing the Master credential requires verifying the current credential first.
- **Strict Duress / Decoy Isolation**: Entering the Duress PIN never opens the real SQLCipher database, blocks Autofill from serving real credentials, isolates Security Audit and Audit Ledger views, and exports only decoy items.
- **No Static Keys**: There are no hardcoded or static decryption keys anywhere in the application code.

---

##  Biometric App Access

Kunjika requires `BIOMETRIC_STRONG` (Class 3) hardware authentication. After the user unlocks with their Master PIN/Passphrase, they may bind `VaultKeyMaterial` to `KunjikaBiometricKey` via `BiometricPrompt.CryptoObject`. Future biometric unlocks cryptographically unwrap `VaultKeyMaterial` inside the hardware-authenticated `Cipher`; if biometric enrollment changes (`KeyPermanentlyInvalidatedException`), the wrapped key is cleared and the user must unlock with their Master credential to re-enroll.

An Android Keystore AES-GCM key is configured to require biometric authorization. Hardware backing and enrollment invalidation behavior depend on the device and Android implementation. PINs and credentials can exist temporarily in app memory; Kotlin/Java strings cannot be reliably zeroed.

---

##  Local Signed Audit Chain

Kunjika maintains a locally signed hash chain intended to make some edits detectable. It is not an immutable blockchain and cannot reliably detect full ledger deletion, tail truncation, or an attacker controlling the app and its signing environment.

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'darkMode': true,
    'background': '#07090E',
    'mainBkg': '#0F141C',
    'primaryColor': '#131A26',
    'primaryTextColor': '#F8FAFC',
    'primaryBorderColor': '#F59E0B',
    'lineColor': '#818CF8',
    'clusterBkg': '#0F141C',
    'clusterBorder': '#2B374A',
    'edgeLabelBackground': '#18202E'
  }
}}%%
graph RL
    B1[Block 0: Genesis]
    B2[Block 1: Created Entry]
    B3[Block 2: Updated Entry]
    B4[Block 3: Web Drop Export]
    
    B2 -- "prevHash" --> B1
    B3 -- "prevHash" --> B2
    B4 -- "prevHash" --> B3

    subgraph Block ["Block Structure"]
        H[Content Hash SHA-256]
        S[ECDSA Android Keystore Signature]
        T[Timestamp]
        P[Previous Block Hash]
    end
    
    classDef goldBlock fill:#131A26,stroke:#F59E0B,stroke-width:1.5px,color:#FDE68A;
    classDef blockDetail fill:#1E1B4B,stroke:#818CF8,stroke-width:1.5px,color:#E0E7FF;
    
    class B1,B2,B3,B4 goldBlock;
    class H,S,T,P blockDetail;
    
    style Block fill:#151238,stroke:#818CF8,stroke-width:2px,color:#C7D2FE
```

- **Vault Record Digest**: HMAC-SHA-256 of serialized vault row data with a Keystore-held key to resist offline guessing from ledger-only copies. Other audit event digests are not password hashes.
- **Device Keystore Signature**: Signed with a private EC key (`secp256r1`) in Android Keystore; hardware backing varies by device.
- **Cryptographic Chain**: Each block points to the previous block's SHA-256 hash. This can detect some edits, but cannot reliably detect full ledger deletion, tail truncation, or rollback.

---

##  Environmental Integrity & Tamper Protection

Kunjika incorporates multi-layered runtime environmental checks to detect compromised execution environments:

### 1. Real-Time Root Detection
- **Build Tags Analysis**: Scans `Build.TAGS` for `test-keys` indicative of custom, rooted ROMs.
- **System Binary Detection**: Probes filesystem paths for presence of the `su` binary across `/sbin/su`, `/system/bin/su`, `/system/xbin/su`, `/data/local/xbin/su`, `/system/sd/xbin/su`, and `/system/app/Superuser.apk`.
- **Runtime Execution Probe**: Spawns an isolated sub-process executing `which su` to catch stealth root managers that hide binaries from standard directory listings.

### 2. Emulator Environment Detection
Heuristic scanning flags emulated environments to prevent dynamic analysis in automated sandboxes:
- Checks build attributes for `generic`, `unknown`, `google_sdk`, `Android SDK built for x86`, and `vbox86p`.
- Inspects hardware configuration strings for `goldfish` and `ranchu` emulation architectures.
- Identifies virtualized manufacturers such as `Genymotion`.

### 3. KeyStore Security Level
- Reports Android's key security level (software, TEE, or StrongBox where available). This is device-reported information, not independent key attestation.
- Client-only Play Integrity token requests were removed in v2.0.0 to preserve the strict zero-network posture.

---

##  Direct Web Drop Cryptographic Protocol

Web Drop transfers a selected credential directly over Bluetooth without a cloud relay or account. The hosted companion page needs to be loaded in the browser first, and the receiving computer must be trusted.

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'darkMode': true,
    'background': '#07090E',
    'mainBkg': '#0F141C',
    'primaryColor': '#131A26',
    'primaryTextColor': '#F8FAFC',
    'primaryBorderColor': '#F59E0B',
    'lineColor': '#818CF8',
    'clusterBkg': '#0F141C',
    'clusterBorder': '#2B374A',
    'edgeLabelBackground': '#18202E'
  }
}}%%
graph TD
    subgraph Browser [" Web Companion (best-effort memory cleanup)"]
        B_KP[Generate Ephemeral P-256 Keypair] --> QR[Display One-minute QR]
        B_SAS[Derive transcript comparison code]
        B_DEC[AES-256-GCM Decrypt]
        WIPE[Clear visible fields on close]
    end

    subgraph Phone [" Kunjika Android App"]
        CAM[Scan QR Code via CameraX] --> P_KP[Validate session & Generate P-256 Key]
        P_KP --> ECDH[Derive Shared Secret via HKDF]
        ECDH --> P_SAS[Compute 6-Digit Visual SAS]
        P_SAS --> BIO{Biometric Authorization}
        BIO -->|Success| P_ADV[Advertise session BLE service]
        P_ADV --> P_ENC[AES-256-GCM Encrypt after code confirmation]
        P_ENC --> BLE_TX[BLE GATT Server Stream with Retries]
        P_ENC --> LEDGER[Record EXPORT_BLE in local signed audit chain]
    end

    QR -.->|Visual Scan| CAM
    P_SAS <===>|Compare on both screens before send| B_SAS
    BLE_TX ==>|Web Bluetooth GATT Chunks| B_DEC
    B_DEC --> WIPE

    classDef browserNode fill:#1E1B4B,stroke:#818CF8,stroke-width:1.5px,color:#E0E7FF;
    classDef phoneNode fill:#131A26,stroke:#F59E0B,stroke-width:1.5px,color:#FDE68A;
    classDef greenNode fill:#064E3B,stroke:#34D399,stroke-width:1.5px,color:#A7F3D0;

    class B_KP,QR,B_SAS,B_DEC,WIPE browserNode;
    class CAM,P_KP,ECDH,P_SAS,BIO,P_ADV,P_ENC,BLE_TX,LEDGER phoneNode;
    class BIO greenNode;

    style Browser fill:#151238,stroke:#818CF8,stroke-width:2px,color:#C7D2FE
    style Phone fill:#0F141C,stroke:#F59E0B,stroke-width:2px,color:#FDE68A
```

### Cryptographic Guarantees:
1. **Short-lived QR sessions**:
   - The phone enforces a 60-second time window and remembers recently consumed session IDs while its process remains alive. This does not authenticate the companion page.
2. **Ephemeral ECDH P-256 Key Agreement**:
   - Both devices generate single-use EC P-256 keypairs.
   - Android parses the browser's 65-byte uncompressed public key (`0x04 || X || Y`) and computes the Diffie-Hellman shared secret.
   - HKDF-SHA-256 derives separate encryption and pairing-code keys, bound to the session ID and both public keys.
3. **Visual Short Authentication String (SAS)**:
   - The phone derives a six-digit comparison code from the session transcript after scanning the QR. After biometric authorization, the user clicks **Pair Bluetooth** on the computer, compares both screens, confirms in the browser, then approves the send on the phone.
4. **Hardware Biometric Authorization**:
   - Android `BiometricPrompt` (`BIOMETRIC_STRONG`) must succeed before BLE advertising begins.
5. **BLE GATT Transfer with Reliable Chunking**:
   - Phone registers its GATT service and advertises a per-session random UUID only after biometric approval; advertising begins after Android reports successful service registration.
   - Transmits AES-256-GCM ciphertext in sequence-numbered chunks with notification retries for error-free delivery.
6. **Best-effort cleanup**:
   - The browser does not automatically copy passwords. Closing the transfer view clears visible credential fields and drops references, but JavaScript cannot guarantee memory erasure or delete operating-system clipboard history.
7. **Local Audit Trail**:
   - Web Drop records an `EXPORT_BLE` event in the local signed audit chain. The chain can help detect some edits but is not immutable and cannot guarantee detection of deletion or rollback.

---

##  Backup Security
- **Encrypted Vault Backups (v3)**: Password-protected portable vault exports encrypted with **Argon2id** + AES-256-GCM with AAD header binding (backward compatible with legacy v1/v2 PBKDF2 exports).
- **No Unencrypted Key PDFs**: Unencrypted local database key PDF generation was removed in v2.0.0 so raw keys are never written to cache storage.
