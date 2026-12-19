package com.goodpw

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import javax.crypto.AEADBadTagException

class VaultCryptoTest {
    @Test
    fun encryptsWithFreshNoncesAndRejectsTamperedData() {
        val key = ByteArray(32) { it.toByte() }
        val plaintext = "password data".toByteArray()
        val first = VaultCrypto.encrypt(key, plaintext)
        val second = VaultCrypto.encrypt(key, plaintext)

        assertNotEquals(first.nonce.toList(), second.nonce.toList())
        assertArrayEquals(plaintext, VaultCrypto.decrypt(key, first.nonce, first.bytes))

        val tampered = first.bytes.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        try {
            VaultCrypto.decrypt(key, first.nonce, tampered)
            throw AssertionError("Tampered ciphertext must fail authentication")
        } catch (_: AEADBadTagException) {
            // Expected: GCM authentication rejects modified ciphertext.
        }
    }
}
