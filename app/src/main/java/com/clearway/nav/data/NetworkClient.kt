package com.clearway.nav.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Shared HTTP client and lenient JSON serializer used across Clearway repositories.
 * Supports an explicit [forceOffline] short-circuit and a 50 MB persistent disk cache.
 */
object NetworkClient {
    const val USER_AGENT = "ClearwayNav/1.0 (Android)"
    private const val HTTP_CACHE_DIR_NAME = "clearway_http_cache"
    private const val HTTP_CACHE_MAX_BYTES = 50L * 1024L * 1024L

    /**
     * When `true`, all outbound HTTP requests fail fast with [IOException] so zero mobile data is used.
     */
    @Volatile
    var forceOffline: Boolean = false

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Volatile
    private var clientRef: OkHttpClient = buildClient(cache = null)

    val httpClient: OkHttpClient
        get() = clientRef

    /**
     * Initializes the shared [OkHttpClient] with a 50 MB persistent HTTP disk cache.
     */
    fun initialize(context: Context) {
        runCatching {
            val cacheDir = File(context.applicationContext.cacheDir, HTTP_CACHE_DIR_NAME)
            val cache = Cache(cacheDir, HTTP_CACHE_MAX_BYTES)
            clientRef = buildClient(cache)
        }
    }

    private fun buildClient(cache: Cache?): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val request = chain.request()
                    .newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
                chain.proceed(request)
            }
        if (cache != null) {
            builder.cache(cache)
        }
        return builder.build()
    }

    /**
     * Executes an HTTP GET on [Dispatchers.IO] and returns the response body string.
     */
    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): Result<String> =
        withContext(Dispatchers.IO) {
            if (forceOffline) {
                return@withContext Result.failure(IOException("Offline mode enabled"))
            }
            runCatching {
                val builder = Request.Builder().url(url).get()
                headers.forEach { (k, v) -> builder.header(k, v) }
                clientRef.newCall(builder.build()).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} for $url")
                    }
                    body
                }
            }
        }

    /**
     * Executes an HTTP POST form request on [Dispatchers.IO] and returns the response body string.
     */
    suspend fun postForm(url: String, formFields: Map<String, String>): Result<String> =
        withContext(Dispatchers.IO) {
            if (forceOffline) {
                return@withContext Result.failure(IOException("Offline mode enabled"))
            }
            runCatching {
                val formBuilder = FormBody.Builder()
                formFields.forEach { (k, v) -> formBuilder.add(k, v) }
                val request = Request.Builder()
                    .url(url)
                    .post(formBuilder.build())
                    .build()
                clientRef.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} for $url")
                    }
                    body
                }
            }
        }
}
