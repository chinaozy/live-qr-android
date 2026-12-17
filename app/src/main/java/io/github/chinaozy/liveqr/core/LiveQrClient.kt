package io.github.chinaozy.liveqr.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed class PollResult {
    data class Data(
        val seq: Long,
        val iv: String,
        val ct: String,
        val at: Long,
        val viewers: Int,
    ) : PollResult()

    data class Cleared(
        val seq: Long,
        val viewers: Int,
    ) : PollResult()

    data class Unchanged(
        val seq: Long,
        val viewers: Int,
    ) : PollResult()

    data class Unauthorized(val message: String) : PollResult()
    data class RateLimited(val message: String) : PollResult()
    data class NotConfigured(val message: String) : PollResult()
    data class Error(val code: Int, val message: String) : PollResult()
}

sealed class PushResult {
    data class Success(val seq: Long, val viewers: Int) : PushResult()
    data class Unauthorized(val message: String) : PushResult()
    data class RateLimited(val message: String) : PushResult()
    data class Error(val code: Int, val message: String) : PushResult()
}

sealed class ClearResult {
    data class Success(val seq: Long, val viewers: Int) : ClearResult()
    data class Unauthorized(val message: String) : ClearResult()
    data class RateLimited(val message: String) : ClearResult()
    data class Error(val code: Int, val message: String) : ClearResult()
}

sealed class HealthResult {
    data class Ok(val configured: Boolean, val uptimeSec: Long, val viewers: Int) : HealthResult()
    data class Error(val message: String) : HealthResult()
}

class LiveQrClient(
    private val httpClient: OkHttpClient = defaultOkHttpClient(),
) {
    suspend fun poll(
        baseUrl: String,
        authToken: String,
        since: Long,
        timeoutMs: Int = 15_000,
    ): PollResult = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trimEnd('/')
        val clampedTimeout = timeoutMs.coerceIn(1_000, 25_000)
        val url = "$cleanBase/api/poll?since=$since&timeout=$clampedTimeout"
        val request = Request.Builder()
            .url(url)
            .get()
            .header("x-auth", authToken)
            .header("cache-control", "no-store")
            .build()

        try {
            httpClient.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                val json = parseJsonOrNull(bodyStr)
                val msg = json?.optString("message").orEmpty()
                when (resp.code) {
                    200 -> {
                        if (json == null) {
                            return@withContext PollResult.Error(200, "响应格式异常")
                        }
                        val seq = json.optLong("seq", since)
                        val viewers = json.optInt("viewers", 0)
                        val unchanged = json.optBoolean("unchanged", false)
                        if (unchanged) {
                            return@withContext PollResult.Unchanged(seq = seq, viewers = viewers)
                        }
                        val iv = json.optString("iv", "")
                        val ct = json.optString("ct", "")
                        val at = json.optLong("at", 0L)
                        if (seq > 0L && iv.isNotEmpty() && ct.isNotEmpty()) {
                            PollResult.Data(seq = seq, iv = iv, ct = ct, at = at, viewers = viewers)
                        } else {
                            PollResult.Cleared(seq = seq, viewers = viewers)
                        }
                    }
                    403 -> PollResult.Unauthorized(msg.ifEmpty { "密钥校验失败" })
                    429 -> PollResult.RateLimited(msg.ifEmpty { "轮询过于频繁" })
                    503 -> PollResult.NotConfigured(msg.ifEmpty { "服务端未配置 SECRET" })
                    else -> PollResult.Error(resp.code, msg.ifEmpty { "HTTP ${resp.code}" })
                }
            }
        } catch (e: IOException) {
            PollResult.Error(-1, e.message ?: "网络异常")
        } catch (e: Exception) {
            PollResult.Error(-1, e.message ?: "请求失败")
        }
    }

    suspend fun push(
        baseUrl: String,
        authToken: String,
        payload: EncryptedPayload,
    ): PushResult = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trimEnd('/')
        val bodyJson = JSONObject()
            .put("iv", payload.iv)
            .put("ct", payload.ct)
            .toString()
        val request = Request.Builder()
            .url("$cleanBase/api/push")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("x-auth", authToken)
            .header("cache-control", "no-store")
            .build()

        try {
            httpClient.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                val json = parseJsonOrNull(bodyStr)
                val msg = json?.optString("message").orEmpty()
                when (resp.code) {
                    200 -> PushResult.Success(
                        seq = json?.optLong("seq", 0L) ?: 0L,
                        viewers = json?.optInt("viewers", 0) ?: 0,
                    )
                    403 -> PushResult.Unauthorized(msg.ifEmpty { "密钥校验失败" })
                    429 -> PushResult.RateLimited(msg.ifEmpty { "发送过于频繁" })
                    else -> PushResult.Error(resp.code, msg.ifEmpty { "HTTP ${resp.code}" })
                }
            }
        } catch (e: IOException) {
            PushResult.Error(-1, e.message ?: "网络异常")
        } catch (e: Exception) {
            PushResult.Error(-1, e.message ?: "发送失败")
        }
    }

    suspend fun clear(
        baseUrl: String,
        authToken: String,
    ): ClearResult = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trimEnd('/')
        val request = Request.Builder()
            .url("$cleanBase/api/clear")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .header("x-auth", authToken)
            .header("cache-control", "no-store")
            .build()

        try {
            httpClient.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                val json = parseJsonOrNull(bodyStr)
                val msg = json?.optString("message").orEmpty()
                when (resp.code) {
                    200 -> ClearResult.Success(
                        seq = json?.optLong("seq", 0L) ?: 0L,
                        viewers = json?.optInt("viewers", 0) ?: 0,
                    )
                    403 -> ClearResult.Unauthorized(msg.ifEmpty { "密钥校验失败" })
                    429 -> ClearResult.RateLimited(msg.ifEmpty { "操作过于频繁" })
                    else -> ClearResult.Error(resp.code, msg.ifEmpty { "HTTP ${resp.code}" })
                }
            }
        } catch (e: IOException) {
            ClearResult.Error(-1, e.message ?: "网络异常")
        } catch (e: Exception) {
            ClearResult.Error(-1, e.message ?: "清除失败")
        }
    }

    suspend fun healthz(baseUrl: String): HealthResult = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trimEnd('/')
        val request = Request.Builder()
            .url("$cleanBase/healthz")
            .get()
            .header("cache-control", "no-store")
            .build()

        try {
            httpClient.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                val json = parseJsonOrNull(bodyStr)
                if (resp.isSuccessful && json != null && json.optBoolean("ok", false)) {
                    HealthResult.Ok(
                        configured = json.optBoolean("configured", false),
                        uptimeSec = json.optLong("uptimeSec", 0L),
                        viewers = json.optInt("viewers", 0),
                    )
                } else {
                    HealthResult.Error(json?.optString("message")?.ifEmpty { null } ?: "HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            HealthResult.Error(e.message ?: "无法连接服务器")
        }
    }

    private fun parseJsonOrNull(raw: String): JSONObject? {
        if (raw.isBlank()) return null
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
