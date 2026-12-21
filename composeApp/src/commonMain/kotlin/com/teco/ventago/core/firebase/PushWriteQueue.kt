package com.teco.ventago.core.firebase

// Deliberately avoid a generated toString containing the registration token.
class PushWrite internal constructor(
    val uid: String,
    val token: String,
    val enabled: Boolean,
    internal val session: Long,
) {
    internal fun matches(other: PushWrite?) =
        other != null && uid == other.uid && token == other.token && enabled == other.enabled
}

/**
 * Main-thread state shared by the Android and iOS registration adapters.
 * A write owns its slot through all fallback callbacks. Only the last pending
 * observation matters, even if it matches the state before the ongoing write.
 */
class PushWriteQueue {
    private var session = 0L
    private var observation = 0L
    private var active: PushWrite? = null
    private var pending: PushWrite? = null
    private var confirmed: PushWrite? = null
    private var confirmedAt = 0L

    fun sessionChanged() {
        session++
        observation++
        pending = null
        confirmed = null
        // Keep the active slot until Firestore finishes. A new session must
        // never race an already submitted write, even for the same UID.
    }

    fun beginObservation(): Long = ++observation

    fun offer(sequence: Long, uid: String, token: String, enabled: Boolean, nowMillis: Long): PushWrite? {
        if (sequence != observation || token.isBlank()) return null
        pending = PushWrite(uid, token, enabled, session)
        return drain(nowMillis)
    }

    fun isCurrent(write: PushWrite): Boolean = active === write && write.session == session

    fun finish(write: PushWrite, metadataSaved: Boolean, nowMillis: Long): PushWrite? {
        if (active !== write) return null
        if (metadataSaved && isCurrent(write)) {
            confirmed = write
            confirmedAt = nowMillis
        }
        active = null
        return drain(nowMillis)
    }

    private fun drain(nowMillis: Long): PushWrite? {
        if (active != null) return null
        val next = pending ?: return null
        pending = null
        if (next.matches(confirmed) && nowMillis - confirmedAt in 0 until 21_600_000L) return null
        active = next
        return next
    }
}
