
package com.pycompany.newspulse.network

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object NewsPulseApi {

    private const val BASE_URL = Backend.URL

    private val executor = Executors.newSingleThreadExecutor()

    fun sendMessage(
        message: String,
        callback: (String?, String?) -> Unit
    ) {
        executor.execute {
            var connection: HttpURLConnection? = null

            try {
                connection = URL("$BASE_URL/api/chat")
                    .openConnection() as HttpURLConnection

                connection.requestMethod = "POST"
                Backend.authorize(connection)
                connection.connectTimeout = 10000
                connection.readTimeout = 90000
                connection.doOutput = true
                connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
                )

                val request = JSONObject().apply {
                    put("message", message)
                }

                connection.outputStream.use { output ->
                    output.write(request.toString().toByteArray())
                }

                val responseCode = connection.responseCode

                val responseStream =
                    if (responseCode in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    }

                val responseText =
                    responseStream.bufferedReader().use {
                        it.readText()
                    }

                val json = JSONObject(responseText)

                if (responseCode in 200..299) {
                    val reply = json.optString("reply")
                    android.os.Handler(
                        android.os.Looper.getMainLooper()
                    ).post {
                        callback(reply, null)
                    }
                } else {
                    val error = json.optString(
                        "message",
                        "Server error"
                    )
                    android.os.Handler(
                        android.os.Looper.getMainLooper()
                    ).post {
                        callback(null, error)
                    }
                }

            } catch (e: Exception) {
                android.os.Handler(
                    android.os.Looper.getMainLooper()
                ).post {
                    callback(null, e.message ?: "Connection failed")
                }
            } finally {
                connection?.disconnect()
            }
        }
    }
}
