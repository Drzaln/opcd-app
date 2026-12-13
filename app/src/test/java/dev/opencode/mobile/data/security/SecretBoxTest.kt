package dev.opencode.mobile.data.security

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretBoxTest {

    private class FakeCipher(
        var failSeal: Boolean = false,
        var failOpen: Boolean = false,
        var throwSeal: Boolean = false,
        var throwOpen: Boolean = false,
    ) : SecretCipher {
        var sealCount = 0

        override fun seal(plaintext: String): String? {
            sealCount++
            if (throwSeal) error("keystore unavailable")
            if (failSeal) return null
            return Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))
        }

        override fun open(payload: String): String? {
            if (throwOpen) error("keystore unavailable")
            if (failOpen || payload.isEmpty()) return null
            return runCatching { String(Base64.getDecoder().decode(payload), Charsets.UTF_8) }.getOrNull()
        }
    }

    private val warnings = mutableListOf<String>()
    private val cipher = FakeCipher()
    private val box = SecretBox(cipher) { warnings += it }

    @Test
    fun sealedValueRoundTrips() {
        val sealed = box.seal("hunter2")!!

        assertTrue(sealed.startsWith(SecretBox.PREFIX))
        assertFalse(sealed.contains("hunter2"))
        assertEquals(SecretBox.Opened("hunter2", migrated = false), box.open(sealed))
    }

    @Test
    fun legacyPlaintextIsReturnedAndNeedsSealing() {
        val opened = box.open("legacy-password")

        assertEquals("legacy-password", opened.value)
        assertTrue(opened.migrated)
        assertEquals(SecretBox.Opened("legacy-password", migrated = false), box.open(box.seal(opened.value!!)!!))
        assertFalse(box.needsSeal(box.seal("legacy-password")))
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun corruptOrUndecryptableValueIsAbsentWithOneWarning() {
        assertEquals(SecretBox.Opened(null, migrated = false), box.open("enc:v1:not-base64!"))
        box.open("enc:v1:not-base64!")
        box.open("enc:v1:another-bad-value")

        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("could not be decrypted"))
    }

    @Test
    fun alreadySealedValuePassesThroughWithoutSealingAgain() {
        val sealed = box.seal("token")!!

        assertEquals(sealed, box.seal(sealed))
        assertEquals(1, cipher.sealCount)
        assertEquals(SecretBox.Opened("token", migrated = false), box.open(sealed))
    }

    @Test
    fun blankValuesStayBlank() {
        assertEquals("", box.seal(""))
        assertEquals(SecretBox.Opened("", migrated = false), box.open(""))
        assertEquals(SecretBox.Opened("", migrated = false), box.open(null))
        assertFalse(box.needsSeal(""))
        assertFalse(box.needsSeal(null))
        assertFalse(box.isSealed(""))
        assertEquals(0, cipher.sealCount)
    }

    @Test
    fun sealingFailureFallsBackForWritesButNeverDoubleWarns() {
        cipher.failSeal = true

        assertNull(box.seal("secret"))
        assertEquals("secret", box.sealOrPlain("secret"))
        assertEquals("another", box.sealOrPlain("another"))
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("plaintext"))
    }

    @Test
    fun cipherExceptionsAreTreatedAsAbsentNotCrashes() {
        cipher.throwOpen = true
        assertEquals(SecretBox.Opened(null, migrated = false), box.open("enc:v1:payload"))
        cipher.throwSeal = true
        assertNull(box.seal("secret"))
        assertEquals("secret", box.sealOrPlain("secret"))
    }

    @Test
    fun sealedLookalikeIsNotReSealed() {
        val raw = "enc:v1:"
        assertTrue(box.isSealed(raw))
        assertFalse(box.needsSeal(raw))
        assertNotEquals(SecretBox.PREFIX + SecretBox.PREFIX, box.seal(raw))
        assertNull(box.open(raw).value)
    }
}
