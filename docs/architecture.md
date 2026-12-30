#  Kunjika Architecture

[![Version](https://img.shields.io/badge/version-2.0.0-F59E0B?style=flat-square&labelColor=07090E&color=F59E0B)](../RELEASE_NOTES.md)
[![Theme](https://img.shields.io/badge/theme-Obsidian%20Gold%20%26%20Midnight%20Indigo-F59E0B?style=flat-square&labelColor=1E1B4B&color=F59E0B)](features.md)
[![Design](https://img.shields.io/badge/pattern-Clean%20MVVM%20%2B%20Compose-818CF8?style=flat-square&labelColor=1E1B4B&color=818CF8)](architecture.md)
[![Security Core](https://img.shields.io/badge/security%20core-Android%20Keystore%20%2B%20SQLCipher-34D399?style=flat-square&labelColor=064E3B&color=34D399)](security.md)

Kunjika uses a local-first architecture with Android Keystore and encrypted local storage. Hardware backing varies by device, and Bluetooth, operating-system integrations, and the receiving computer remain in scope.

---

##  High-Level Component Architecture

The architecture encrypts vault data at rest and uses authenticated encryption for Web Drop payloads in transit. The Android app removes its `INTERNET` permission; Bluetooth and other operating-system integrations are still communication channels.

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
graph TB
    %% Definitions
    subgraph UI [" UI Layer (Jetpack Compose & Material 3)"]
        Nav[MainNavigation]
        Auth[Auth Screen]
        Gen[Generator Screen & History]
        Vault[Vault Screen]
        Audit[Security Audit & Integrity]
        Settings[Settings Screen]
        WebDrop[Web Drop Scanner Dialog]
        Glossy[Glossy Design System]
    end

    subgraph VM [" ViewModel Layer"]
        AVM[AuthViewModel]
        GVM[GeneratorViewModel]
        VVM[VaultViewModel]
        SVM[SettingsViewModel]
    end

    subgraph Domain [" Security & Core Logic"]
        direction LR
        KD[KeyDerivation Argon2id]
        VC[VaultCrypto & VaultSession]
        BC[BlockchainManager]
        KE[KeystoreManager]
        QR[QrEncryptionManager]
        BK[BiometricKeyManager]
        TOTP[TotpManager]
        WDC[WebDropCrypto]
        BLE[KunjikaBlePeripheral]
        SEC[SecurityManager]
    end

    subgraph Data [" Data Layer (Persistence)"]
        Repo[PasswordRepository]
        Room[(Room + SQLCipher)]
        DS[(UserPreferences / DataStore)]
    end

    %% Connections
    Nav --> Auth & Gen & Vault & Audit & Settings
    Auth & Gen & Vault & Audit & Settings -.-> Glossy
    Auth --> AVM
    Gen --> GVM
    Vault --> VVM
    Audit --> VVM
    Settings --> SVM
    Vault -.-> WebDrop

    GVM & VVM & SVM --> Repo
    AVM & SVM --> DS
    
    Repo --> VC & BC & KE & TOTP
    Repo --> Room
    DS --> KD & VC
    
    VVM --> QR & WDC & BLE
    AVM --> BK & VC & SEC
    Audit --> SEC

    %% Styling with Obsidian Gold & Midnight Indigo
    classDef ui fill:#131A26,stroke:#F59E0B,stroke-width:1.5px,color:#FDE68A;
    classDef vm fill:#1E1B4B,stroke:#818CF8,stroke-width:1.5px,color:#E0E7FF;
    classDef core fill:#064E3B,stroke:#34D399,stroke-width:1.5px,color:#A7F3D0;
    classDef data fill:#18202E,stroke:#FBBF24,stroke-width:1.5px,color:#FDE68A;

    class UI,Nav,Auth,Gen,Vault,Audit,Settings,WebDrop,Glossy ui;
    class VM,AVM,GVM,VVM,SVM vm;
    class Domain,KD,VC,BC,KE,QR,BK,TOTP,WDC,BLE,SEC core;
    class Data,Repo,Room,DS data;

    style UI fill:#0F141C,stroke:#F59E0B,stroke-width:2px,color:#FDE68A
    style VM fill:#151238,stroke:#818CF8,stroke-width:2px,color:#C7D2FE
    style Domain fill:#052e25,stroke:#34D399,stroke-width:2px,color:#A7F3D0
    style Data fill:#18202E,stroke:#FBBF24,stroke-width:2px,color:#FDE68A
```

> [!NOTE]
> **Layered Decoupling**: The **UI Layer** interacts through **ViewModels**, delegating cryptographic operations to security managers. Vault records are stored in Room + SQLCipher; DataStore contains app preferences and PIN-related values, some of which are separately wrapped or hashed.

---

##  Core Data Flows

### 1. Double-Lock Master-Bound Encryption Flow
Kunjika implements a two-stage encryption pipeline bound to the user's Master PIN or alphanumeric Master Passphrase:
1. **Field-Level Encryption (`VaultCrypto`)**: Passwords, TOTP secrets, vault notes, and generator history are encrypted with AES-256-GCM (context-bound AAD) using the 256-bit `fieldKey` inside `VaultKeyMaterial` (with transparent legacy decryption for v1.x Keystore-encrypted records).
2. **Database-Level Encryption (`SQLCipher`)**: SQLCipher opens **only after Master authentication** using the random 256-bit `dbPassphrase` unwrapped from `VaultKeyMaterial` via Argon2id (or hardware `BIOMETRIC_STRONG` `CryptoObject`). On lock or Duress entry, in-memory key bytes are zeroized and `AppDatabase` is closed.

### 2. Hardware-Verified Biometric Unwrapping
Biometric unlock strictly requires `BIOMETRIC_STRONG` (Class 3). After unlocking with the Master PIN/Passphrase, the user can bind `VaultKeyMaterial` to `KunjikaBiometricKey` (`setUserAuthenticationRequired(true)`, `setInvalidatedByBiometricEnrollment(true)`). Future unlocks cryptographically decrypt `VaultKeyMaterial` inside the hardware-authorized `Cipher`.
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
    participant User as  User
    participant Auth as  AuthScreen / AuthViewModel
    participant Bio as  BiometricPrompt (BIOMETRIC_STRONG)
    participant KS as  Android KeyStore (TEE)
    participant Prefs as  UserPreferences (DataStore)
    participant DB as  Room + SQLCipher

    User->>Auth: Enter Master PIN / Passphrase
    Auth->>Prefs: Derive Argon2id KEK & unwrap VaultKeyMaterial
    Auth->>DB: Open SQLCipher with unwrapped dbPassphrase
    User->>Bio: Optional: Enroll hardware biometric unlock
    Bio->>KS: Authorize KunjikaBiometricKey encryption cipher
    Auth->>Prefs: Store AES-GCM biometric-wrapped VaultKeyMaterial + IV

    %% Subsequent Biometric Unlock
    User->>Bio: Authenticate with enrolled biometric
    Bio->>KS: Authorize decryption CryptoObject
    Auth->>Prefs: Unwrap VaultKeyMaterial via CryptoObject cipher
    Auth->>DB: Open SQLCipher with unwrapped dbPassphrase
```

### 3. Local Signed Audit Chain
Mutations write signed entries to a local hash chain:
- **Vault Row Digest**: HMAC-SHA-256 of the modified serialized row using a Keystore-held key.
- **Keystore Signature**: Signed with an elliptic curve (`secp256r1`) private key in Android Keystore; hardware backing varies by device.
- **Signed Hash Chain**: Blocks link to the previous block and use a local Keystore signing key. This is tamper-evident for some edits, but cannot reliably detect full deletion, tail truncation, or compromise of the running app.

### 4. Environmental Integrity & Tamper Protection
Kunjika performs purely local environmental diagnostics (no network calls):
- **Root Verification**: Checks for `su` binaries across system locations, inspects `Build.TAGS` for `test-keys`, and executes a runtime `which su` probe with a 1-second timeout.
- **Emulator Verification**: Inspects build properties, brand/device markers, hardware signatures (`goldfish`, `ranchu`), and product names (`google_sdk`, `vbox86p`).
- **Keystore Security Level**: Reports whether Android Keystore identifies a key as software, TEE, or StrongBox backed. This is a device-provided signal, not independent attestation.

### 5. Direct Web Drop Flow (BLE GATT with Reassembly)
Enables secure transmission of passwords to desktop browsers without network access:
- **Ephemeral ECDH and HKDF**: Both sides derive transcript-bound keys from ephemeral P-256 keys, the session ID, and both public keys.
- **Pairing confirmation**: The phone derives its six-digit code after scanning the QR. After biometric authorization and GATT service registration, it advertises; the user clicks **Pair Bluetooth** in the browser, compares the codes, confirms in the browser, then approves sending on the phone.
- **Per-session BLE service**: A random service UUID is advertised only after biometric approval and successful asynchronous GATT service registration; the phone sends AES-256-GCM ciphertext over BLE.
- **Audit Log**: An `EXPORT_BLE` event is appended to the local signed audit chain, which can detect some edits but is not immutable.

---

##  Technology Stack & Dependencies

| Component | Technology | Version | Purpose |
| :--- | :--- | :--- | :--- |
| **Language** | Kotlin | `2.5.0` | Android app implementation |
| **Build System** | Android Gradle Plugin (AGP) | `9.5.3` | Android build toolchain |
| **Compiler Plugin** | KSP (Kotlin Symbol Processing) | `2.3.12` | Room annotation processing |
| **UI Toolkit** | Jetpack Compose (BOM) | `2026.12.00` | Declarative UI with Material 3 |
| **Navigation** | Navigation Compose | `2.10.2` | In-app navigation |
| **Database** | Room + SQLCipher | `2.8.5` / `4.22.0` | Encrypted local SQLite database (deferred until Master unlock) |
| **Key Derivation** | BouncyCastle (`bcprov-jdk18on`) | `1.87` | Argon2id KDF for Master credentials, key wrapping, and v3 backups |
| **Biometrics** | AndroidX Biometric | `1.4.0` | `BIOMETRIC_STRONG` authentication & `CryptoObject` key unwrapping |
| **Preferences** | Jetpack DataStore | `1.3.0` | Local key-value settings & wrapped vault key envelopes |
| **Camera & Barcode** | CameraX + ML Kit Barcode | `1.7.0` / `17.3.0` | QR code scanning for offline sync and Web Drop |
| **Bluetooth** | Android Bluetooth Low Energy | Android platform API | BLE GATT peripheral server for Web Drop |
| **Desktop Companion**| HTML5 / Vanilla JS / WebCrypto | Native | Browser receiver with best-effort memory cleanup |
