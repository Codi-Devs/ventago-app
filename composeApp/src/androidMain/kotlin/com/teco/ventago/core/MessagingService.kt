package com.teco.ventago.core

import android.app.NotificationManager
import android.os.SystemClock
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessagingService
import java.security.MessageDigest

class MessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        android.os.Handler(mainLooper).post { saveToken(token) }
    }

    companion object {
        private var last: PushRegistration? = null
        private var lastWrite = 0L

        // FCM, auth and foreground callbacks may arrive together on the main thread.
        fun saveToken(token: String) {
            if (token.isBlank()) return
            val auth = FirebaseAuth.getInstance()
            val uid = auth.currentUser?.uid ?: return
            val context = FirebaseApp.getInstance().applicationContext
            val enabled = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
            val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
            val current = PushRegistration(uid, tokenKey(token), enabled)
            val key = current.key
            val now = SystemClock.elapsedRealtime()
            if (current.isRecent(last, now - lastWrite)) return
            last = current
            lastWrite = now
            val db = FirebaseFirestore.getInstance()
            val ref = db.collection("device_tokens").document(uid)
            val registration = mapOf("tokens" to FieldValue.arrayUnion(token))
            val activity = current.activity(version, FieldValue.serverTimestamp())
            db.runTransaction { transaction ->
                val document = transaction.get(ref)
                if (auth.currentUser?.uid != uid) return@runTransaction
                val metadata = if (document.get("tokenMetadata.$key.createdAt") is Timestamp) activity
                    else activity + ("createdAt" to FieldValue.serverTimestamp())
                transaction.set(ref, registration + ("tokenMetadata" to mapOf(key to metadata)), SetOptions.merge())
                Unit
            }.addOnFailureListener {
                if (last == current) last = null
                // Transactions require a server read. Keep the existing offline arrayUnion path.
                if (auth.currentUser?.uid == uid) {
                    ref.set(registration + ("tokenMetadata" to mapOf(key to activity)), SetOptions.merge())
                        .addOnFailureListener {
                            if (auth.currentUser?.uid == uid) ref.set(registration, SetOptions.merge())
                        }
                }
            }
        }
    }
}

internal fun tokenKey(token: String): String = MessageDigest.getInstance("SHA-256")
    .digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

internal data class PushRegistration(val uid: String, val key: String, val enabled: Boolean) {
    fun isRecent(previous: PushRegistration?, elapsedMs: Long) =
        previous == this && elapsedMs in 0 until 6 * 60 * 60 * 1000L

    fun activity(version: String, timestamp: Any) = mapOf(
        "platform" to "android",
        "appVersion" to version,
        "notificationsEnabled" to enabled,
        "lastSeenAt" to timestamp,
    )
}
