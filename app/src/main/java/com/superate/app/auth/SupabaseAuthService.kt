package com.superate.app.auth

import com.superate.app.BuildConfig
import com.superate.app.data.remote.SupabaseWebContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

private const val EMAIL_CONFIRMATION_REDIRECT = "superate://auth?flow=confirmation"
private const val PASSWORD_RECOVERY_REDIRECT = "superate://auth?flow=recovery"

data class SpecialtyRequestRecord(
    val id: Long,
    val specialtyId: String,
    val status: String,
    val submittedAt: String,
    val reviewedAt: String?,
    val reviewNote: String?,
    val revokedAt: String? = null,
    val revocationReason: String? = null
)

data class AdminSpecialtyRequestRecord(
    val requestId: Long,
    val userId: String,
    val username: String,
    val displayName: String,
    val specialtyId: Long,
    val specialtyName: String,
    val categoryName: String,
    val submittedAt: String
)

data class ChatSessionCredentials(val accessToken: String, val userId: String)

data class DeviceSessionInfo(
    val sessionId: String,
    val deviceLabel: String,
    val lastSeenAt: String
)

data class UserProfileRecord(
    val userId: String,
    val username: String,
    val displayName: String,
    val status: String,
    val adminRole: String,
    val email: String = ""
)

data class AdminRegistrationRecord(
    val userId: String,
    val username: String,
    val displayName: String,
    val email: String,
    val submittedAt: String,
    val birthDate: String,
    val phone: String
)

class SupabaseAuthService(private val store: SecureAuthStore) {
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY

    suspend fun register(
        fullName: String,
        publicName: String,
        username: String,
        email: String,
        birthDate: String,
        countryCode: String,
        phoneNumber: String,
        password: String
    ): String = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("email", email.trim().lowercase())
            .put("password", password)
            .put(
                "data",
                JSONObject()
                    .put("name", fullName.trim())
                    .put("public_name", publicName.trim())
                    .put("username", username.trim().lowercase())
                    .put("birth_date", birthDate.trim())
                    .put("country_code", countryCode.trim())
                    .put("phone_number", phoneNumber.filter(Char::isDigit))
            )
        val redirect = URLEncoder.encode(EMAIL_CONFIRMATION_REDIRECT, "UTF-8")
        val result = request("/auth/v1/signup?redirect_to=$redirect", "POST", body, null)
        if (result.code !in 200..299) {
            throw IllegalStateException(registrationError(result.body))
        }
        "Registro recibido. Confirma tu correo y espera la aprobación administrativa."
    }
    suspend fun restoreSession(): Boolean = withContext(Dispatchers.IO) {
        val cached = store.read() ?: return@withContext false
        try {
            restoreSessionOnline(cached)
        } catch (_: IOException) {
            restoreSessionOffline(cached)
        }
    }
    private fun restoreSessionOnline(initial: StoredAuthSession): Boolean {
        var session = initial
        val now = System.currentTimeMillis() / 1000L
        if (session.expiresAtEpochSeconds <= now + 60L) {
            val refreshed = request(
                "/auth/v1/token?grant_type=refresh_token",
                "POST",
                JSONObject().put("refresh_token", session.refreshToken),
                null
            )
            if (refreshed.code !in 200..299) {
                if (refreshed.code == 400 || refreshed.code == 401) {
                    store.clear()
                    return false
                }
                if (refreshed.code >= 500) throw IOException("Auth service temporarily unavailable.")
                return false
            }
            session = session.copy(
                accessToken = refreshed.body.getString("access_token"),
                refreshToken = refreshed.body.optString("refresh_token", session.refreshToken),
                expiresAtEpochSeconds = now + refreshed.body.optLong("expires_in", 3600L)
            )
            store.save(session)
        }

        val user = request("/auth/v1/user", "GET", JSONObject(), session.accessToken)
        if (user.code !in 200..299) {
            if (user.code == 401 || user.code == 403) store.clear()
            if (user.code >= 500) throw IOException("Auth service temporarily unavailable.")
            return false
        }
        val userId = user.body.optString("id")
        if (userId.isBlank() || userId != session.userId) {
            store.clear()
            return false
        }

        val access = request(
            "/rest/v1/user_access?select=status,authorization_version&user_id=eq.$userId",
            "GET", JSONObject(), session.accessToken
        )
        if (access.code !in 200..299) {
            if (access.code == 401 || access.code == 403) store.clear()
            if (access.code >= 500) throw IOException("Authorization service temporarily unavailable.")
            return false
        }
        val accessRow = runCatching { org.json.JSONArray(access.raw).optJSONObject(0) }.getOrNull()
            ?: return false
        if (accessRow.optString("status") != "approved") {
            store.clear()
            return false
        }
        val authorizationVersion = accessRow.optLong("authorization_version", -1L)

        val devices = request("/rest/v1/rpc/list_device_sessions", "POST", JSONObject(), session.accessToken)
        if (devices.code !in 200..299) {
            if (devices.code == 401 || devices.code == 403) store.clear()
            if (devices.code >= 500) throw IOException("Device authorization service temporarily unavailable.")
            return false
        }
        val deviceRows = runCatching { org.json.JSONArray(devices.raw) }.getOrNull() ?: return false
        val authorized = (0 until deviceRows.length()).any { index ->
            val row = deviceRows.optJSONObject(index) ?: return@any false
            row.optString("session_id") == session.sessionId &&
                row.optString("device_id") == store.deviceId() &&
                row.isNull("revoked_at") &&
                row.optLong("authorization_version", -1L) == authorizationVersion
        }
        if (!authorized) {
            store.clear()
            return false
        }

        store.setOfflineMode(false)
        refreshOfflineLease(session)
        return true
    }

    private fun restoreSessionOffline(session: StoredAuthSession): Boolean {
        val lease = store.readOfflineLease() ?: return false
        if (lease.appSessionId != session.sessionId) return false
        val trustedNow = store.trustedNowEpochMillis() ?: return false
        val valid = com.superate.app.domain.security.OfflineLeasePolicy.isValid(
            lease = lease,
            nowEpochMillis = trustedNow,
            expectedUserId = session.userId,
            expectedDeviceId = store.deviceId(),
            expectedAuthorizationVersion = lease.authorizationVersion,
            signatureVerifier = com.superate.app.domain.security.RsaOfflineLeaseSignatureVerifier()
        )
        if (!valid) return false
        store.setOfflineMode(true)
        return true
    }

    private fun refreshOfflineLease(session: StoredAuthSession): Boolean {
        val result = request(
            "/functions/v1/issue-offline-lease",
            "POST",
            JSONObject().put("app_session_id", session.sessionId).put("device_id", store.deviceId()),
            session.accessToken
        )
        if (result.code !in 200..299) return false
        val lease = runCatching {
            com.superate.app.domain.security.OfflineLease(
                issuedAtEpochMillis = result.body.getLong("issued_at_epoch_millis"),
                expiresAtEpochMillis = result.body.getLong("expires_at_epoch_millis"),
                userId = result.body.getString("user_id"),
                deviceId = result.body.getString("device_id"),
                appSessionId = result.body.getString("app_session_id"),
                authorizationVersion = result.body.getLong("authorization_version"),
                signedPayload = result.body.getString("signed_payload"),
                signature = result.body.getString("signature")
            )
        }.getOrNull() ?: return false
        val issuedAt = lease.issuedAtEpochMillis
        if (lease.userId != session.userId || lease.deviceId != store.deviceId() ||
            lease.appSessionId != session.sessionId) return false
        if (!com.superate.app.domain.security.OfflineLeasePolicy.isValid(
                lease, issuedAt, session.userId, store.deviceId(),
                lease.authorizationVersion,
                com.superate.app.domain.security.RsaOfflineLeaseSignatureVerifier()
            )
        ) return false
        return store.saveOfflineLease(lease, issuedAt)
    }

    private fun listDeviceSessions(accessToken: String): List<DeviceSessionInfo> {
        val result = request("/rest/v1/rpc/list_device_sessions", "POST", JSONObject(), accessToken)
        if (result.code !in 200..299) {
            throw IllegalStateException("No se pudieron consultar los dispositivos autorizados.")
        }
        val rows = org.json.JSONArray(result.raw)
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            DeviceSessionInfo(
                sessionId = row.getString("session_id"),
                deviceLabel = row.optString("device_label", "Dispositivo Android"),
                lastSeenAt = row.optString("last_seen_at")
            )
        }
    }

    private fun jwtExpiryEpochSeconds(token: String): Long {
        val payload = token.split(".").getOrNull(1)
            ?: throw IllegalStateException("El servidor devolvió un token no válido.")
        val decoded = android.util.Base64.decode(
            payload,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
        )
        val expiry = JSONObject(String(decoded, Charsets.UTF_8)).optLong("exp", 0L)
        if (expiry <= 0L) throw IllegalStateException("El token no contiene una expiración válida.")
        return expiry
    }
    suspend fun login(username: String, password: String): String = withContext(Dispatchers.IO) {
        val identifier = username.trim()
        val login = if (identifier.contains("@")) {
            request(
                "/auth/v1/token?grant_type=password",
                "POST",
                JSONObject().put("email", identifier.lowercase()).put("password", password),
                null
            )
        } else {
            request(
                "/functions/v1/username-login",
                "POST",
                JSONObject().put("username", identifier.lowercase()).put("password", password),
                null
            )
        }
        if (login.code !in 200..299) {
            throw IllegalStateException(
                when (login.code) {
                    429 -> "Demasiados intentos. Espera un minuto antes de volver a intentarlo."
                    503 -> "El servicio de autenticación no está disponible temporalmente."
                    else -> "Usuario, contraseña o autorización incorrectos. Si acabas de registrarte, espera la aprobación."
                }
            )
        }

        val accessToken = login.body.getString("access_token")
        val refreshToken = login.body.getString("refresh_token")
        val identity = request("/auth/v1/user", "GET", JSONObject(), accessToken)
        val userId = identity.body.optString("id")
        if (identity.code !in 200..299 || userId.isBlank()) {
            request("/auth/v1/logout", "POST", JSONObject(), accessToken)
            throw IllegalStateException("No se pudo confirmar la identidad de la sesión.")
        }

        val suspensionRefresh = request("/rest/v1/rpc/refresh_expired_own_suspension", "POST", JSONObject(), accessToken)
        if (suspensionRefresh.code !in 200..299) {
            request("/auth/v1/logout", "POST", JSONObject(), accessToken)
            throw IllegalStateException(deviceSessionError(suspensionRefresh.body))
        }
        val access = request(
            "/rest/v1/user_access?select=status,authorization_version&user_id=eq.$userId",
            "GET", JSONObject(), accessToken
        )
        if (access.code !in 200..299) {
            request("/auth/v1/logout", "POST", JSONObject(), accessToken)
            throw IllegalStateException("No se pudo verificar el estado de autorización de la cuenta.")
        }
        val accessRow = org.json.JSONArray(access.raw).optJSONObject(0)
        if (accessRow?.optString("status") != "approved") {
            request("/auth/v1/logout", "POST", JSONObject(), accessToken)
            throw IllegalStateException("Tu cuenta todavía no está aprobada para acceder a Supérate.")
        }

        val proposedSessionId = UUID.randomUUID().toString()
        val deviceLabel = "Android ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".take(80)
        val registration = request(
            "/rest/v1/rpc/register_device_session",
            "POST",
            JSONObject()
                .put("p_session_id", proposedSessionId)
                .put("p_device_id", store.deviceId())
                .put("p_device_label", deviceLabel),
            accessToken
        )
        if (registration.code !in 200..299) {
            request("/auth/v1/logout", "POST", JSONObject(), accessToken)
            throw IllegalStateException(deviceSessionError(registration.body))
        }
        val registeredSessionId = runCatching {
            org.json.JSONArray(registration.raw).optJSONObject(0)?.optString("session_id")
        }.getOrNull().orEmpty()
        if (registeredSessionId.isBlank()) {
            request("/auth/v1/logout", "POST", JSONObject(), accessToken)
            throw IllegalStateException("El servidor no devolvió la sesión de dispositivo autorizada.")
        }

        val storedSession = StoredAuthSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtEpochSeconds = jwtExpiryEpochSeconds(accessToken),
            sessionId = registeredSessionId,
            userId = userId
        )
        store.save(storedSession)
        store.setOfflineMode(false)
        runCatching { refreshOfflineLease(storedSession) }
        "Sesión iniciada correctamente."
    }

    fun isOfflineSession(): Boolean = store.isOfflineMode()
    suspend fun logout(): String = withContext(Dispatchers.IO) {
        val session = store.read()
        if (session != null && store.isOfflineMode()) {
            throw IllegalStateException("Necesitas conexión a Internet para cerrar la sesión de forma segura.")
        }
        if (session != null) {
            val revoked = request(
                "/rest/v1/rpc/revoke_device_session",
                "POST",
                JSONObject().put("p_session_id", session.sessionId),
                session.accessToken
            )
            if (revoked.code !in 200..299) {
                throw IllegalStateException("No se pudo revocar la sesión en el servidor. Se conserva la sesión local.")
            }
            request("/auth/v1/logout", "POST", JSONObject(), session.accessToken)
        }
        store.clear()
        "Sesión cerrada."
    }

    suspend fun confirmEmail(accessToken: String): String = withContext(Dispatchers.IO) {
        val result = request("/auth/v1/user", "GET", JSONObject(), accessToken)
        if (result.code !in 200..299) {
            throw IllegalStateException("No se pudo confirmar el correo. El enlace puede haber caducado; solicita uno nuevo.")
        }
        if (result.body.optString("email_confirmed_at").isBlank()) {
            throw IllegalStateException("Supabase todavía no confirma el correo. Abre el enlace original del mensaje e inténtalo otra vez.")
        }
        "Correo confirmado. Tu solicitud de cuenta sigue pendiente de aprobación administrativa."
    }

    suspend fun updatePassword(accessToken: String, newPassword: String): String = withContext(Dispatchers.IO) {
        val result = request(
            "/auth/v1/user",
            "PUT",
            JSONObject().put("password", newPassword),
            accessToken
        )
        if (result.code !in 200..299) {
            throw IllegalStateException("No se pudo actualizar la contraseña. Solicita un nuevo enlace de recuperación e inténtalo otra vez.")
        }
        "Contraseña actualizada. Ya puedes iniciar sesión con tu nueva contraseña."
    }

    suspend fun recover(identifier: String): String = withContext(Dispatchers.IO) {
        val email = identifier.trim().lowercase()
        require(email.contains("@") && email.contains(".")) {
            "La recuperación oficial de Supérate Web requiere el correo electrónico de la cuenta."
        }
        val redirect = URLEncoder.encode(PASSWORD_RECOVERY_REDIRECT, "UTF-8")
        val result = request(
            "/auth/v1/recover?redirect_to=$redirect",
            "POST",
            JSONObject().put("email", email),
            null
        )
        if (result.code !in 200..299) {
            throw IllegalStateException(
                if (result.code == 429) "Has realizado demasiados intentos. Espera un momento."
                else "No fue posible enviar el correo de recuperación. Comprueba la dirección e inténtalo más tarde."
            )
        }
        "Si el correo corresponde a una cuenta, recibirás instrucciones para recuperar el acceso."
    }


    private fun requireActiveDeviceSession(session: StoredAuthSession) {
        val touched = request(
            "/rest/v1/rpc/touch_device_session",
            "POST",
            JSONObject().put("p_session_id", session.sessionId),
            session.accessToken
        )
        if (touched.code !in 200..299) {
            if (touched.code == 401 || touched.code == 403) store.clear()
            throw IllegalStateException("La sesión de este dispositivo fue revocada o dejó de estar autorizada.")
        }
    }

    suspend fun chatSessionCredentials(): ChatSessionCredentials = withContext(Dispatchers.IO) {
        check(!store.isOfflineMode()) { "El chat requiere conexión con el servidor." }
        var session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        if (session.expiresAtEpochSeconds <= System.currentTimeMillis() / 1000L + 60L) {
            if (!restoreSessionOnline(session)) {
                throw IllegalStateException("La sesión del chat caducó. Vuelve a iniciar sesión.")
            }
            session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        }
        requireActiveDeviceSession(session)
        ChatSessionCredentials(session.accessToken, session.userId)
    }

    fun currentUserId(): String? = store.read()?.userId

    fun currentDeviceId(): String = store.deviceId()

    suspend fun fetchAccreditedSpecialtyIds(): Set<String> = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.") 
        requireActiveDeviceSession(session)
        check(!store.isOfflineMode()) { "Conéctate para actualizar tus acreditaciones." }
        val result = request(
            "/rest/v1/specialty_requests?select=specialty_id&user_id=eq.${session.userId}&status=eq.approved&revoked_at=is.null",
            "GET", JSONObject(), session.accessToken
        )
        if (result.code !in 200..299) {
            throw IllegalStateException("No se pudieron consultar tus acreditaciones.")
        }
        val rows = org.json.JSONArray(result.raw)
        buildSet {
            for (index in 0 until rows.length()) {
                add(rows.getJSONObject(index).getLong("specialty_id").toString())
            }
        }
    }

    suspend fun fetchMySpecialtyRequests(): List<SpecialtyRequestRecord> = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.") 
        requireActiveDeviceSession(session)
        check(!store.isOfflineMode()) { "Conéctate para consultar el historial del servidor." }
        val result = request(
            "/rest/v1/specialty_requests?select=id,specialty_id,status,submitted_at,reviewed_at,review_note,revoked_at,revocation_reason&order=submitted_at.desc",
            "GET", JSONObject(), session.accessToken
        )
        if (result.code !in 200..299) {
            throw IllegalStateException("No se pudo consultar el historial de solicitudes.")
        }
        val rows = org.json.JSONArray(result.raw)
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            SpecialtyRequestRecord(
                id = row.getLong("id"),
                specialtyId = row.getLong("specialty_id").toString(),
                status = row.getString("status"),
                submittedAt = row.optString("submitted_at"),
                reviewedAt = row.optString("reviewed_at").takeIf { it.isNotBlank() && it != "null" },
                reviewNote = row.optString("review_note").takeIf { it.isNotBlank() && it != "null" },
                revokedAt = row.optString("revoked_at").takeIf { it.isNotBlank() && it != "null" },
                revocationReason = row.optString("revocation_reason").takeIf { it.isNotBlank() && it != "null" }
            )
        }
    }

    suspend fun submitSpecialtyRequests(specialtyIds: List<Long>): List<Long> = withContext(Dispatchers.IO) {
        require(specialtyIds.isNotEmpty() && specialtyIds.size <= 20) {
            "Selecciona entre 1 y 20 especialidades."
        }
        require(specialtyIds.distinct().size == specialtyIds.size) {
            "La selección contiene especialidades repetidas."
        }
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        requireActiveDeviceSession(session)
        check(!store.isOfflineMode()) { "Las solicitudes se enviarán cuando recuperes la conexión." }

        // Reconcile with Web before retrying: a previous call may have committed
        // some requests before a network failure interrupted the remaining batch.
        val activeSpecialtyIds = fetchMySpecialtyRequests()
             .filter { it.status == "pending" || (it.status == "approved" && it.revokedAt == null) }
            .map { it.specialtyId }
            .toSet()
        val pendingIds = specialtyIds.filterNot { it.toString() in activeSpecialtyIds }
        if (pendingIds.isEmpty()) return@withContext emptyList()

        // Supérate Web exposes one RPC per specialty, not a batch RPC.
        // Server-side prerequisite and duplicate checks remain authoritative.
        val submittedIds = mutableListOf<Long>()
        for (specialtyId in pendingIds) {
            val result = request(
                "/rest/v1/rpc/submit_specialty_request",
                "POST",
                JSONObject().put("p_specialty_id", specialtyId),
                session.accessToken
            )
            if (result.code !in 200..299) {
                val serverMessage = result.body.optString("message")
                    .ifBlank { result.body.optString("details") }
                    .ifBlank { "El servidor rechazó la solicitud de la especialidad $specialtyId." }
                throw IllegalStateException(serverMessage)
            }
            val requestId = result.raw.trim().trim('"').toLongOrNull()
                ?: throw IllegalStateException("El servidor no devolvió el identificador de la solicitud.")
            submittedIds += requestId
        }
        submittedIds
    }


    private fun isOfficialWebAdmin(accessToken: String): Boolean {
        val identity = request("/auth/v1/user", "GET", JSONObject(), accessToken)
        if (identity.code !in 200..299) return false
        return identity.body.optString("email").trim().equals(
            SupabaseWebContract.ADMIN_EMAIL,
            ignoreCase = true
        )
    }


    suspend fun fetchAccreditationPermissionLevel(): Int = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La gestión de solicitudes requiere conexión." }
        val access = request(
            "/rest/v1/user_access?select=admin_role,status&user_id=eq.${session.userId}",
            "GET", JSONObject(), session.accessToken
        )
        if (access.code !in 200..299) throw IllegalStateException("No se pudo verificar el rol administrativo.")
        val accessRow = org.json.JSONArray(access.raw).optJSONObject(0) ?: return@withContext 0
        if (accessRow.optString("status") != "approved") return@withContext 0
        val role = accessRow.optString("admin_role", "USER")
        if (role == "USER" || role.isBlank()) return@withContext 0
        val primary = request("/rest/v1/user_access?select=user_id&status=eq.approved&admin_role=eq.PRIMARY_ADMIN&limit=1", "GET", JSONObject(), session.accessToken)
        if (primary.code !in 200..299) throw IllegalStateException("No se pudo verificar al administrador principal.")
        val primaryAdminId = org.json.JSONArray(primary.raw).optJSONObject(0)?.optString("user_id")
        if ((role == "PRIMARY_ADMIN" && primaryAdminId != session.userId) ||
            (role != "PRIMARY_ADMIN" && primaryAdminId == session.userId)) return@withContext 0
        val definitions = request(
            "/rest/v1/admin_role_permissions?select=permission_level&role=eq.${URLEncoder.encode(role, "UTF-8")}&area=eq.ACCREDITATIONS",
            "GET", JSONObject(), session.accessToken
        )
        if (definitions.code !in 200..299) throw IllegalStateException("No se pudieron consultar los permisos administrativos.")
        val base = when (org.json.JSONArray(definitions.raw).optJSONObject(0)?.optString("permission_level")) {
            "VIEW" -> 1
            "MANAGE" -> 2
            "ADMINISTER" -> 3
            else -> 0
        }
        if (base == 0) return@withContext 0
        val overrides = request(
            "/rest/v1/admin_permission_overrides?select=mode,maximum_level&user_id=eq.${session.userId}&area=eq.ACCREDITATIONS",
            "GET", JSONObject(), session.accessToken
        )
        if (overrides.code !in 200..299) throw IllegalStateException("No se pudieron verificar las restricciones administrativas.")
        val override = org.json.JSONArray(overrides.raw).optJSONObject(0) ?: return@withContext base
        when (override.optString("mode")) {
            "DENY" -> 0
            "LIMIT" -> minOf(base, when (override.optString("maximum_level")) {
                "VIEW" -> 1
                "MANAGE" -> 2
                "ADMINISTER" -> 3
                else -> 0
            })
            else -> base
        }
    }


    suspend fun fetchChatPermissionLevel(): Int = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "El chat requiere conexión." }
        val access = request(
            "/rest/v1/user_access?select=admin_role,status&user_id=eq.${session.userId}",
            "GET", JSONObject(), session.accessToken
        )
        if (access.code !in 200..299) throw IllegalStateException("No se pudo verificar el rol del chat.")
        val accessRow = org.json.JSONArray(access.raw).optJSONObject(0) ?: return@withContext 0
        if (accessRow.optString("status") != "approved") return@withContext 0
        val role = accessRow.optString("admin_role", "USER")
        if (role == "USER" || role.isBlank()) return@withContext 0
        val primary = request(
            "/rest/v1/user_access?select=user_id&status=eq.approved&admin_role=eq.PRIMARY_ADMIN&limit=1",
            "GET", JSONObject(), session.accessToken
        )
        if (primary.code !in 200..299) throw IllegalStateException("No se pudo verificar al administrador principal.")
        val primaryAdminId = org.json.JSONArray(primary.raw).optJSONObject(0)?.optString("user_id")
        if ((role == "PRIMARY_ADMIN" && primaryAdminId != session.userId) ||
            (role != "PRIMARY_ADMIN" && primaryAdminId == session.userId)) return@withContext 0
        val definitions = request(
            "/rest/v1/admin_role_permissions?select=permission_level&role=eq.${URLEncoder.encode(role, "UTF-8")}&area=eq.CHAT",
            "GET", JSONObject(), session.accessToken
        )
        if (definitions.code !in 200..299) throw IllegalStateException("No se pudieron consultar los permisos del chat.")
        val base = when (org.json.JSONArray(definitions.raw).optJSONObject(0)?.optString("permission_level")) {
            "VIEW" -> 1
            "MANAGE" -> 2
            "ADMINISTER" -> 3
            else -> 0
        }
        if (base == 0) return@withContext 0
        val overrides = request(
            "/rest/v1/admin_permission_overrides?select=mode,maximum_level&user_id=eq.${session.userId}&area=eq.CHAT",
            "GET", JSONObject(), session.accessToken
        )
        if (overrides.code !in 200..299) throw IllegalStateException("No se pudieron verificar las restricciones del chat.")
        val override = org.json.JSONArray(overrides.raw).optJSONObject(0) ?: return@withContext base
        when (override.optString("mode")) {
            "DENY" -> 0
            "LIMIT" -> minOf(base, when (override.optString("maximum_level")) {
                "VIEW" -> 1
                "MANAGE" -> 2
                "ADMINISTER" -> 3
                else -> 0
            })
            else -> base
        }
    }

    suspend fun fetchUserManagementPermissionLevel(): Int = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La gestión de usuarios requiere conexión." }
        val access = request(
            "/rest/v1/user_access?select=admin_role,status&user_id=eq.${session.userId}",
            "GET", JSONObject(), session.accessToken
        )
        if (access.code !in 200..299) throw IllegalStateException("No se pudo verificar el rol administrativo.")
        val accessRow = org.json.JSONArray(access.raw).optJSONObject(0) ?: return@withContext 0
        if (accessRow.optString("status") != "approved") return@withContext 0
        val role = accessRow.optString("admin_role", "USER")
        if (role == "USER" || role.isBlank()) return@withContext 0
        val primary = request(
            "/rest/v1/user_access?select=user_id&status=eq.approved&admin_role=eq.PRIMARY_ADMIN&limit=1",
            "GET", JSONObject(), session.accessToken
        )
        if (primary.code !in 200..299) throw IllegalStateException("No se pudo verificar al administrador principal.")
        val primaryAdminId = org.json.JSONArray(primary.raw).optJSONObject(0)?.optString("user_id")
        if ((role == "PRIMARY_ADMIN" && primaryAdminId != session.userId) ||
            (role != "PRIMARY_ADMIN" && primaryAdminId == session.userId)) return@withContext 0
        val definitions = request(
            "/rest/v1/admin_role_permissions?select=permission_level&role=eq.${URLEncoder.encode(role, "UTF-8")}&area=eq.USERS",
            "GET", JSONObject(), session.accessToken
        )
        if (definitions.code !in 200..299) throw IllegalStateException("No se pudieron consultar los permisos de usuarios.")
        val base = when (org.json.JSONArray(definitions.raw).optJSONObject(0)?.optString("permission_level")) {
            "VIEW" -> 1
            "MANAGE" -> 2
            "ADMINISTER" -> 3
            else -> 0
        }
        if (base == 0) return@withContext 0
        val overrides = request(
            "/rest/v1/admin_permission_overrides?select=mode,maximum_level&user_id=eq.${session.userId}&area=eq.USERS",
            "GET", JSONObject(), session.accessToken
        )
        if (overrides.code !in 200..299) throw IllegalStateException("No se pudieron verificar las restricciones administrativas.")
        val override = org.json.JSONArray(overrides.raw).optJSONObject(0) ?: return@withContext base
        when (override.optString("mode")) {
            "DENY" -> 0
            "LIMIT" -> minOf(base, when (override.optString("maximum_level")) {
                "VIEW" -> 1
                "MANAGE" -> 2
                "ADMINISTER" -> 3
                else -> 0
            })
            else -> base
        }
    }

    suspend fun fetchManagedUsers(): List<UserProfileRecord> = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La gestión de usuarios requiere conexión." }
        if (!isOfficialWebAdmin(session.accessToken)) throw IllegalStateException("No autorizado.")
        val result = request(
            "/rest/v1/user_access?select=user_id,username,public_name,display_name,email,status&order=username.asc&limit=1000",
            "GET", JSONObject(), session.accessToken
        )
        if (result.code !in 200..299) throw IllegalStateException("No se pudo cargar la lista de usuarios.")
        val rows = org.json.JSONArray(result.raw)
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val email = row.optString("email")
            UserProfileRecord(
                userId = row.getString("user_id"),
                username = row.optString("username"),
                displayName = row.optString("public_name").ifBlank { row.optString("display_name") }.ifBlank { row.optString("username") },
                status = row.optString("status"),
                adminRole = if (email.equals(SupabaseWebContract.ADMIN_EMAIL, true)) "PRIMARY_ADMIN" else "USER",
                email = email
            )
        }
    }

    suspend fun updateManagedUserProfile(
        userId: String, displayName: String, birthDate: String?, countryCode: String?, phoneNumber: String?
    ) = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La edición administrativa requiere conexión." }
        if (!isOfficialWebAdmin(session.accessToken)) throw IllegalStateException("No autorizado.")
        val encodedId = URLEncoder.encode(userId, "UTF-8")
        val current = request(
            "/rest/v1/user_access?select=username,display_name,public_name,birth_date,country_code,phone_number&user_id=eq.$encodedId",
            "GET", JSONObject(), session.accessToken
        )
        if (current.code !in 200..299) throw IllegalStateException("No se pudo consultar el perfil que se va a editar.")
        val row = org.json.JSONArray(current.raw).optJSONObject(0)
            ?: throw IllegalStateException("No se encontró el usuario.")
        val body = JSONObject()
            .put("user_id", userId)
            .put("display_name", displayName.trim())
            .put("public_name", row.optString("public_name"))
            .put("username", row.optString("username"))
            .put("birth_date", birthDate?.takeIf { it.isNotBlank() } ?: row.optString("birth_date"))
            .put("country_code", countryCode?.takeIf { it.isNotBlank() } ?: row.optString("country_code"))
            .put("phone_number", phoneNumber?.takeIf { it.isNotBlank() } ?: row.optString("phone_number"))
        val result = request("/functions/v1/admin-update-user", "POST", body, session.accessToken)
        if (result.code !in 200..299) {
            throw IllegalStateException(result.body.optString("error").ifBlank {
                result.body.optString("message").ifBlank { "No se pudo actualizar el perfil." }
            })
        }
    }

    suspend fun fetchAdminUserAuditHistory(userId: String): org.json.JSONArray = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "El historial requiere conexión." }
        val result = request("/rest/v1/rpc/admin_get_user_audit_history", "POST",
            JSONObject().put("p_user_id", userId).put("p_limit", 50), session.accessToken)
        if (result.code !in 200..299) throw IllegalStateException(result.body.optString("message").ifBlank {
            result.body.optString("details").ifBlank { "No se pudo cargar el historial administrativo." }
        })
        org.json.JSONArray(result.raw)
    }

    suspend fun fetchAdminPermissionGroups(): org.json.JSONArray = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "Los grupos de permisos requieren conexión." }
        val result = request("/rest/v1/rpc/list_admin_permission_groups", "POST", JSONObject(), session.accessToken)
        if (result.code !in 200..299) throw IllegalStateException(result.body.optString("message").ifBlank {
            result.body.optString("details").ifBlank { "No se pudieron cargar los grupos." }
        })
        org.json.JSONArray(result.raw)
    }

    suspend fun assignManagedPermissionGroup(userId: String, groupId: String) = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La asignación de grupos requiere conexión." }
        val result = request("/rest/v1/rpc/assign_admin_permission_group", "POST",
            JSONObject().put("p_user_id", userId).put("p_group_id", groupId), session.accessToken)
        if (result.code !in 200..299) throw IllegalStateException(result.body.optString("message").ifBlank {
            result.body.optString("details").ifBlank { "No se pudo asignar el grupo." }
        })
    }

    suspend fun fetchAdminUserProfileDetail(userId: String): JSONObject = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La ficha administrativa requiere conexión." }
        val result = request(
            "/rest/v1/rpc/admin_get_user_profile_detail",
            "POST",
            JSONObject().put("p_user_id", userId),
            session.accessToken
        )
        if (result.code !in 200..299) {
            throw IllegalStateException(result.body.optString("message").ifBlank {
                result.body.optString("details").ifBlank { "No se pudo cargar la ficha administrativa." }
            })
        }
        JSONObject(result.raw)
    }

    suspend fun fetchPendingSpecialtyRequests(): List<AdminSpecialtyRequestRecord> = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La revisión de solicitudes requiere conexión." }
        if (!isOfficialWebAdmin(session.accessToken)) return@withContext emptyList()

        val result = request(
            "/rest/v1/specialty_requests?select=id,user_id,specialty_id,status,submitted_at&status=eq.pending&order=submitted_at.desc&limit=500",
            "GET", JSONObject(), session.accessToken
        )
        if (result.code !in 200..299) throw IllegalStateException("No se pudieron cargar las solicitudes pendientes.")
        val rows = org.json.JSONArray(result.raw)
        if (rows.length() == 0) return@withContext emptyList()

        val userIds = (0 until rows.length()).map { rows.getJSONObject(it).getString("user_id") }.distinct()
        val specialtyIds = (0 until rows.length()).map { rows.getJSONObject(it).getLong("specialty_id") }.distinct()
        val usersResult = request(
            "/rest/v1/user_access?select=user_id,username,public_name,display_name&user_id=in.(${userIds.joinToString(",")})",
            "GET", JSONObject(), session.accessToken
        )
        val specialtiesResult = request(
            "/rest/v1/specialties?select=id,name,category:specialty_categories(name)&id=in.(${specialtyIds.joinToString(",")})",
            "GET", JSONObject(), session.accessToken
        )
        if (usersResult.code !in 200..299 || specialtiesResult.code !in 200..299) {
            throw IllegalStateException("No se pudieron cargar los datos de solicitantes y especialidades.")
        }
        val users = org.json.JSONArray(usersResult.raw)
        val usersById = (0 until users.length()).associate { index ->
            val row = users.getJSONObject(index)
            row.getString("user_id") to (
                row.optString("username") to row.optString("public_name")
                    .ifBlank { row.optString("display_name") }
                    .ifBlank { row.optString("username") }
            )
        }
        val specialties = org.json.JSONArray(specialtiesResult.raw)
        val specialtiesById = (0 until specialties.length()).associate { index ->
            val row = specialties.getJSONObject(index)
            val category = row.optJSONObject("category")?.optString("name").orEmpty()
            row.getLong("id") to (row.optString("name") to category)
        }
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val userId = row.getString("user_id")
            val specialtyId = row.getLong("specialty_id")
            val specialty = specialtiesById[specialtyId]
            AdminSpecialtyRequestRecord(
                requestId = row.getLong("id"),
                userId = userId,
                username = usersById[userId]?.first.orEmpty(),
                displayName = usersById[userId]?.second.orEmpty(),
                specialtyId = specialtyId,
                specialtyName = specialty?.first.orEmpty(),
                categoryName = specialty?.second.orEmpty(),
                submittedAt = row.optString("submitted_at")
            )
        }
    }

    suspend fun reviewSpecialtyRequest(requestId: Long, status: String, reviewNote: String? = null) =
        withContext(Dispatchers.IO) {
            require(status == "approved" || status == "rejected") { "Estado de revisión no válido." }
            val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
            check(!store.isOfflineMode()) { "La revisión de solicitudes requiere conexión." }
            val body = JSONObject().put("p_request_id", requestId).put("p_status", status).put("p_review_note", reviewNote)
            val result = request("/rest/v1/rpc/review_specialty_request", "POST", body, session.accessToken)
            if (result.code !in 200..299) {
                throw IllegalStateException(result.body.optString("message").ifBlank {
                    result.body.optString("details").ifBlank { "El servidor no pudo procesar la revisión." }
                })
            }
        }



    suspend fun fetchPermissionLevel(area: String): Int = withContext(Dispatchers.IO) {
        val allowedAreas = setOf("USERS", "REGISTRATIONS", "SPECIALTIES", "ACCREDITATIONS", "CHAT",
            "COMMUNICATIONS", "NOTIFICATIONS", "SESSIONS", "REPORTS", "RESOURCES", "AUDIT", "FEEDBACK")
        require(area in allowedAreas) { "Área administrativa no válida." }
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        requireActiveDeviceSession(session)
        check(!store.isOfflineMode()) { "El panel administrativo requiere conexión." }
        val access = request(
            "/rest/v1/user_access?select=admin_role,status&user_id=eq.${session.userId}",
            "GET", JSONObject(), session.accessToken
        )
        if (access.code !in 200..299) throw IllegalStateException("No se pudo verificar el rol administrativo.")
        val accessRow = org.json.JSONArray(access.raw).optJSONObject(0) ?: return@withContext 0
        if (accessRow.optString("status") != "approved") return@withContext 0
        val role = accessRow.optString("admin_role", "USER")
        if (role == "USER" || role.isBlank()) return@withContext 0
        val primary = request(
            "/rest/v1/user_access?select=user_id&status=eq.approved&admin_role=eq.PRIMARY_ADMIN&limit=1",
            "GET", JSONObject(), session.accessToken
        )
        if (primary.code !in 200..299) throw IllegalStateException("No se pudo verificar al administrador principal.")
        val primaryAdminId = org.json.JSONArray(primary.raw).optJSONObject(0)?.optString("user_id")
        if ((role == "PRIMARY_ADMIN" && primaryAdminId != session.userId) ||
            (role != "PRIMARY_ADMIN" && primaryAdminId == session.userId)) return@withContext 0
        val encodedArea = URLEncoder.encode(area, "UTF-8")
        val definitions = request(
            "/rest/v1/admin_role_permissions?select=permission_level&role=eq.${URLEncoder.encode(role, "UTF-8")}&area=eq.$encodedArea",
            "GET", JSONObject(), session.accessToken
        )
        if (definitions.code !in 200..299) throw IllegalStateException("No se pudieron consultar los permisos administrativos.")
        val base = when (org.json.JSONArray(definitions.raw).optJSONObject(0)?.optString("permission_level")) {
            "VIEW" -> 1
            "MANAGE" -> 2
            "ADMINISTER" -> 3
            else -> 0
        }
        if (base == 0) return@withContext 0
        val overrides = request(
            "/rest/v1/admin_permission_overrides?select=mode,maximum_level&user_id=eq.${session.userId}&area=eq.$encodedArea",
            "GET", JSONObject(), session.accessToken
        )
        if (overrides.code !in 200..299) throw IllegalStateException("No se pudieron verificar las restricciones administrativas.")
        val override = org.json.JSONArray(overrides.raw).optJSONObject(0) ?: return@withContext base
        when (override.optString("mode")) {
            "DENY" -> 0
            "LIMIT" -> minOf(base, when (override.optString("maximum_level")) {
                "VIEW" -> 1
                "MANAGE" -> 2
                "ADMINISTER" -> 3
                else -> 0
            })
            else -> base
        }
    }

    suspend fun fetchPendingRegistrations(): List<AdminRegistrationRecord> = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La revisión de registros requiere conexión." }
        val result = request(
            "/rest/v1/user_access?select=user_id,username,public_name,display_name,email,created_at,birth_date,country_code,phone_number&status=eq.pending&order=created_at.asc",
            "GET", JSONObject(), session.accessToken
        )
        if (result.code !in 200..299) throw IllegalStateException("No se pudieron cargar los registros pendientes.")
        val rows = org.json.JSONArray(result.raw)
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            AdminRegistrationRecord(
                userId = row.getString("user_id"),
                username = row.optString("username"),
                displayName = row.optString("public_name").ifBlank { row.optString("display_name") }.ifBlank { row.optString("username") },
                email = row.optString("email"),
                submittedAt = row.optString("created_at"),
                birthDate = row.optString("birth_date"),
                phone = listOf(row.optString("country_code"), row.optString("phone_number")).filter { it.isNotBlank() }.joinToString(" ")
            )
        }
    }

    suspend fun fetchAdminRegistrationHistory(): org.json.JSONArray = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "El historial de registros requiere conexión." }
        val result = request("/rest/v1/rpc/admin_list_registration_history", "POST",
            JSONObject().put("p_limit", 150), session.accessToken)
        if (result.code !in 200..299) throw IllegalStateException(result.body.optString("message").ifBlank {
            result.body.optString("details").ifBlank { "No se pudo cargar el historial de registros." }
        })
        org.json.JSONArray(result.raw)
    }

    suspend fun reviewRegistration(userId: String, status: String, reviewNote: String? = null, privateNote: String? = null) = withContext(Dispatchers.IO) {
        require(status == "approved" || status == "rejected") { "Estado de registro no válido." }
        if (status == "rejected") require(reviewNote.orEmpty().trim().length >= 3) { "El motivo de rechazo es obligatorio." }
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La revisión de registros requiere conexión." }
        val body = JSONObject().put("p_user_id", userId).put("p_status", status)
            .put("p_review_note", reviewNote?.trim() ?: JSONObject.NULL)
            .put("p_private_note", privateNote?.trim() ?: JSONObject.NULL)
        val result = request("/rest/v1/rpc/review_user_access_v2", "POST", body, session.accessToken)
        if (result.code !in 200..299) {
            throw IllegalStateException(result.body.optString("message").ifBlank {
                result.body.optString("details").ifBlank { "No se pudo procesar el registro." }
            })
        }
    }

    suspend fun reviewRegistrationsBatch(userIds: List<String>, status: String, reviewNote: String? = null, privateNote: String? = null) =
        withContext(Dispatchers.IO) {
            require(userIds.isNotEmpty() && userIds.size <= 100) { "Selecciona entre 1 y 100 registros." }
            require(status == "approved" || status == "rejected") { "Decisión no válida." }
            if (status == "rejected") require(reviewNote.orEmpty().trim().length >= 3) { "El motivo de rechazo es obligatorio." }
            val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
            check(!store.isOfflineMode()) { "La revisión de registros requiere conexión." }
            val reviews = org.json.JSONArray()
            userIds.distinct().forEach { id ->
                reviews.put(JSONObject().put("user_id", id).put("status", status)
                    .put("review_note", reviewNote?.trim() ?: JSONObject.NULL)
                    .put("private_note", privateNote?.trim() ?: JSONObject.NULL))
            }
            val result = request("/rest/v1/rpc/review_user_access_batch", "POST",
                JSONObject().put("p_reviews", reviews), session.accessToken)
            if (result.code !in 200..299) throw IllegalStateException(result.body.optString("message").ifBlank {
                result.body.optString("details").ifBlank { "No se pudo procesar el lote." }
            })
        }



    suspend fun assignManagedUserRole(userId: String, role: String) = withContext(Dispatchers.IO) {
        require(role in setOf("USER", "VIEWER", "MODERATOR", "COMMUNICATIONS", "SPECIALTY_MANAGER", "OPERATIONS_ADMIN")) {
            "Rol administrativo no válido."
        }
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La gestión de roles requiere conexión." }
        val body = JSONObject().put("p_user_id", userId).put("p_role", role)
        val result = request("/rest/v1/rpc/assign_admin_role", "POST", body, session.accessToken)
        if (result.code !in 200..299) {
            throw IllegalStateException(result.body.optString("message").ifBlank {
                result.body.optString("details").ifBlank { "No se pudo asignar el rol." }
            })
        }
    }

    suspend fun setManagedPermissionOverride(userId: String, area: String, mode: String, maximumLevel: String) =
        withContext(Dispatchers.IO) {
            require(area in setOf("USERS", "REGISTRATIONS", "SPECIALTIES", "ACCREDITATIONS", "CHAT",
                "COMMUNICATIONS", "NOTIFICATIONS", "SESSIONS", "REPORTS", "RESOURCES", "AUDIT", "FEEDBACK"))
            require(mode in setOf("DENY", "LIMIT"))
            require(maximumLevel in setOf("NONE", "VIEW", "MANAGE", "ADMINISTER"))
            val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
            check(!store.isOfflineMode()) { "La gestión de permisos requiere conexión." }
            val body = JSONObject().put("p_user_id", userId).put("p_area", area)
                .put("p_mode", mode).put("p_maximum_level", maximumLevel)
            val result = request("/rest/v1/rpc/set_admin_permission_override", "POST", body, session.accessToken)
            if (result.code !in 200..299) {
                throw IllegalStateException(result.body.optString("message").ifBlank {
                    result.body.optString("details").ifBlank { "No se pudo guardar la restricción." }
                })
            }
        }

    suspend fun clearManagedPermissionOverride(userId: String, area: String) = withContext(Dispatchers.IO) {
        require(area in setOf("USERS", "REGISTRATIONS", "SPECIALTIES", "ACCREDITATIONS", "CHAT",
            "COMMUNICATIONS", "NOTIFICATIONS", "SESSIONS", "REPORTS", "RESOURCES", "AUDIT", "FEEDBACK"))
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La gestión de permisos requiere conexión." }
        val body = JSONObject().put("p_user_id", userId).put("p_area", area)
        val result = request("/rest/v1/rpc/clear_admin_permission_override", "POST", body, session.accessToken)
        if (result.code !in 200..299) {
            throw IllegalStateException(result.body.optString("message").ifBlank {
                result.body.optString("details").ifBlank { "No se pudo quitar la restricción." }
            })
        }
    }

    suspend fun setManagedUserStatus(
        userId: String, status: String, reason: String, suspendedUntil: String? = null
    ) = withContext(Dispatchers.IO) {
        require(status in setOf("approved", "suspended", "blocked")) { "Estado de cuenta no válido." }
        if (status != "approved") require(reason.trim().length >= 3) { "Indica un motivo de al menos 3 caracteres." }
        if (status == "suspended" && suspendedUntil != null) require(suspendedUntil.matches(Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z"))) {
            "Fecha de suspensión no válida. Usa formato UTC ISO-8601."
        }
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "La gestión de estados requiere conexión." }
        val body = JSONObject()
            .put("p_user_id", userId)
            .put("p_status", status)
            .put("p_reason", reason.trim())
            .put("p_suspended_until", suspendedUntil)
        val result = request("/rest/v1/rpc/set_user_access_status_v2", "POST", body, session.accessToken)
        if (result.code !in 200..299) {
            throw IllegalStateException(result.body.optString("message").ifBlank {
                result.body.optString("details").ifBlank { "No se pudo cambiar el estado de la cuenta." }
            })
        }
    }

    suspend fun fetchMyProfile(): UserProfileRecord = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        val result = request(
            "/rest/v1/user_access?select=user_id,username,public_name,display_name,status&user_id=eq.${session.userId}",
            "GET", JSONObject(), session.accessToken
        )
        if (result.code !in 200..299) throw IllegalStateException("No se pudo cargar tu cuenta.")
        val row = org.json.JSONArray(result.raw).optJSONObject(0)
            ?: throw IllegalStateException("No se encontró el perfil de esta cuenta.")
        UserProfileRecord(
            userId = row.optString("user_id"),
            username = row.optString("username"),
            displayName = row.optString("public_name").ifBlank { row.optString("display_name") }.ifBlank { row.optString("username") },
            status = row.optString("status"),
            adminRole = if (isOfficialWebAdmin(session.accessToken)) "PRIMARY_ADMIN" else "USER"
        )
    }


    private fun encodedStoragePath(path: String): String =
        path.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun currentProfilePhotoObjectKey(targetUserId: String, accessToken: String): String? {
        val encodedId = URLEncoder.encode(targetUserId, "UTF-8")
        val result = request(
            "/rest/v1/profile_photo_assets?select=object_key&user_id=eq.$encodedId",
            "GET",
            JSONObject(),
            accessToken
        )
        if (result.code !in 200..299) {
            throw IllegalStateException("No se pudo consultar la fotografía de perfil.")
        }
        return org.json.JSONArray(result.raw).optJSONObject(0)
            ?.optString("object_key")?.takeIf { it.isNotBlank() && it != "null" }
    }

    suspend fun downloadProfilePhoto(targetUserId: String): ByteArray? = withContext(Dispatchers.IO) {
        UUID.fromString(targetUserId)
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        requireActiveDeviceSession(session)
        val objectKey = currentProfilePhotoObjectKey(targetUserId, session.accessToken)
            ?: return@withContext null
        val connection = (URL(
            "$baseUrl/storage/v1/object/authenticated/profile-photos/${encodedStoragePath(objectKey)}"
        ).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer ${session.accessToken}")
        }
        try {
            when (connection.responseCode) {
                200 -> connection.inputStream.use { input ->
                    val bytes = input.readBytes()
                    require(bytes.size in 1..SupabaseWebContract.Storage.PROFILE_PHOTO_MAX_BYTES) {
                        "La fotografía almacenada supera el límite permitido."
                    }
                    bytes
                }
                404 -> null
                else -> throw IllegalStateException("No se pudo descargar la foto de perfil (HTTP ${connection.responseCode}).")
            }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun uploadProfilePhoto(targetUserId: String, bytes: ByteArray, mimeType: String): String =
        withContext(Dispatchers.IO) {
            require(bytes.isNotEmpty() && bytes.size <= SupabaseWebContract.Storage.PROFILE_PHOTO_MAX_BYTES) {
                "La foto debe pesar como máximo 3 MiB."
            }
            require(mimeType in setOf("image/jpeg", "image/png", "image/webp")) {
                "Formato de imagen no compatible."
            }
            val userUuid = UUID.fromString(targetUserId)
            val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
            requireActiveDeviceSession(session)
            check(!store.isOfflineMode()) { "Necesitas conexión para actualizar tu foto." }
            val previousKey = currentProfilePhotoObjectKey(targetUserId, session.accessToken)
            val extension = when (mimeType) {
                "image/jpeg" -> "jpg"
                "image/png" -> "png"
                else -> "webp"
            }
            val newKey = "$userUuid/${UUID.randomUUID()}.$extension"
            val connection = (URL(
                "$baseUrl/storage/v1/object/profile-photos/${encodedStoragePath(newKey)}"
            ).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("apikey", anonKey)
                setRequestProperty("Authorization", "Bearer ${session.accessToken}")
                setRequestProperty("Content-Type", mimeType)
                setRequestProperty("x-upsert", "false")
                setRequestProperty("cache-control", "3600")
            }
            try {
                connection.outputStream.use { it.write(bytes) }
                val code = connection.responseCode
                val response = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val detail = runCatching { JSONObject(response).optString("message") }.getOrNull().orEmpty()
                    val serverCode = runCatching { JSONObject(response).optString("error") }.getOrNull().orEmpty()
                    val message = when {
                        response.contains("PROFILE_PHOTO_COOLDOWN") || detail.contains("PROFILE_PHOTO_COOLDOWN") ->
                            "Solo puedes cambiar tu foto una vez cada 30 días."
                        code == 413 || response.contains("size") ->
                            "La foto supera el límite de 3 MiB."
                        code == 401 || code == 403 ->
                            "El servidor no autorizó cambiar esta fotografía. Comprueba la sesión y los permisos."
                        else -> "No se pudo actualizar la foto de perfil (HTTP $code; $serverCode)."
                    }
                    throw IllegalStateException(message)
                }
            } finally {
                connection.disconnect()
            }

            // Once the database trigger points to the new object, the old object
            // is superseded and its Storage DELETE policy permits cleanup.
            if (!previousKey.isNullOrBlank() && previousKey != newKey) {
                val delete = (URL("$baseUrl/storage/v1/object/profile-photos").openConnection() as HttpURLConnection).apply {
                    requestMethod = "DELETE"
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    doOutput = true
                    setRequestProperty("apikey", anonKey)
                    setRequestProperty("Authorization", "Bearer ${session.accessToken}")
                    setRequestProperty("Content-Type", "application/json")
                }
                try {
                    delete.outputStream.use {
                        it.write(JSONObject().put("prefixes", org.json.JSONArray().put(previousKey))
                            .toString().toByteArray(Charsets.UTF_8))
                    }
                    // Best-effort cleanup after the database trigger points to the new object.
                    delete.responseCode
                } finally {
                    delete.disconnect()
                }
            }
            "UPDATED"
        }

    suspend fun removeProfilePhoto(targetUserId: String) = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        requireActiveDeviceSession(session)
        check(!store.isOfflineMode()) { "Necesitas conexión para eliminar la foto." }
        val encodedId = URLEncoder.encode(targetUserId, "UTF-8")
        val connection = (URL("$baseUrl/functions/v1/profile-photo?user_id=$encodedId").openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            connectTimeout = 15000
            readTimeout = 25000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer ${session.accessToken}")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val serverCode = runCatching { JSONObject(detail).optString("error") }.getOrNull().orEmpty()
                val message = when (serverCode) {
                    "PHOTO_CHANGE_COOLDOWN" -> "Solo puedes cambiar o eliminar tu foto una vez cada 30 días."
                    else -> "No se pudo eliminar la foto de perfil ($serverCode)."
                }
                throw IllegalStateException(message)
            }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun fetchAdminOperationList(rpcName: String, limit: Int = 200): org.json.JSONArray = withContext(Dispatchers.IO) {
        val allowed = setOf("admin_list_specialty_requests", "admin_list_registration_history", "admin_list_accreditations", "admin_list_device_sessions",
            "admin_list_audit_events", "admin_list_feedback", "admin_list_badge_resources", "admin_list_chat_messages")
        require(rpcName in allowed) { "Operación administrativa no válida." }
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "Este módulo requiere conexión." }
        val body = JSONObject().put("p_limit", limit.coerceIn(1, 1000))
        val result = request("/rest/v1/rpc/$rpcName", "POST", body, session.accessToken)
        if (result.code !in 200..299) throw IllegalStateException(result.body.optString("message").ifBlank {
            result.body.optString("details").ifBlank { "No se pudieron cargar los datos administrativos." }
        })
        org.json.JSONArray(result.raw)
    }

    suspend fun fetchAdminReportSummary(): JSONObject = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "Los informes requieren conexión." }
        val result = request("/rest/v1/rpc/admin_report_summary", "POST", JSONObject(), session.accessToken)
        if (result.code !in 200..299) throw IllegalStateException(result.body.optString("message").ifBlank {
            result.body.optString("details").ifBlank { "No se pudo cargar el informe." }
        })
        JSONObject(result.raw)
    }

    suspend fun revokeAdminAccreditation(accreditationId: String, reason: String) = withContext(Dispatchers.IO) {
        require(reason.trim().length >= 3) { "Indica un motivo de al menos 3 caracteres." }
        val requestId = accreditationId.toLongOrNull()
            ?: throw IllegalArgumentException("Identificador de acreditación no válido.")
        adminMutation(
            "admin_revoke_specialty_accreditation",
            JSONObject().put("p_request_id", requestId).put("p_reason", reason.trim())
        )
    }

    suspend fun revokeAdminDeviceSession(sessionId: String, reason: String) = withContext(Dispatchers.IO) {
        adminMutation("admin_revoke_device_session", JSONObject().put("p_session_id", sessionId).put("p_reason", reason.trim()))
    }

    suspend fun updateAdminFeedback(feedbackId: String, status: String, note: String?) = withContext(Dispatchers.IO) {
        require(status in setOf("open", "in_progress", "resolved", "closed"))
        adminMutation("admin_update_feedback", JSONObject().put("p_feedback_id", feedbackId)
            .put("p_status", status).put("p_admin_note", note?.takeIf { it.isNotBlank() } ?: JSONObject.NULL))
    }

    suspend fun publishAdminAnnouncement(body: String): Long = withContext(Dispatchers.IO) {
        require(body.trim().isNotEmpty()) { "Escribe el comunicado." }
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "Publicar comunicados requiere conexión." }
        val result = request("/rest/v1/rpc/admin_publish_announcement", "POST",
            JSONObject().put("p_body", body.trim()), session.accessToken)
        if (result.code !in 200..299) throw IllegalStateException(result.body.optString("message").ifBlank {
            result.body.optString("details").ifBlank { "No se pudo publicar el comunicado." }
        })
        result.raw.trim().toLongOrNull() ?: throw IllegalStateException("El servidor no devolvió el identificador del comunicado.")
    }

    suspend fun submitAppFeedback(category: String, subject: String, body: String): String = withContext(Dispatchers.IO) {
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "Enviar sugerencias requiere conexión." }
        val result = request("/rest/v1/rpc/submit_app_feedback", "POST",
            JSONObject().put("p_category", category).put("p_subject", subject.trim()).put("p_body", body.trim()),
            session.accessToken)
        if (result.code !in 200..299) throw IllegalStateException(result.body.optString("message").ifBlank {
            result.body.optString("details").ifBlank { "No se pudo enviar el reporte." }
        })
        result.raw.trim().trim('"')
    }



    private suspend fun adminMutation(name: String, body: JSONObject) {
        val allowed = setOf("admin_revoke_specialty_accreditation", "admin_revoke_device_session", "admin_update_feedback")
        require(name in allowed) { "Operación administrativa no válida." }
        val session = store.read() ?: throw IllegalStateException("La sesión ya no está disponible.")
        check(!store.isOfflineMode()) { "Esta operación requiere conexión." }
        val result = request("/rest/v1/rpc/$name", "POST", body, session.accessToken)
        if (result.code !in 200..299) throw IllegalStateException(result.body.optString("message").ifBlank {
            result.body.optString("details").ifBlank { "No se pudo completar la operación." }
        })
    }

    private data class HttpResult(val code: Int, val body: JSONObject, val raw: String)

    private fun request(path: String, method: String, body: JSONObject, bearer: String?): HttpResult {
        val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            doInput = true
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
            if (method != "GET") doOutput = true
        }
        return try {
            if (connection.doOutput) {
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            HttpResult(code, runCatching { JSONObject(text) }.getOrElse { JSONObject() }, text)
        } finally {
            connection.disconnect()
        }
    }

    private fun registrationError(body: JSONObject): String {
        val message = body.optString("msg", body.optString("message", body.optString("error_description", "")))
        return when {
            message.contains("already registered", true) || message.contains("already been registered", true) ->
                "Ese correo ya está registrado."
            message.contains("username", true) && (message.contains("duplicate", true) || message.contains("unique", true)) ->
                "Ese nombre de usuario ya está en uso."
            message.contains("password", true) -> "La contraseña no cumple los requisitos del servidor."
            else -> "No se pudo enviar el registro. Revisa los datos e inténtalo de nuevo."
        }
    }

    private fun deviceSessionError(body: JSONObject): String {
        val message = body.optString("message", body.optString("details", ""))
        return when {
            message.contains("approved", true) || message.contains("autorización", true) ->
                "La cuenta todavía no está aprobada o no tiene permiso para iniciar sesión."
            else -> "La autenticación fue correcta, pero el servidor no pudo autorizar este dispositivo. No se guardó la sesión."
        }
    }
}
