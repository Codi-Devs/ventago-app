package com.teco.ventago.core

import android.app.NotificationManager
import android.os.Handler
import android.os.SystemClock
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.teco.ventago.core.firebase.PushWrite
import com.teco.ventago.core.firebase.PushWriteQueue
import java.security.MessageDigest

class MessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        Handler(mainLooper).post { offer(queue.beginObservation(), uid, token) }
    }

    companion object {
        // Only main-thread callbacks touch the queue, never Firestore transaction threads.
        private val queue = PushWriteQueue()

        fun sessionChanged() {
            queue.sessionChanged()
            refresh()
        }

        fun refresh() {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
            val sequence = queue.beginObservation()
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                offer(sequence, uid, token)
            }
        }

        private fun offer(sequence: Long, uid: String, token: String) {
            if (FirebaseAuth.getInstance().currentUser?.uid != uid) return
            val context = FirebaseApp.getInstance().applicationContext
            val enabled = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
            queue.offer(sequence, uid, token, enabled, SystemClock.elapsedRealtime())?.let(::register)
        }

        private fun register(write: PushWrite) {
            val auth = FirebaseAuth.getInstance()
            val uid = write.uid
            val context = FirebaseApp.getInstance().applicationContext
            val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
            val key = tokenKey(write.token)
            val db = FirebaseFirestore.getInstance()
            val ref = db.collection("device_tokens").document(uid)
            val registration = mapOf("tokens" to FieldValue.arrayUnion(write.token))
            val activity = write.activity(version, FieldValue.serverTimestamp())
            db.runTransaction { transaction ->
                val document = transaction.get(ref)
                if (auth.currentUser?.uid != uid) return@runTransaction false
                val metadata = if (document.get("tokenMetadata.$key.createdAt") is Timestamp) activity
                    else activity + ("createdAt" to FieldValue.serverTimestamp())
                transaction.set(ref, registration + ("tokenMetadata" to mapOf(key to metadata)), SetOptions.merge())
                true
            }.addOnCompleteListener { transaction ->
                if (transaction.isSuccessful || !canWrite(write)) {
                    finish(write, transaction.isSuccessful && transaction.result == true)
                } else {
                    // Keep this write in flight through the offline merge and legacy fallback.
                    ref.set(registration + ("tokenMetadata" to mapOf(key to activity)), SetOptions.merge())
                        .addOnCompleteListener { merge ->
                            if (merge.isSuccessful || !canWrite(write)) {
                                finish(write, merge.isSuccessful)
                            } else {
                                ref.set(registration, SetOptions.merge()).addOnCompleteListener {
                                    finish(write, false)
                                }
                            }
                        }
                }
            }
        }

        private fun canWrite(write: PushWrite) =
            queue.isCurrent(write) && FirebaseAuth.getInstance().currentUser?.uid == write.uid

        private fun finish(write: PushWrite, saved: Boolean) {
            queue.finish(write, saved && canWrite(write), SystemClock.elapsedRealtime())?.let(::register)
        }
    }
}

internal fun tokenKey(token: String): String = MessageDigest.getInstance("SHA-256")
    .digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

internal fun PushWrite.activity(version: String, timestamp: Any) = mapOf(
    "platform" to "android",
    "appVersion" to version,
    "notificationsEnabled" to enabled,
    "lastSeenAt" to timestamp,
)
