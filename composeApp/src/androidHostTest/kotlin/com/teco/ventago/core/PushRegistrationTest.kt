package com.teco.ventago.core

import com.teco.ventago.core.firebase.PushWriteQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class PushRegistrationTest {
    @Test fun matchesFirestoreKeyAndPreservesCreationOnHeartbeat() {
        val queue = PushWriteQueue()
        val current = assertNotNull(queue.offer(queue.beginObservation(), "user", "test-token:ABC_-", false, 0))
        assertEquals("03af87a57f3fa3aed366dac50104e669bc0d6a8e63110b0bbf4cab258d39969f", tokenKey(current.token))
        val timestamp = Any()
        val fields = current.activity("1.2.3", timestamp)
        assertEquals(setOf("platform", "appVersion", "notificationsEnabled", "lastSeenAt"), fields.keys)
        assertEquals("android", fields["platform"])
        assertEquals("1.2.3", fields["appVersion"])
        assertEquals(false, fields["notificationsEnabled"])
        assertEquals(timestamp, fields["lastSeenAt"])
    }
}
