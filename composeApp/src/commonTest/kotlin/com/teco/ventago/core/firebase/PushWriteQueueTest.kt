package com.teco.ventago.core.firebase

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PushWriteQueueTest {
    private val queue = PushWriteQueue()

    private fun offer(enabled: Boolean = true, uid: String = "user", token: String = "token", now: Long = 0) =
        queue.offer(queue.beginObservation(), uid, token, enabled, now)

    @Test fun noOpOrTokenOnlyFallbackNeverStartsTheCooldown() {
        val first = assertNotNull(offer())
        assertNull(queue.finish(first, metadataSaved = false, nowMillis = 1))
        assertNotNull(offer(now = 2))
    }

    @Test fun signOutAndSameUserLoginDuringATransactionRetriesImmediately() {
        val first = assertNotNull(offer())
        queue.sessionChanged()
        assertFalse(queue.isCurrent(first))
        queue.sessionChanged()
        assertNull(offer(now = 1))
        val retry = assertNotNull(queue.finish(first, metadataSaved = true, nowMillis = 2))
        assertTrue(queue.isCurrent(retry))
        assertNull(queue.finish(first, metadataSaved = true, nowMillis = 3))
        assertTrue(queue.isCurrent(retry))
    }

    @Test fun permissionChangeWaitsUntilTheOngoingWriteAndItsFallbackFinish() {
        val first = assertNotNull(offer(true))
        assertNull(offer(false))
        assertNull(offer(false))
        assertTrue(queue.isCurrent(first))
        val second = assertNotNull(queue.finish(first, metadataSaved = false, nowMillis = 1))
        assertFalse(second.enabled)
        assertNull(queue.finish(second, metadataSaved = true, nowMillis = 2))
        assertNull(offer(false, now = 3))
    }

    @Test fun aReversalMustOverrideThePendingWriteEvenWhenItMatchesTheCache() {
        val initial = assertNotNull(offer(true))
        assertNull(queue.finish(initial, true, 1))
        val revoked = assertNotNull(offer(false, now = 2))
        assertNull(offer(true, now = 3))
        val restored = assertNotNull(queue.finish(revoked, true, 4))
        assertTrue(restored.enabled)
    }

    @Test fun latePermissionOrTokenObservationCannotOverwriteNewerResult() {
        val stale = queue.beginObservation()
        val current = assertNotNull(offer(false))
        assertNull(queue.offer(stale, "user", "token", true, 1))
        assertNull(queue.finish(current, true, 2))
        val oldLogin = queue.beginObservation()
        queue.sessionChanged()
        assertNull(queue.offer(oldLogin, "user", "token", true, 3))
    }

    @Test fun cooldownStartsAtConfirmationAndIsSpecificToTheRegistration() {
        val first = assertNotNull(offer())
        assertNull(queue.finish(first, true, 50))
        assertNull(offer(now = 21_600_049))
        val next = assertNotNull(offer(now = 21_600_050))
        assertNull(queue.finish(next, true, 21_600_051))
        val rotated = assertNotNull(offer(token = "rotated", now = 21_600_052))
        assertNull(queue.finish(rotated, true, 21_600_053))
        assertNotNull(offer(uid = "other", token = "rotated", now = 21_600_054))
    }
}
