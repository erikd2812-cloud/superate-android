package com.superate.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthValidationTest {
    @Test fun loginRequiresUsernameAndPassword() {
        assertEquals("Introduce tu nombre de usuario.", AuthValidation.validateLogin(" ", "secret1"))
        assertEquals("Introduce tu contraseña.", AuthValidation.validateLogin("erik", " "))
        assertNull(AuthValidation.validateLogin("erik", "secret1"))
    }

    @Test fun registrationRejectsMissingAndMalformedFields() {
        assertEquals("Introduce tu nombre completo.", AuthValidation.validateRegistration("", "erik", "e@x.com", "secret123", "secret123"))
        assertEquals("El nombre de usuario debe tener entre 3 y 20 caracteres.", AuthValidation.validateRegistration("Erik D", "ab", "e@x.com", "secret123", "secret123"))
        assertEquals("El usuario solo puede contener letras, números y guion bajo.", AuthValidation.validateRegistration("Erik D", "erik-name", "e@x.com", "secret123", "secret123"))
        assertEquals("Introduce un correo electrónico válido.", AuthValidation.validateRegistration("Erik D", "erik", "not-an-email", "secret123", "secret123"))
    }

    @Test fun registrationRequiresStrongMatchingPassword() {
        assertEquals("La contraseña debe tener al menos 8 caracteres.", AuthValidation.validateRegistration("Erik D", "erik", "e@x.com", "abc123", "abc123"))
        assertEquals("La contraseña debe incluir al menos una letra y un número.", AuthValidation.validateRegistration("Erik D", "erik", "e@x.com", "abcdefgh", "abcdefgh"))
        assertEquals("Las contraseñas no coinciden.", AuthValidation.validateRegistration("Erik D", "erik", "e@x.com", "secret123", "secret124"))
        assertNull(AuthValidation.validateRegistration("Erik D", "erik", "e@x.com", "secret123", "secret123"))
    }

    @Test fun webRegistrationRequiresAllOfficialFieldsAndAcceptsValidPhone() {
        assertNull(
            AuthValidation.validateWebRegistration(
                "Erik David", "Erik D.", "erik_d", "erik@example.com",
                "2000-01-15", "+1", "2125550198", "password123", "password123"
            )
        )
    }

    @Test fun webRegistrationRejectsInvalidBirthDateAndPhone() {
        assertEquals(
            "Introduce una fecha de nacimiento válida.",
            AuthValidation.validateWebRegistration(
                "Erik David", "Erik D.", "erik_d", "erik@example.com",
                "not-a-date", "+1", "2125550198", "password123", "password123"
            )
        )
        assertEquals(
            "Comprueba el código de país y el número de teléfono.",
            AuthValidation.validateWebRegistration(
                "Erik David", "Erik D.", "erik_d", "erik@example.com",
                "2000-01-15", "+1", "123", "password123", "password123"
            )
        )
    }

    @Test fun webRecoveryRequiresAnEmailAddress() {
        assertEquals("Introduce un correo electrónico válido.", AuthValidation.validateWebRecovery("erik"))
        assertNull(AuthValidation.validateWebRecovery("erik@example.com"))
    }

    @Test fun recoveryRequiresAnAccountIdentifier() {
        assertEquals("Introduce tu nombre de usuario o correo electrónico.", AuthValidation.validateRecovery(" "))
        assertNull(AuthValidation.validateRecovery("erik"))
    }
}
