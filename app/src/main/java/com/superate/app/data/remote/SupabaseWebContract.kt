package com.superate.app.data.remote

/**
 * Contrato público de integración de Supérate Web.
 *
 * Este archivo solo documenta nombres y límites verificados en el repositorio
 * oficial de Supérate Web. No contiene credenciales ni secretos.
 *
 * La variante development apunta al proyecto DEV para pruebas aisladas.
 * La variante production apunta al proyecto Supabase oficial compartido con Web.
 * Los datos compartidos se consultan en los contratos Web; las extensiones Android
 * viven en ese mismo proyecto oficial sin duplicar los datos canónicos.
 */
internal object SupabaseWebContract {
    const val OFFICIAL_PROJECT_REF = "stzziwphennkzqhsenlo"
    const val DEVELOPMENT_PROJECT_REF = "fhmnovnowavuzcieulkq"

    object Tables {
        const val USER_ACCESS = "user_access"
        const val SPECIALTIES = "specialties"
        const val SPECIALTY_PREREQUISITES = "specialty_prerequisites"
        const val SPECIALTY_REQUESTS = "specialty_requests"
        const val COMMUNITY_MESSAGES = "community_messages"
        const val COMMUNITY_MESSAGE_REACTIONS = "community_message_reactions"
        const val COMMUNITY_CHAT_RESTRICTIONS = "community_chat_restrictions"
        const val COMMUNITY_BADGES = "community_badges"
        const val COMMUNITY_USER_BADGES = "community_user_badges"
        const val PROFILE_PHOTO_ASSETS = "profile_photo_assets"
    }

    object Functions {
        const val USERNAME_LOGIN = "username-login"
    }

    object Rpc {
        const val SUBMIT_SPECIALTY_REQUEST = "submit_specialty_request"
        const val REVIEW_USER_ACCESS = "review_user_access"
        const val COMMUNITY_SEND_MESSAGE = "community_send_message"
        const val COMMUNITY_EDIT_MESSAGE = "community_edit_message"
        const val COMMUNITY_DELETE_MESSAGE = "community_delete_message"
        const val COMMUNITY_TOGGLE_REACTION = "community_toggle_reaction"
        const val COMMUNITY_PIN_MESSAGE = "community_pin_message"
        const val COMMUNITY_SET_USER_RESTRICTION = "community_set_user_restriction"
        const val COMMUNITY_GET_MEMBERS = "community_get_members"
        const val COMMUNITY_MARK_CHAT_READ = "community_mark_chat_read"
        const val COMMUNITY_GET_UNREAD_COUNT = "community_get_unread_count"
        const val COMMUNITY_CREATE_BADGE = "community_create_badge"
        const val COMMUNITY_UPDATE_BADGE = "community_update_badge"
        const val COMMUNITY_DELETE_BADGE = "community_delete_badge"
        const val COMMUNITY_ASSIGN_BADGE = "community_assign_badge"
        const val COMMUNITY_UNASSIGN_BADGE = "community_unassign_badge"
    }

    object Storage {
        const val PROFILE_PHOTOS_BUCKET = "profile-photos"
        const val PROFILE_PHOTO_MAX_BYTES = 5 * 1024 * 1024
        const val PROFILE_PHOTO_COOLDOWN_DAYS = 30
    }

    const val USERNAME_PATTERN = "^[a-z0-9_]{3,20}$"
    const val ADMIN_EMAIL = "edavid021129@gmail.com"
}
