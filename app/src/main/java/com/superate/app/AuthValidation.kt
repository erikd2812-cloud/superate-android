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
        username.trim().length !in 3..20 -> "El nombre de usuario debe tener entre 3 y 20 caracteres."
        !username.trim().matches(Regex("^[A-Za-z0-9_]+$")) ->
            "El usuario solo puede contener letras, números y guion bajo."
        !emailPattern.matches(email.trim()) -> "Introduce un correo electrónico válido."
        password.length < 8 -> "La contraseña debe tener al menos 8 caracteres."
        password.none { it.isLetter() } || password.none { it.isDigit() } ->
            "La contraseña debe incluir al menos una letra y un número."
        password != confirmation -> "Las contraseñas no coinciden."
        else -> null
    }

    fun validateWebRegistration(
        fullName: String,
        publicName: String,
        username: String,
        email: String,
        birthDate: String,
        countryCode: String,
        phoneNumber: String,
        password: String,
        confirmation: String
    ): String? {
        val nameParts = fullName.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (fullName.trim().length < 5 || nameParts.size < 2) return "Introduce tu nombre completo."
        if (!Regex("""^[\p{L}\p{M}\p{N}][\p{L}\p{M}\p{N} ._'’-]{1,39}$""").matches(publicName.trim())) {
            return "Introduce un nombre público válido (2–40 caracteres)."
        }
        if (!username.trim().matches(Regex("""^[A-Za-z0-9_]{3,20}$"""))) {
            return "El usuario debe tener entre 3 y 20 caracteres: letras, números o guion bajo."
        }
        if (!emailPattern.matches(email.trim())) return "Introduce un correo electrónico válido."
        val date = runCatching { java.time.LocalDate.parse(birthDate.trim()) }.getOrNull()
        if (date == null || date.isAfter(java.time.LocalDate.now())) return "Introduce una fecha de nacimiento válida."
        val digits = phoneNumber.filter(Char::isDigit)
        val validPhone = when (countryCode.trim()) {
            "+1" -> digits.length == 10 && Regex("""^[2-9]\d{2}[2-9]\d{6}$""").matches(digits)
            "+34" -> digits.length == 9 && Regex("""^[67]\d{8}$""").matches(digits)
            "+52" -> digits.length == 10 && Regex("""^[2-9]\d{9}$""").matches(digits)
            "+53" -> digits.length == 8 && Regex("""^5\d{7}$""").matches(digits)
            "+54" -> digits.length in 10..11 && Regex("""^[1-9]\d{9,10}$""").matches(digits)
            "+55" -> digits.length == 11 && Regex("""^\d{2}9\d{8}$""").matches(digits)
            "+56" -> digits.length == 9 && Regex("""^9\d{8}$""").matches(digits)
            "+57" -> digits.length == 10 && Regex("""^3\d{9}$""").matches(digits)
            "+58" -> digits.length == 10 && Regex("""^4\d{9}$""").matches(digits)
            "+591" -> digits.length == 8 && Regex("""^[67]\d{7}$""").matches(digits)
            "+593" -> digits.length == 9 && Regex("""^9\d{8}$""").matches(digits)
            "+502" -> digits.length == 8 && Regex("""^[3-9]\d{7}$""").matches(digits)
            "+503" -> digits.length == 8 && Regex("""^[67]\d{7}$""").matches(digits)
            "+504" -> digits.length == 8 && Regex("""^[3789]\d{7}$""").matches(digits)
            "+505" -> digits.length == 8 && Regex("""^[578]\d{7}$""").matches(digits)
            "+506" -> digits.length == 8 && Regex("""^[678]\d{7}$""").matches(digits)
            "+507" -> digits.length == 8 && Regex("""^6\d{7}$""").matches(digits)
            "+51" -> digits.length == 9 && Regex("""^9\d{8}$""").matches(digits)
            "+44" -> digits.length == 10 && Regex("""^7\d{9}$""").matches(digits)
            else -> false
        }
        if (!validPhone) return "Comprueba el código de país y el número de teléfono."
        if (password.length < 8) return "La contraseña debe tener al menos 8 caracteres."
        if (password != confirmation) return "Las contraseñas no coinciden."
        return null
    }

    fun validateWebRecovery(email: String): String? =
        if (!emailPattern.matches(email.trim())) "Introduce un correo electrónico válido." else null

    fun validateRecovery(account: String): String? =
        if (account.isBlank()) "Introduce tu nombre de usuario o correo electrónico." else null
}
