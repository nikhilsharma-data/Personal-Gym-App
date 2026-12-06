package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

private const val TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

internal fun installVariantAppCheckProvider(
    context: Context,
    intent: Intent?,
    firebaseApp: FirebaseApp
) {
    val persistenceKey = firebaseApp.persistenceKey
    val prefs = context.getSharedPreferences(
        "$DEBUG_STORE_PREFIX$persistenceKey",
        Context.MODE_PRIVATE
    )

    val debugTokenFromIntent = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
    if (!debugTokenFromIntent.isNullOrEmpty()) {
        // Synchronous commit() ensures the secret is written before DebugAppCheckProviderFactory reads it.
        prefs.edit()
            .putString(DEBUG_SECRET_KEY, debugTokenFromIntent)
            .commit()
        Log.d(TAG, "App Check debug secret configured from launch Intent.")
    } else {
        Log.i(
            TAG,
            "Debug build active without Intent debug token. Inspect Logcat tag 'DebugAppCheckProvider' " +
                "for your device's local debug secret and register it in Firebase Console -> App Check -> Manage debug tokens."
        )
    }

    val appCheck = FirebaseAppCheck.getInstance()
    appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
    Log.d(TAG, "DebugAppCheckProviderFactory installed.")

    // Trigger an initial non-blocking token lookup in debug builds so DebugAppCheckProvider
    // immediately generates and prints the local debug secret to Logcat on app launch.
    appCheck.getAppCheckToken(false)
        .addOnSuccessListener {
            Log.i(TAG, "Firebase App Check debug token verified successfully.")
        }
        .addOnFailureListener { e ->
            Log.w(
                TAG,
                "App Check debug token exchange did not succeed yet (${e.message}). " +
                    "If testing on a physical phone, register the debug secret logged by DebugAppCheckProvider in Firebase Console."
            )
        }
}
