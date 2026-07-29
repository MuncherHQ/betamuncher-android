package com.betamuncher.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * CROSS-REPO CONTRACT: `sync-hmac-vector.json` is a golden vector shared with the backend.
 * An identical copy lives in betamuncher-web at `src/lib/__fixtures__/sync-hmac-vector.json`
 * and is asserted there by `src/lib/hmac-contract.test.ts` against the production
 * `decodeDeviceSigningKey` → `verifyHmac` path. **Both copies must be updated together** —
 * changing one alone means the Android client and `/api/sync` silently stop agreeing.
 */
class BackendSyncServiceTest {

    private val vector = HmacVector.load()

    @Test
    fun `signPayload reproduces the shared cross-repo golden signature`() {
        val actual = BackendSyncService.signPayload(
            secret = vector.signingKey,
            timestamp = vector.timestamp,
            deviceId = vector.deviceId,
            body = vector.requestBody,
        )

        assertEquals(vector.expectedSignature, actual)
    }

    @Test
    fun `signPayload keys the MAC with the decoded key bytes not the Base64 text`() {
        // The backend Base64-decodes the signing key before keying the MAC. Keying with the
        // Base64 characters instead (the old bug) produces a different, always-rejected MAC.
        val rawKeyBytes = Base64.getUrlDecoder().decode(vector.signingKey.trimEnd('='))
        assertEquals(32, rawKeyBytes.size)
        assertEquals(vector.signingKeyRawHex, rawKeyBytes.joinToString("") { "%02x".format(it) })

        val signedWithBase64Text = hmacHex(
            key = vector.signingKey.toByteArray(Charsets.UTF_8),
            message = "${vector.timestamp}:${vector.deviceId}:${vector.requestBody}",
        )
        assertNotEquals(vector.expectedSignature, signedWithBase64Text)

        val signedWithRawBytes = hmacHex(
            key = rawKeyBytes,
            message = "${vector.timestamp}:${vector.deviceId}:${vector.requestBody}",
        )
        assertEquals(vector.expectedSignature, signedWithRawBytes)
    }

    @Test
    fun `signPayload tolerates unpadded and standard-alphabet secrets`() {
        val unpadded = vector.signingKey.trimEnd('=')
        val standardAlphabet = Base64.getEncoder().encodeToString(
            Base64.getUrlDecoder().decode(unpadded)
        )

        listOf(unpadded, standardAlphabet).forEach { secret ->
            assertEquals(
                vector.expectedSignature,
                BackendSyncService.signPayload(
                    secret = secret,
                    timestamp = vector.timestamp,
                    deviceId = vector.deviceId,
                    body = vector.requestBody,
                ),
            )
        }
    }

    @Test
    fun `signPayload is deterministic and lowercase hex of length 64`() {
        val a = BackendSyncService.signPayload(vector.signingKey, "1", "d", "{}")
        val b = BackendSyncService.signPayload(vector.signingKey, "1", "d", "{}")
        assertEquals(a, b)
        assertEquals(64, a.length)
        assertTrue(a.all { it in "0123456789abcdef" })
    }

    @Test
    fun `signPayload changes when any field changes`() {
        val otherKey = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(32) { 7 })
        val base = BackendSyncService.signPayload(vector.signingKey, "1700000000", "dev", "{}")
        assertNotEquals(base, BackendSyncService.signPayload(otherKey, "1700000000", "dev", "{}"))
        assertNotEquals(
            base,
            BackendSyncService.signPayload(vector.signingKey, "1700000001", "dev", "{}"),
        )
        assertNotEquals(
            base,
            BackendSyncService.signPayload(vector.signingKey, "1700000000", "dev2", "{}"),
        )
        assertNotEquals(
            base,
            BackendSyncService.signPayload(vector.signingKey, "1700000000", "dev", "{ }"),
        )
    }

    private fun hmacHex(key: ByteArray, message: String): String {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(message.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private data class HmacVector(
        val signingKey: String,
        val signingKeyRawHex: String,
        val timestamp: String,
        val deviceId: String,
        val requestBody: String,
        val expectedSignature: String,
    ) {
        companion object {
            private const val RESOURCE = "/sync-hmac-vector.json"

            fun load(): HmacVector {
                val json = requireNotNull(
                    HmacVector::class.java.getResourceAsStream(RESOURCE)
                ) { "Missing test resource $RESOURCE" }.use { it.readBytes().toString(Charsets.UTF_8) }

                return HmacVector(
                    signingKey = json.stringField("signingKey"),
                    signingKeyRawHex = json.stringField("signingKeyRawHex"),
                    timestamp = json.stringField("timestamp"),
                    deviceId = json.stringField("deviceId"),
                    requestBody = json.stringField("requestBody"),
                    expectedSignature = json.stringField("expectedSignature"),
                )
            }

            /**
             * Minimal string-field reader. `org.json` is stubbed out in plain JVM unit tests,
             * and the fixture is a flat object of string values, so a tiny reader keeps this
             * test dependency-free and Robolectric-free.
             */
            private fun String.stringField(key: String): String {
                val marker = "\"$key\""
                val keyIdx = indexOf(marker)
                require(keyIdx >= 0) { "Fixture is missing field \"$key\"" }
                val colonIdx = indexOf(':', keyIdx + marker.length)
                require(colonIdx >= 0) { "Fixture field \"$key\" has no value" }
                var i = indexOf('"', colonIdx + 1) + 1
                require(i > 0) { "Fixture field \"$key\" is not a string" }

                val sb = StringBuilder()
                while (i < length) {
                    when (val c = this[i]) {
                        '\\' -> {
                            i++
                            when (val esc = this[i]) {
                                '"' -> sb.append('"')
                                '\\' -> sb.append('\\')
                                '/' -> sb.append('/')
                                'b' -> sb.append('\b')
                                'n' -> sb.append('\n')
                                'r' -> sb.append('\r')
                                't' -> sb.append('\t')
                                'u' -> {
                                    sb.append(substring(i + 1, i + 5).toInt(16).toChar())
                                    i += 4
                                }
                                else -> sb.append(esc)
                            }
                            i++
                        }
                        '"' -> return sb.toString()
                        else -> {
                            sb.append(c)
                            i++
                        }
                    }
                }
                error("Fixture field \"$key\" has an unterminated string value")
            }
        }
    }
}
