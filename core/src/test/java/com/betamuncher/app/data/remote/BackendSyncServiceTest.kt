package com.betamuncher.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendSyncServiceTest {

    @Test
    fun `signPayload matches independently computed HMAC-SHA256 vector`() {
        // Production passes a per-device encrypted secret; the HMAC scheme stays unchanged.
        // Expected value computed independently:
        //   printf '1700000000:device-abc:{"apps":[]}' | openssl dgst -sha256 -hmac 'test-secret'
        val expected = "717751cc5806196351d552b52e1df2a2930f2ff855482dfe522f0820caf67aa9"

        val actual = BackendSyncService.signPayload(
            secret = "test-secret",
            timestamp = "1700000000",
            deviceId = "device-abc",
            body = """{"apps":[]}""",
        )

        assertEquals(expected, actual)
    }

    @Test
    fun `signPayload is deterministic and lowercase hex of length 64`() {
        val a = BackendSyncService.signPayload("s", "1", "d", "{}")
        val b = BackendSyncService.signPayload("s", "1", "d", "{}")
        assertEquals(a, b)
        assertEquals(64, a.length)
        assertTrue(a.all { it in "0123456789abcdef" })
    }

    @Test
    fun `signPayload changes when any field changes`() {
        val base = BackendSyncService.signPayload("secret", "1700000000", "dev", "{}")
        assertNotEquals(base, BackendSyncService.signPayload("secret2", "1700000000", "dev", "{}"))
        assertNotEquals(base, BackendSyncService.signPayload("secret", "1700000001", "dev", "{}"))
        assertNotEquals(base, BackendSyncService.signPayload("secret", "1700000000", "dev2", "{}"))
        assertNotEquals(base, BackendSyncService.signPayload("secret", "1700000000", "dev", "{ }"))
    }
}
