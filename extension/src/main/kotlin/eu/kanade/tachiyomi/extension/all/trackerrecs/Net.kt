package eu.kanade.tachiyomi.extension.all.trackerrecs

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/*
 * Plain blocking helpers. Deliberately uses only OkHttp (part of the source API) and Android's
 * built-in org.json, so nothing here depends on library versions the host app happens to ship.
 */

private val pool: ExecutorService = Executors.newFixedThreadPool(3) { r ->
    Thread(r, "TrackerRecs").apply { isDaemon = true }
}

/** Runs blocking [block] off the caller's thread. Uses only kotlin stdlib coroutine intrinsics. */
internal suspend fun <T> io(block: () -> T): T = suspendCoroutine { cont ->
    pool.execute {
        try {
            cont.resume(block())
        } catch (e: Throwable) {
            cont.resumeWithException(e)
        }
    }
}

/** [reason] = the same in a few words, for the freshness message. */
open class ApiException(message: String, val reason: String? = null) : IOException(message)

/** Why a tracker's part failed, in a few words. */
internal fun reasonOf(e: Throwable): String = when (e) {
    is ApiException -> e.reason ?: "error"
    is InterruptedIOException -> "timed out"
    is UnknownHostException, is ConnectException -> "couldn't connect"
    is IOException -> "connection dropped"
    is JSONException -> "unexpected reply"
    else -> e.javaClass.simpleName
}

/** The token or username is wrong. Always shown, never papered over with the other tracker's results. */
class AccountException(message: String) : ApiException(message)

private const val RETRY_MS = 1500L

/** Spaces requests to one host so we stay under its rate limit, and retries when it's busy, slow or down. */
internal class Http(
    private val client: () -> OkHttpClient,
    private val minIntervalMs: Long,
    private val name: String,
    /** True if HTTP 401/403 means a bad token (AniList also uses 403 for outages). */
    private val usesToken: Boolean = false,
) {
    private val lock = Any()
    private var last = 0L
    private val cache = object : LinkedHashMap<String, Pair<Long, String>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, String>>?) = size > 120
    }

    /** Forgets saved replies, so the next requests really go out. */
    fun clear() = synchronized(cache) { cache.clear() }

    fun get(url: String, headers: Map<String, String> = emptyMap(), cacheMs: Long = 0): String {
        if (cacheMs > 0) {
            synchronized(cache) { cache[url] }?.let { (t, body) ->
                if (System.currentTimeMillis() - t < cacheMs) return body
            }
        }
        val req = Request.Builder().url(url)
            .header("Cache-Control", "no-cache") // skip the app's own HTTP cache; ours is above
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        val body = execute(req)
        if (cacheMs > 0) synchronized(cache) { cache[url] = System.currentTimeMillis() to body }
        return body
    }

    fun postJson(url: String, json: JSONObject, cacheMs: Long = 0): String {
        val payload = json.toString()
        val key = "$url#$payload"
        if (cacheMs > 0) {
            synchronized(cache) { cache[key] }?.let { (t, body) ->
                if (System.currentTimeMillis() - t < cacheMs) return body
            }
        }
        val req = Request.Builder().url(url)
            .header("Accept", "application/json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        val body = execute(req)
        if (cacheMs > 0) synchronized(cache) { cache[key] = System.currentTimeMillis() to body }
        return body
    }

    private fun execute(req: Request): String {
        var attempt = 0
        while (true) {
            throttle()
            val (res, text) = try {
                client().newCall(req).execute().use { it to it.body.string() }
            } catch (e: IOException) {
                // No connection at all: say so now instead of making the user wait twice
                if (e is UnknownHostException || e is ConnectException || attempt++ >= 1) throw e
                Thread.sleep(RETRY_MS)
                continue
            }
            when {
                res.code == 429 && attempt < 3 -> {
                    val wait = res.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 30) ?: 10
                    Thread.sleep(wait * 1000)
                    attempt++
                }
                res.code >= 500 && attempt < 2 -> Thread.sleep(RETRY_MS * ++attempt)
                usesToken && (res.code == 401 || res.code == 403) ->
                    throw AccountException("$name rejected your token (HTTP ${res.code}). Make a new one and paste it in the extension settings.")
                !res.isSuccessful -> throw ApiException("$name error HTTP ${res.code}: ${errorMessage(text)}", reason(res.code))
                else -> return text
            }
        }
    }

    private fun reason(code: Int) = when {
        code == 429 -> "too many requests"
        code >= 500 -> "server error $code"
        else -> "error $code"
    }

    private fun throttle() {
        synchronized(lock) {
            val wait = last + minIntervalMs - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            last = System.currentTimeMillis()
        }
    }

    private fun errorMessage(text: String): String = runCatching {
        val o = JSONObject(text)
        o.optString("message").ifEmpty {
            o.optJSONArray("errors")?.optJSONObject(0)?.optString("message").orEmpty()
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: text.take(160)
}

// ---- org.json helpers: org.json returns "" / "null" for missing or null values, which we don't want.

internal fun JSONObject.str(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

internal fun JSONObject.int(key: String): Int? =
    if (!has(key) || isNull(key)) null else optInt(key)

internal fun JSONObject.dbl(key: String): Double? =
    if (!has(key) || isNull(key)) null else optDouble(key).takeUnless { it.isNaN() }

internal fun JSONObject.obj(key: String): JSONObject? =
    if (!has(key) || isNull(key)) null else optJSONObject(key)

internal fun JSONObject.arr(key: String): JSONArray? =
    if (!has(key) || isNull(key)) null else optJSONArray(key)

internal fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optJSONObject(it) }
}

internal fun JSONArray?.strings(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { if (isNull(it)) null else optString(it).takeIf { s -> s.isNotBlank() } }
}
