package com.yourfinanceapp.backend.common.firebase

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

/**
 * The one Firebase Admin app of the process, shared by token verification and push delivery. Its
 * credentials come from `GOOGLE_APPLICATION_CREDENTIALS` or the environment's default credentials.
 */
object FirebaseApps {
    @Synchronized
    fun default(): FirebaseApp =
        FirebaseApp.getApps().firstOrNull()
            ?: FirebaseApp.initializeApp(FirebaseOptions.builder().setCredentials(GoogleCredentials.getApplicationDefault()).build())
}
