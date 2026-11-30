package com.superate.app

/**
 * Pure validation rules for the authentication forms.
 *
 * These checks improve input quality only. They do not authenticate users,
 * reserve usernames, or submit registration/recovery requests.
 */
object AuthValidation {
    private val emailPattern = Regex("^[A-Za-z0-9.!#$%&'*+/=?^`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+$")

    fun validateLogin(username: String, password: String): String? = when {
        username.isBlank() -> "Introduce tu nombre de usuario."
        password.isBlank() -> "Introduce tu contraseña."
        else -> null
    }

    fun validateRegistration(
        fullName: String,
        username: String,
        email: String,
        password: String,
        confirmation: String
    ): String? = when {
        fullName.trim().length < 2 -> "Introduce tu nombre completo."
        username.trim().length !in 3..24 -> "El nombre de usuario debe tener entre 3 y 24 caracteres."
        !username.trim().matches(Regex("^[A-Za-z0-9._-]+$")) ->
            "El usuario solo puede contener letras, números, punto, guion y guion bajo."
        !emailPattern.matches(email.trim()) -> "Introduce un correo electrónico válido."
        password.length < 8 -> "La contraseña debe tener al menos 8 caracteres."
        password.none { it.isLetter() } || password.none { it.isDigit() } ->
            "La contraseña debe incluir al menos una letra y un número."
        password != confirmation -> "Las contraseñas no coinciden."
        else -> null
    }

    fun validateRecovery(account: String): String? =
        if (account.isBlank()) "Introduce tu nombre de usuario o correo electrónico." else null
}
