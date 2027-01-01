package com.pycompany.newspulse.network

import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import java.net.HttpURLConnection
import java.util.concurrent.TimeUnit

// Backend address ore edathula. Background thread-la mattum use pannanum.
object Backend {

    const val URL = "http://127.0.0.1:5000"

    // Login panna user nu backend-kku sollum
    fun authorize(connection: HttpURLConnection) {
        token()?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
    }

    fun token(): String? = try {
        FirebaseAuth.getInstance().currentUser?.let {
            Tasks.await(it.getIdToken(false), 15, TimeUnit.SECONDS).token
        }
    } catch (e: Exception) {
        Log.e("Backend", "Login token failed", e)
        null
    }
}