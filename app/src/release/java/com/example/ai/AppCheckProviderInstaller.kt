package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

private const val TAG = "AppCheckInit"

/**
 * Release-only Firebase App Check provider using Google Play Integrity.
 * Debug provider classes and debug token logic are excluded from release builds.
 */
internal fun installVariantAppCheckProvider(
    context: Context,
    intent: Intent?,
    firebaseApp: FirebaseApp
) {
    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
        PlayIntegrityAppCheckProviderFactory.getInstance()
    )
    Log.d(TAG, "PlayIntegrityAppCheckProviderFactory installed for release build.")
}
