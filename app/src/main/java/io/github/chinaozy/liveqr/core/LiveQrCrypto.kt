package io.github.chinaozy.liveqr.core

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedPayload(
    val iv: String,
    val ct: String,
)

data class ParsedConnection(
    val serverUrl: String?,
    val secret: String?,
)

object LiveQrCrypto {
    private const val AUTH_PREFIX = "liveqr-auth:"
    private const val ENC_PREFIX = "liveqr-enc:"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128

    private val secureRandom = SecureRandom()
    private val b64UrlEncoder = Base64.getUrlEncoder().withoutPadding()
    private val b64UrlDecoder = Base64.getUrlDecoder()

    fun toBase64Url(bytes: ByteArray): String = b64UrlEncoder.encodeToString(bytes)

    fun fromBase64Url(value: String): ByteArray {
        val normalized = value.trim()
        require(normalized.isNotEmpty()) { "Empty base64url string" }
        return b64UrlDecoder.decode(normalized)
    }

    fun deriveAuthToken(secret: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((AUTH_PREFIX + secret).toByteArray(StandardCharsets.UTF_8))
        return toBase64Url(digest)
    }

    fun deriveAesKey(secret: String): SecretKey {
        val raw = MessageDigest.getInstance("SHA-256")
            .digest((ENC_PREFIX + secret).toByteArray(StandardCharsets.UTF_8))
        return SecretKeySpec(raw, "AES")
    }

    fun encryptPayload(secret: String, plainText: String): EncryptedPayload {
        val key = deriveAesKey(secret)
        return encryptPayload(key, plainText)
    }

    fun encryptPayload(key: SecretKey, plainText: String): EncryptedPayload {
        val iv = ByteArray(IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val cipherBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        return EncryptedPayload(
            iv = toBase64Url(iv),
            ct = toBase64Url(cipherBytes),
        )
    }

    fun decryptPayload(secret: String, ivB64Url: String, ctB64Url: String): String {
        val key = deriveAesKey(secret)
        return decryptPayload(key, ivB64Url, ctB64Url)
    }

    fun decryptPayload(key: SecretKey, ivB64Url: String, ctB64Url: String): String {
        val iv = fromBase64Url(ivB64Url)
        val ct = fromBase64Url(ctB64Url)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val plainBytes = cipher.doFinal(ct)
        return String(plainBytes, StandardCharsets.UTF_8)
    }

    /**
     * Parses either a full Live QR link (e.g. `https://example.workers.dev/u#k=secret`
     * or `https://example.workers.dev/#k=secret`) or a bare secret/URL.
     */
    fun parseConnectionInput(rawInput: String): ParsedConnection {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ParsedConnection(null, null)

        val looksLikeUrl = trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        if (!looksLikeUrl) {
            val hashIdx = trimmed.indexOf('#')
            if (hashIdx != -1) {
                val k = extractParam(trimmed.substring(hashIdx + 1), "k")
                if (!k.isNullOrEmpty()) {
                    return ParsedConnection(null, k)
                }
            }
            return ParsedConnection(null, trimmed)
        }

        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return ParsedConnection(null, null)
            val host = uri.host ?: return ParsedConnection(null, null)
            val portPart = if (uri.port != -1) ":${uri.port}" else ""
            val origin = "$scheme://$host$portPart"

            val fragmentSecret = uri.rawFragment?.let { extractParam(it, "k") }
            val querySecret = uri.rawQuery?.let { extractParam(it, "k") }
            val secret = fragmentSecret ?: querySecret
            ParsedConnection(serverUrl = origin, secret = secret?.takeIf { it.isNotEmpty() })
        } catch (_: Exception) {
            ParsedConnection(null, null)
        }
    }

    fun normalizeServerUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return try {
            val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                trimmed
            } else {
                "https://$trimmed"
            }
            val uri = URI(withScheme)
            val scheme = uri.scheme?.lowercase() ?: return ""
            val host = uri.host ?: return ""
            val portPart = if (uri.port != -1) ":${uri.port}" else ""
            val path = uri.rawPath?.trimEnd('/') ?: ""
            // Strip /u or /api/* if pasted accidentally
            val basePath = when {
                path == "/u" -> ""
                path.startsWith("/api/") -> ""
                else -> path
            }
            "$scheme://$host$portPart$basePath"
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractParam(rawParams: String, key: String): String? {
        if (rawParams.isEmpty()) return null
        for (pair in rawParams.split('&')) {
            val eqIdx = pair.indexOf('=')
            val rawK = if (eqIdx == -1) pair else pair.substring(0, eqIdx)
            val decodedK = URLDecoder.decode(rawK, StandardCharsets.UTF_8.name())
            if (decodedK == key && eqIdx != -1) {
                val rawV = pair.substring(eqIdx + 1)
                return URLDecoder.decode(rawV, StandardCharsets.UTF_8.name())
            }
        }
        return null
    }
}
