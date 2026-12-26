package com.venomcoeg.dalarm.util

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Lightweight client for the public, keyless emsifa wilayah Indonesia API.
 * Responses are cached in memory and SharedPreferences so the picker keeps
 * working offline after a successful lookup. All network I/O runs off the main
 * thread and callbacks are delivered on the main thread.
 */
object WilayahHelper {
    private const val BASE_URL = "https://www.emsifa.com/api-wilayah-indonesia/api/"
    private const val PREFS_NAME = "dalarm_wilayah_cache"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    data class Region(val id: String, val name: String)

    private val memoryCache = ConcurrentHashMap<String, List<Region>>()
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun fetchProvinces(context: Context, callback: (Result<List<Region>>) -> Unit) {
        load(context.applicationContext, "provinces", "provinces.json", callback)
    }

    fun fetchRegencies(
        context: Context,
        provinceId: String,
        callback: (Result<List<Region>>) -> Unit
    ) {
        if (provinceId.isBlank()) {
            callback(Result.failure(IllegalArgumentException("Provinsi belum dipilih.")))
            return
        }
        load(
            context.applicationContext,
            "regencies_$provinceId",
            "regencies/$provinceId.json",
            callback
        )
    }

    fun fetchDistricts(
        context: Context,
        regencyId: String,
        callback: (Result<List<Region>>) -> Unit
    ) {
        if (regencyId.isBlank()) {
            callback(Result.failure(IllegalArgumentException("Kabupaten/Kota belum dipilih.")))
            return
        }
        load(
            context.applicationContext,
            "districts_$regencyId",
            "districts/$regencyId.json",
            callback
        )
    }

    fun fetchVillages(
        context: Context,
        districtId: String,
        callback: (Result<List<Region>>) -> Unit
    ) {
        if (districtId.isBlank()) {
            callback(Result.failure(IllegalArgumentException("Kecamatan belum dipilih.")))
            return
        }
        load(
            context.applicationContext,
            "villages_$districtId",
            "villages/$districtId.json",
            callback
        )
    }

    /** Compares an emsifa ID such as "32.04.05" with a NIK digit prefix such as "320405". */
    fun matchesNikPrefix(regionId: String, digitPrefix: String): Boolean =
        regionId.filter(Char::isDigit) == digitPrefix.filter(Char::isDigit)

    private fun load(
        context: Context,
        cacheKey: String,
        path: String,
        callback: (Result<List<Region>>) -> Unit
    ) {
        memoryCache[cacheKey]?.let { cached ->
            mainHandler.post { callback(Result.success(cached)) }
            return
        }

        executor.execute {
            val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val cachedJson = preferences.getString(cacheKey, null)
            if (!cachedJson.isNullOrBlank()) {
                val cached = parseRegions(cachedJson)
                if (cached != null) {
                    memoryCache[cacheKey] = cached
                    mainHandler.post { callback(Result.success(cached)) }
                    return@execute
                }
            }

            try {
                val json = fetchJson(BASE_URL + path)
                val regions = parseRegions(json)
                    ?: throw IOException("Format data wilayah tidak valid.")
                memoryCache[cacheKey] = regions
                preferences.edit().putString(cacheKey, json).apply()
                mainHandler.post { callback(Result.success(regions)) }
            } catch (error: Exception) {
                mainHandler.post { callback(Result.failure(error)) }
            }
        }
    }

    private fun fetchJson(urlString: String): String {
        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IOException("Server wilayah membalas kode $status.")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseRegions(json: String): List<Region>? = try {
        val array = JSONArray(json)
        buildList(array.length()) {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.safeString("id")
                val name = item.safeString("name")
                if (id.isNotEmpty() && name.isNotEmpty()) {
                    add(Region(id, name))
                }
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun JSONObject.safeString(key: String): String =
        if (!has(key) || isNull(key)) "" else optString(key, "").trim()
}
