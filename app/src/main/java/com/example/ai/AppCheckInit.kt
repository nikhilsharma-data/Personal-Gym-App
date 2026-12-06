package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp

private const val TAG = "AppCheckInit"

/**
 * Returns true if Firebase has been configured and initialized for this build
 * (i.e., valid google-services.json resources produced a default FirebaseApp).
 */
fun isFirebaseConfigured(context: Context): Boolean {
    return runCatching {
        FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
    }.getOrDefault(false)
}

/**
 * Initializes FirebaseApp and installs the build-variant App Check provider:
 * - Debug builds (`src/debug`): [com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory]
 * - Release builds (`src/release`): [com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory]
 *
 * Must be called from MainActivity.onCreate() before Compose UI, ViewModels, or Firebase AI calls.
 */
fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val firebaseApp = FirebaseApp.getApps(context).firstOrNull()
            ?: FirebaseApp.initializeApp(context)
        if (firebaseApp == null) {
            Log.w(TAG, "Firebase is not configured for this build; skipping App Check initialization. Offline features remain available.")
            return
        }

        installVariantAppCheckProvider(context, intent, firebaseApp)
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
