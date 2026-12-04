package com.superate.app.domain.catalog

import com.superate.app.BuildConfig
import com.superate.app.domain.model.Specialty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Read-only transport for the official Supérate Web catalog.
 * It never downloads badge images: Web does not currently publish a signed badge manifest.
 */
class SupabaseCatalogRemoteDataSource : CatalogRemoteDataSource {
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY

    override suspend fun fetchCatalogSnapshot(): CatalogSnapshot = withContext(Dispatchers.IO) {
        val specialtyRows = getPagedArray(
            "$baseUrl/rest/v1/specialties?select=id,code,name,category:specialty_categories(name)&order=id.asc"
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
            parsed += Specialty(
                id = id,
                code = code,
                name = row.getString("name"),
                category = category,
                level = null,
                prerequisiteCodes = emptyList(),
                badgeAssetName = "$code.jpg"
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

        val specialties = parsed.map { item ->
            item.copy(prerequisiteCodes = prerequisiteMap[item.code].orEmpty().distinct().sorted())
        }
        val canonical = buildString {
            append(specialties.size).append('\n')
            specialties.sortedBy { it.code }.forEach { item ->
                append(item.id.length).append(':').append(item.id)
                append(item.code.length).append(':').append(item.code)
                append(item.name.length).append(':').append(item.name)
                append(item.category.length).append(':').append(item.category)
                append(item.prerequisiteCodes.size).append(':')
                item.prerequisiteCodes.sorted().forEach { code ->
                    append(code.length).append(':').append(code)
                }
                append('\n')
            }
        }.toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical)
        val version = (ByteBuffer.wrap(digest, 0, Long.SIZE_BYTES).getLong() and Long.MAX_VALUE).coerceAtLeast(1L)

        CatalogSnapshot(
            version = version,
            specialties = specialties,
            availableBadgeFiles = specialties.map { "${it.code}.jpg" }.toSet()
        )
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
        const val PAGE_SIZE = 500
        const val MAX_PAGED_ROWS = 50_000
    }
}
