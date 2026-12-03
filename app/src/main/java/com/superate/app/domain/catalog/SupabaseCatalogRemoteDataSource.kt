package com.superate.app.domain.catalog

import com.superate.app.BuildConfig
import com.superate.app.domain.model.Specialty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * Read-only Supabase DEV transport. It intentionally has no write methods and never
 * contains a service-role credential.
 */
class SupabaseCatalogRemoteDataSource : CatalogRemoteDataSource {
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY

    override suspend fun fetchSignedBadgeManifest(): SignedBadgeManifest = withContext(Dispatchers.IO) {
        val json = JSONObject(get("$baseUrl/functions/v1/catalog-badge-manifest"))
        val entriesJson = json.getJSONArray("entries")
        val entries = List(entriesJson.length()) { index ->
            val item = entriesJson.getJSONObject(index)
            BadgeManifestEntry(
                specialtyCode = item.getString("specialtyCode"),
                sha256 = item.getString("sha256")
            )
        }
        SignedBadgeManifest(
            catalogVersion = json.getLong("catalogVersion"),
            entries = entries,
            signature = Base64.getDecoder().decode(json.getString("signature"))
        )
    }

    override suspend fun fetchCatalogSnapshot(catalogVersion: Long): CatalogSnapshot = withContext(Dispatchers.IO) {
        val specialtyRows = getPagedArray(
            "$baseUrl/rest/v1/specialties?select=id,code,name,badge_path,category:specialty_categories(name),level:specialty_levels(code)&order=id.asc"
        )
        val prerequisiteRows = getPagedArray(
            "$baseUrl/rest/v1/specialty_prerequisites?select=specialty_id,prerequisite_specialty_id"
        )

        val codesById = mutableMapOf<String, String>()
        val parsed = ArrayList<Specialty>(specialtyRows.length())

        for (index in 0 until specialtyRows.length()) {
            val row = specialtyRows.getJSONObject(index)
            val id = row.getLong("id").toString()
            val code = row.getString("code")
            codesById[id] = code
            val category = relationObject(row, "category").optString("name")
            val level = relationObject(row, "level").optString("code").takeIf { it.isNotBlank() && it != "null" }
            parsed += Specialty(
                id = id,
                code = code,
                name = row.getString("name"),
                category = category,
                level = level,
                prerequisiteCodes = emptyList(),
                badgeAssetName = row.optString("badge_path").takeIf { it.isNotBlank() && it != "null" }
                    ?: "$code.jpg"
            )
        }

        val prerequisiteMap = mutableMapOf<String, MutableList<String>>()
        for (index in 0 until prerequisiteRows.length()) {
            val row = prerequisiteRows.getJSONObject(index)
            val specialtyCode = codesById[row.getLong("specialty_id").toString()]
                ?: error("El catálogo contiene un prerrequisito con especialidad desconocida.")
            val prerequisiteCode = codesById[row.getLong("prerequisite_specialty_id").toString()]
                ?: error("El catálogo contiene un prerrequisito inexistente.")
            prerequisiteMap.getOrPut(specialtyCode) { mutableListOf() }.add(prerequisiteCode)
        }

        require(catalogVersion > 0L) { "El manifiesto no contiene una versión válida del catálogo." }
        CatalogSnapshot(
            version = catalogVersion,
            specialties = parsed.map { item ->
                item.copy(prerequisiteCodes = prerequisiteMap[item.code].orEmpty().sorted())
            },
            availableBadgeFiles = parsed.map { it.badgeAssetName!! }.toSet()
        )
    }

    override suspend fun downloadBadge(specialtyCode: String, catalogVersion: Long): ByteArray = withContext(Dispatchers.IO) {
        require(specialtyCode.matches(Regex("[A-Z]{2}[0-9]{3}"))) { "Código de insignia inválido." }
        val connection = URL(
            "$baseUrl/storage/v1/object/public/specialty-badges/$specialtyCode.jpg?v=$catalogVersion"
        ).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.setRequestProperty("Cache-Control", "no-cache")
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "No se pudo descargar la insignia $specialtyCode."
            }
            connection.inputStream.use { input ->
                val bytes = input.readBytes()
                require(bytes.size in 4..MAX_BADGE_BYTES) { "Tamaño de insignia no permitido." }
                bytes
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun getPagedArray(url: String): JSONArray {
        val combined = JSONArray()
        var start = 0
        while (true) {
            require(start < MAX_PAGED_ROWS) { "El catálogo supera el límite de filas admitido." }
            val page = JSONArray(get(url, start))
            for (index in 0 until page.length()) combined.put(page.get(index))
            if (page.length() < PAGE_SIZE) return combined
            start += PAGE_SIZE
        }
    }

    private fun get(url: String, rangeStart: Int? = null): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.setRequestProperty("apikey", anonKey)
            connection.setRequestProperty("Authorization", "Bearer $anonKey")
            connection.setRequestProperty("Accept", "application/json")
            if (rangeStart != null) {
                connection.setRequestProperty("Range-Unit", "items")
                connection.setRequestProperty("Range", "$rangeStart-${rangeStart + PAGE_SIZE - 1}")
            }
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Supabase respondió HTTP $status: ${body.take(300)}" }
            return body
        } finally {
            connection.disconnect()
        }
    }

    private fun relationObject(row: JSONObject, key: String): JSONObject {
        val value = row.opt(key)
        return when (value) {
            is JSONObject -> value
            is JSONArray -> value.optJSONObject(0) ?: JSONObject()
            else -> JSONObject()
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 45_000
        const val MAX_BADGE_BYTES = 2 * 1024 * 1024
        const val PAGE_SIZE = 500
        const val MAX_PAGED_ROWS = 50_000
    }
}
