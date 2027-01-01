package com.pycompany.newspulse.network

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

object SavedNews {

    private const val PREFS = "saved_news"
    // Ovvoru user-kum thani saved list
    private val KEY: String
        get() = "articles_" + com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
    private const val FULL_HEART = "\u2665"
    private const val EMPTY_HEART = "\u2661"

    fun all(context: Context): List<JSONObject> {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        val array = JSONArray(stored)
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private fun isSaved(context: Context, url: String): Boolean =
        all(context).any { it.optString("url") == url }

    private fun toggle(context: Context, article: JSONObject): Boolean {
        val url = article.optString("url")
        val current = all(context)
        val remaining = current.filter { it.optString("url") != url }
        val nowSaved = remaining.size == current.size
        val updated = if (nowSaved) listOf(article) + remaining else remaining

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, JSONArray(updated).toString())
            .apply()
        return nowSaved
    }

    fun button(
        activity: Activity,
        title: String,
        description: String,
        image: String,
        url: String,
        source: String
    ): TextView {
        val article = JSONObject()
            .put("title", title)
            .put("description", description)
            .put("image", image)
            .put("url", url)
            .put("source", source)
        val size = (48 * activity.resources.displayMetrics.density).toInt()

        return TextView(activity).apply {
            text = if (isSaved(activity, url)) FULL_HEART else EMPTY_HEART
            textSize = 24f
            gravity = Gravity.CENTER
            contentDescription = "Save article"
            setTextColor(Color.parseColor("#00D9FF"))
            layoutParams = LinearLayout.LayoutParams(size, size)
            setOnClickListener {
                val saved = toggle(activity, article)
                text = if (saved) FULL_HEART else EMPTY_HEART
                Toast.makeText(
                    activity,
                    if (saved) "Saved" else "Removed",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
}