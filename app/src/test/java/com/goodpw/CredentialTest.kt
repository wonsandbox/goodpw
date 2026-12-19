package com.goodpw

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CredentialTest {
    private val credential = Credential("Mail", "mail-id", "secret", "Personal inbox")

    @Test
    fun searchMatchesKeywordAndNotesIgnoringCase() {
        assertTrue(credential.matches("mai"))
        assertTrue(credential.matches("INBOX"))
        assertFalse(credential.matches("secret"))
    }
}
