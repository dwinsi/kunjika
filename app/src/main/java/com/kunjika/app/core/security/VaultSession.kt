package com.kunjika.app.core.security

import android.os.SystemClock

/**
 * In-process vault session state shared between the UI and the Android Autofill service.
 *
 * Strictly distinguishes between LOCKED, MASTER, and DURESS sessions so that
 * Autofill and backup exports never expose real credentials during Duress/Decoy mode.
 */
object VaultSession {

    enum class SessionMode {
        LOCKED,
        MASTER,
        DURESS
    }

    @Volatile
    var mode: SessionMode = SessionMode.LOCKED
        private set

    @Volatile
    private var keyMaterial: VaultKeyMaterial? = null

    @Volatile
    private var backgroundedAtMillis: Long = 0L

    /** Monotonic clock provider (overrideable in unit tests). */
    @Volatile
    internal var clockMillis: () -> Long = {
        try {
            SystemClock.elapsedRealtime()
        } catch (_: Throwable) {
            System.currentTimeMillis()
        }
    }

    val isUnlocked: Boolean
        get() = mode != SessionMode.LOCKED

    val isMasterUnlocked: Boolean
        get() = mode == SessionMode.MASTER && keyMaterial?.isWiped == false

    val isDecoyActive: Boolean
        get() = mode == SessionMode.DURESS

    @Synchronized
    fun unlockMaster(material: VaultKeyMaterial) {
        keyMaterial?.wipe()
        keyMaterial = material
        backgroundedAtMillis = 0L
        mode = SessionMode.MASTER
    }

    @Synchronized
    fun unlockDecoy() {
        keyMaterial?.wipe()
        keyMaterial = null
        backgroundedAtMillis = 0L
        mode = SessionMode.DURESS
    }

    @Synchronized
    fun lock() {
        keyMaterial?.wipe()
        keyMaterial = null
        backgroundedAtMillis = 0L
        mode = SessionMode.LOCKED
    }

    @Synchronized
    fun copyDbPassphrase(): ByteArray? {
        if (mode != SessionMode.MASTER) return null
        val material = keyMaterial ?: return null
        return if (material.isWiped) null else material.copyDbPassphrase()
    }

    @Synchronized
    fun copyFieldKey(): ByteArray? {
        if (mode != SessionMode.MASTER) return null
        val material = keyMaterial ?: return null
        return if (material.isWiped) null else material.copyFieldKey()
    }

    @Synchronized
    fun snapshotKeyMaterial(): VaultKeyMaterial? {
        if (mode != SessionMode.MASTER) return null
        val material = keyMaterial ?: return null
        if (material.isWiped) return null
        val dbPass = material.copyDbPassphrase()
        val fieldKey = material.copyFieldKey()
        return try {
            VaultKeyMaterial(dbPass, fieldKey)
        } finally {
            dbPass.fill(0)
            fieldKey.fill(0)
        }
    }

    fun markBackgrounded() {
        backgroundedAtMillis = clockMillis()
    }

    fun markForegrounded() {
        backgroundedAtMillis = 0L
    }

    /**
     * Returns true ONLY when the real Master Vault is unlocked and within the auto-lock timeout.
     * Always returns false when locked or in Duress/Decoy mode.
     */
    @Synchronized
    fun isMasterFresh(timeoutSeconds: Int): Boolean {
        if (!isMasterUnlocked) return false
        val bgAt = backgroundedAtMillis
        if (timeoutSeconds > 0 && bgAt > 0 &&
            clockMillis() - bgAt >= timeoutSeconds * 1000L
        ) {
            lock()
            return false
        }
        return true
    }

    /**
     * Checks whether the current session (Master OR Duress) has exceeded the auto-lock timeout.
     */
    @Synchronized
    fun isSessionTimedOut(timeoutSeconds: Int): Boolean {
        if (mode == SessionMode.LOCKED) return true
        val bgAt = backgroundedAtMillis
        return timeoutSeconds > 0 && bgAt > 0 &&
            clockMillis() - bgAt >= timeoutSeconds * 1000L
    }
}
