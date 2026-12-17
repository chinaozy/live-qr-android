package io.github.chinaozy.liveqr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import javax.crypto.AEADBadTagException

class LiveQrCryptoTest {

    @Test
    fun deriveAuthTokenMatchesNodeLiveQr() {
        val token = LiveQrCrypto.deriveAuthToken("test-secret-123")
        assertEquals("vXpDTDrTm5Ef2PJND8sGM9_cksMsTKtIKYkaDLwALHU", token)
    }

    @Test
    fun decryptMatchesNodeLiveQrAesGcmVector() {
        val decrypted = LiveQrCrypto.decryptPayload(
            secret = "test-secret-123",
            ivB64Url = "AQIDBAUGBwgJCgsM",
            ctB64Url = "LFvSGzf5aTA6AsUNO1G3IN-EuAXiQnmanCBYyWGJHCazH4DBs9C8zD0fydyzZ64",
        )
        assertEquals("https://weixin.qq.com/x/123?a=1", decrypted)
    }

    @Test
    fun encryptDecryptRoundTripUnicodeAndMaxLength() {
        val secret = "my-secret-🔑"
        val plain = "https://mp.weixin.qq.com/s?title=测试二维码&n=" + "a".repeat(1800)
        val p1 = LiveQrCrypto.encryptPayload(secret, plain)
        val p2 = LiveQrCrypto.encryptPayload(secret, plain)

        assertNotEquals(p1.iv, p2.iv)
        assertNotEquals(p1.ct, p2.ct)
        assertEquals(plain, LiveQrCrypto.decryptPayload(secret, p1.iv, p1.ct))
        assertEquals(plain, LiveQrCrypto.decryptPayload(secret, p2.iv, p2.ct))
    }

    @Test(expected = AEADBadTagException::class)
    fun decryptWithWrongSecretFails() {
        val payload = LiveQrCrypto.encryptPayload("correct-secret", "hello")
        LiveQrCrypto.decryptPayload("wrong-secret", payload.iv, payload.ct)
    }

    @Test
    fun parseConnectionInputExtractsOriginAndDecodedSecret() {
        val watch = LiveQrCrypto.parseConnectionInput("https://qr.example.workers.dev/#k=abc%2B123%3D")
        assertEquals("https://qr.example.workers.dev", watch.serverUrl)
        assertEquals("abc+123=", watch.secret)

        val upload = LiveQrCrypto.parseConnectionInput("http://192.168.1.5:8787/u#k=myKey")
        assertEquals("http://192.168.1.5:8787", upload.serverUrl)
        assertEquals("myKey", upload.secret)

        val bare = LiveQrCrypto.parseConnectionInput("just-a-secret")
        assertNull(bare.serverUrl)
        assertEquals("just-a-secret", bare.secret)
    }
}
