package com.superate.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthValidationTest {
    @Test fun loginRequiresUsernameAndPassword() {
        assertEquals("Introduce tu nombre de usuario.", AuthValidation.validateLogin(" ", "secret1"))
        assertEquals("El nombre de usuario debe tener entre 3 y 20 caracteres y usar solo letras, números o guion bajo.", AuthValidation.validateLogin("erik.name", "secret1"))
        assertEquals("Introduce tu contraseña.", AuthValidation.validateLogin("erik", " "))
        assertNull(AuthValidation.validateLogin("erik_23", "secret1"))
    }

    @Test fun registrationMatchesBackendUsernameConstraints() {
        assertEquals("Introduce tu nombre completo.", AuthValidation.validateRegistration("", "erik", "e@x.com", "secret123", "secret123"))
        assertEquals("El nombre de usuario debe tener entre 3 y 20 caracteres y usar solo letras, números o guion bajo.", AuthValidation.validateRegistration("Erik D", "ab", "e@x.com", "secret123", "secret123"))
        assertEquals("El nombre de usuario debe tener entre 3 y 20 caracteres y usar solo letras, números o guion bajo.", AuthValidation.validateRegistration("Erik D", "erik.name", "e@x.com", "secret123", "secret123"))
        assertEquals("Introduce un correo electrónico válido.", AuthValidation.validateRegistration("Erik D", "erik", "not-an-email", "secret123", "secret123"))
        assertNull(AuthValidation.validateRegistration("Erik D", "erik_23", "e@x.com", "secret123", "secret123"))
    }

    @Test fun registrationRequiresStrongMatchingPassword() {
        assertEquals("La contraseña debe tener al menos 8 caracteres.", AuthValidation.validateRegistration("Erik D", "erik", "e@x.com", "abc123", "abc123"))
        assertEquals("La contraseña debe incluir al menos una letra y un número.", AuthValidation.validateRegistration("Erik D", "erik", "e@x.com", "abcdefgh", "abcdefgh"))
        assertEquals("Las contraseñas no coinciden.", AuthValidation.validateRegistration("Erik D", "erik", "e@x.com", "secret123", "secret124"))
        assertNull(AuthValidation.validateRegistration("Erik D", "erik", "e@x.com", "secret123", "secret123"))
    }

    @Test fun recoveryRequiresAnAccountIdentifier() {
        assertEquals("Introduce tu nombre de usuario o correo electrónico.", AuthValidation.validateRecovery(" "))
        assertNull(AuthValidation.validateRecovery("erik"))
    }
}
