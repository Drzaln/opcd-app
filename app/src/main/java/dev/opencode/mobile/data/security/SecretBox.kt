package dev.opencode.mobile.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Seals and opens small strings. Implementations do the crypto only; [SecretBox] owns the stored
 * envelope (`enc:v1:…`) and the lazy-migration rules. Tests use a fake implementation because the
 * Android Keystore is not available on the JVM.
 */
interface SecretCipher {
    /** Sealed payload (without the `enc:v1:` prefix), or null when sealing is not possible. */
    fun seal(plaintext: String): String?

    /** Plaintext for a sealed payload, or null when it can't be decrypted. */
    fun open(payload: String): String?
}

/**
 * Encrypts secrets with an AES-256-GCM key that never leaves the Android Keystore. Stored values
 * look like `enc:v1:<base64(iv + ciphertext)>`.
 *
 * Reads tolerate legacy plaintext: [open] returns it with [Opened.migrated] set so the caller can
 * persist the sealed form once. Values that fail to decrypt are reported as absent (with one
 * warning) rather than crashing — a restored backup or a lost Keystore key is the usual cause.
 */
class SecretBox(
    private val cipher: SecretCipher,
    private val warn: (String) -> Unit = { Log.w(TAG, it) },
) {
    data class Opened(
        /** Decrypted plaintext, or null when the stored value was corrupt/unreadable. */
        val value: String?,
        /** True when [value] came from legacy plaintext and the caller should persist it sealed. */
        val migrated: Boolean,
    )

    private val warnedOpen = AtomicBoolean(false)
    private val warnedSeal = AtomicBoolean(false)

    fun isSealed(raw: String?): Boolean = raw != null && raw.startsWith(PREFIX)

    /** True when [raw] is a non-blank legacy plaintext value that should be sealed on read. */
    fun needsSeal(raw: String?): Boolean = !raw.isNullOrEmpty() && !isSealed(raw)

    fun open(raw: String?): Opened {
        if (raw.isNullOrEmpty()) return Opened("", false)
        if (!isSealed(raw)) return Opened(raw, true)
        val payload = raw.substring(PREFIX.length)
        val opened = runCatching { cipher.open(payload) }.getOrNull()
        if (opened == null) {
            if (warnedOpen.compareAndSet(false, true)) {
                warn("A stored secret could not be decrypted; treating it as absent")
            }
            return Opened(null, false)
        }
        return Opened(opened, false)
    }

    /**
     * Sealed form of [value], or null when the cipher can't seal. Already-sealed values pass through
     * untouched so a read-modify-write never double-wraps. Blank values stay blank.
     */
    fun seal(value: String): String? {
        if (value.isEmpty()) return ""
        if (isSealed(value)) return value
        val payload = runCatching { cipher.seal(value) }.getOrNull()
        if (payload == null) {
            if (warnedSeal.compareAndSet(false, true)) {
                warn("Could not encrypt a secret; it will be stored as plaintext")
            }
            return null
        }
        return PREFIX + payload
    }

    /** Best-effort sealed form for writes: keeps the value usable if the Keystore is unavailable. */
    fun sealOrPlain(value: String): String = seal(value) ?: value

    companion object {
        const val PREFIX = "enc:v1:"
        private const val TAG = "SecretBox"
    }
}

/** Android Keystore AES-256-GCM implementation; the key is created on first use. */
class KeystoreSecretCipher(
    private val alias: String = DEFAULT_ALIAS,
) : SecretCipher {

    private val keyLock = Any()

    override fun seal(plaintext: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(iv + ciphertext, Base64.NO_WRAP)
    }.getOrNull()

    override fun open(payload: String): String? = runCatching {
        val bytes = Base64.decode(payload, Base64.NO_WRAP)
        if (bytes.size <= IV_BYTES) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(TAG_BITS, bytes.copyOfRange(0, IV_BYTES)),
        )
        String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
    }.getOrNull()

    private fun key(): SecretKey = synchronized(keyLock) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        generator.generateKey()
    }

    companion object {
        const val DEFAULT_ALIAS = "opencode_secret_box_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_BITS = 256
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
    }
}
