package com.voidphantoms.ping.data

import org.junit.Assert.*
import org.junit.Test

class InputRulesTest {
    @Test fun usernameNormalisationIsStable() {
        assertEquals("ping_user_7", InputRules.normaliseUsername(" @Ping_User_7 "))
    }
    @Test fun usernameValidationHasBoundaries() {
        assertTrue(InputRules.isValidUsername("abc"))
        assertTrue(InputRules.isValidUsername("user_2026"))
        assertFalse(InputRules.isValidUsername("ab"))
        assertFalse(InputRules.isValidUsername("bad name"))
        assertFalse(InputRules.isValidUsername("UPPER"))
    }
    @Test fun emailAndPasswordRulesAreExplicit() {
        assertTrue(InputRules.isValidEmail("hello@example.com"))
        assertFalse(InputRules.isValidEmail("not-an-email"))
        assertTrue(InputRules.isValidPassword("correct-horse"))
        assertFalse(InputRules.isValidPassword("short"))
    }
    @Test fun messageLengthIsBounded() {
        assertFalse(InputRules.isValidMessage("  "))
        assertTrue(InputRules.isValidMessage(" hello "))
        assertFalse(InputRules.isValidMessage("x".repeat(4001)))
    }
}
