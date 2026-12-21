package com.teco.ventago.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PushRegistrationTest {
    private val current = PushRegistration("user", tokenKey("test-token:ABC_-"), true)

    @Test fun matchesFirestoreKeyAndPreservesCreationOnHeartbeat() {
        assertEquals("03af87a57f3fa3aed366dac50104e669bc0d6a8e63110b0bbf4cab258d39969f", current.key)
        val timestamp = Any()
        val fields = current.copy(enabled = false).activity("1.2.3", timestamp)
        assertEquals(setOf("platform", "appVersion", "notificationsEnabled", "lastSeenAt"), fields.keys)
        assertEquals("android", fields["platform"])
        assertEquals("1.2.3", fields["appVersion"])
        assertEquals(false, fields["notificationsEnabled"])
        assertEquals(timestamp, fields["lastSeenAt"])
    }

    @Test fun onlyCoalescesTheSameRegisteredDeviceForSixHours() {
        assertFalse(current.isRecent(null, 0))
        assertTrue(current.isRecent(current, 100))
        assertFalse(current.isRecent(current, 21_600_000))
        assertFalse(current.isRecent(current.copy(uid = "other"), 1))
        assertFalse(current.isRecent(current.copy(enabled = false), 1))
        assertFalse(current.isRecent(current.copy(key = "rotated"), 1))
    }
}
