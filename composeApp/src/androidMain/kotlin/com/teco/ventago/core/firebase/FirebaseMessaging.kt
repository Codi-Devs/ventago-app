package com.teco.ventago.core.firebase

import com.google.firebase.auth.FirebaseAuth
import com.teco.ventago.core.MessagingService

fun observePushLogin() {
    FirebaseAuth.getInstance().addAuthStateListener { MessagingService.sessionChanged() }
}

actual fun getToken() = MessagingService.refresh()
