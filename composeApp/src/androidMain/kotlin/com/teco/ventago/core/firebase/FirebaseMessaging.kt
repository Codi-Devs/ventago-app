package com.teco.ventago.core.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import com.teco.ventago.core.MessagingService

fun observePushLogin() {
    FirebaseAuth.getInstance().addAuthStateListener { auth ->
        if (auth.currentUser != null) getToken()
    }
}

actual fun getToken() {
    val auth = FirebaseAuth.getInstance()
    val uid = auth.currentUser?.uid ?: return
    FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
        if (auth.currentUser?.uid == uid) MessagingService.saveToken(token)
    }
}
