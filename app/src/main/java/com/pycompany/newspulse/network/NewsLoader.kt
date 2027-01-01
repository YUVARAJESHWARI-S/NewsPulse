package com.pycompany.newspulse.network

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.bumptech.glide.Glide
import com.pycompany.newspulse.R
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

object NewsLoader {

    private const val TAG = "NewsLoader"
    private const val BASE_URL = Backend.URL

    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var requestId = 0

    private data class Article(
        val title: String,
        val description: String,
        val image: String,
        val url: String,
        val source: String
    )

    // GNews "all" category illa, adhanaala "general"
    private val categories = linkedMapOf(
        R.id.categoryAll to "general",
        R.id.categoryTechnology to "technology",
        R.id.categoryBusiness to "business",
        R.id.categorySports to "sports"
    )

    // App open aagum bodhu MainActivity idha call pannum
    fun start(activity: Activity) {
        categories.forEach { (viewId, category) ->
            activity.findViewById<View>(viewId).setOnClickListener {
                loadCategory(activity, viewId, category)
            }
        }
        loadHome(activity)
    }

    fun loadHome(activity: Activity) {
        loadCategory(activity, R.id.categoryAll, "general")
    }

    fun showSaved(activity: Activity) {
        ++requestId
        highlight(activity, View.NO_ID)
        val saved = SavedNews.all(activity).map {
            Article(
                title = text(it, "title"),
                description = text(it, "description"),
                image = text(it, "image"),
                url = text(it, "url"),
                source = text(it, "source")
            )
        }
        if (saved.isEmpty()) {
            showMessage(activity, "No saved news", "Tap the heart on any story to save it.")
        } else {
            showArticles(activity, saved)
        }
    }

    fun loadTopic(activity: Activity, category: String) {
        loadCategory(activity, View.NO_ID, category)
    }

    fun search(activity: Activity, query: String) {
        highlight(activity, View.NO_ID)
        request(
            activity,
            "/api/news/search?q=" + URLEncoder.encode(query, "UTF-8"),
            "Searching \"$query\"..."
        )
    }

    private fun loadCategory(activity: Activity, viewId: Int, category: String) {
        highlight(activity, viewId)
        request(activity, "/api/news?category=$category", "Loading latest news...")
    }

    private fun request(activity: Activity, path: String, loadingText: String) {
        val id = ++requestId
        showMessage(activity, loadingText, "Please wait...")

        executor.execute {
            try {
                val articles = fetch(path)
                Log.d(TAG, "$path: ${articles.size} articles")
                mainHandler.post {
                    if (id == requestId && !isClosed(activity)) {
                        if (articles.isEmpty()) {
                            showMessage(activity, "No news found", "Try another word or category.")
                        } else {
                            showArticles(activity, articles)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "News load failed: $path", e)
                mainHandler.post {
                    if (id == requestId && !isClosed(activity)) {
                        showMessage(
                            activity,
                            "Could not load news",
                            "${e.javaClass.simpleName}: ${e.message}"
                        )
                    }
                }
            }
        }
    }

    private fun fetch(path: String): List<Article> {
        val connection = URL(BASE_URL + path).openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "GET"
            Backend.authorize(connection)
            connection.connectTimeout = 10000
            connection.readTimeout = 90000

            val code = connection.responseCode
            val stream =
                if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""

            if (code !in 200..299) {
                throw Exception("HTTP $code ${body.take(200)}")
            }

            val array = JSONObject(body).optJSONArray("articles") ?: return emptyList()
            val result = mutableListOf<Article>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                result.add(
                    Article(
                        title = text(item, "title"),
                        description = text(item, "description"),
                        image = text(item, "image"),
                        url = text(item, "url"),
                        source = item.optJSONObject("source")
                            ?.let { text(it, "name") } ?: ""
                    )
                )
            }
            return result
        } finally {
            connection.disconnect()
        }
    }

    private fun text(json: JSONObject, key: String): String =
        if (json.isNull(key)) "" else json.optString(key)

    private fun showMessage(activity: Activity, title: String, description: String) {
        val titleView = activity.findViewById<TextView>(R.id.breakingNewsTitle)
        val descriptionView = activity.findViewById<TextView>(R.id.breakingNewsDescription)
        val image = activity.findViewById<ImageView>(R.id.breakingNewsImage)

        titleView.text = title
        descriptionView.text = description
        Glide.with(activity).clear(image)
        image.setImageDrawable(ColorDrawable(Color.parseColor("#0B1228")))

        listOf<View>(titleView, descriptionView, image).forEach {
            it.setOnClickListener(null)
        }
        activity.findViewById<LinearLayout>(R.id.trendingNewsContainer).removeAllViews()
    }

    private fun showArticles(activity: Activity, articles: List<Article>) {
        val first = articles.first()
        val title = activity.findViewById<TextView>(R.id.breakingNewsTitle)
        val description = activity.findViewById<TextView>(R.id.breakingNewsDescription)
        val image = activity.findViewById<ImageView>(R.id.breakingNewsImage)

        title.text = first.title
        description.text = first.description
        loadImage(activity, first.image, image)

        listOf<View>(title, description, image).forEach { view ->
            view.setOnClickListener { openArticle(activity, first.url) }
        }

        val container = activity.findViewById<LinearLayout>(R.id.trendingNewsContainer)
        container.removeAllViews()
        articles.forEach { container.addView(createRow(activity, it)) }
    }

    private fun createRow(activity: Activity, article: Article): View {
        fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.color.card_bg)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            setOnClickListener { openArticle(activity, article.url) }
        }

        val image = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(72))
        }
        loadImage(activity, article.image, image)

        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
        }
        column.addView(TextView(activity).apply {
            text = article.title
            textSize = 14f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        column.addView(TextView(activity).apply {
            text = article.source
            textSize = 12f
            setPadding(0, dp(4), 0, 0)
            setTextColor(Color.parseColor("#00D9FF"))
        })

        row.addView(image)
        row.addView(column)
        row.addView(
            SavedNews.button(
                activity, article.title, article.description,
                article.image, article.url, article.source
            )
        )
        return row
    }

    private fun loadImage(activity: Activity, url: String, view: ImageView) {
        val blank = ColorDrawable(Color.parseColor("#0B1228"))
        Glide.with(activity)
            .load(url)
            .placeholder(blank)
            .error(blank)
            .fallback(blank)
            .into(view)
    }

    private fun highlight(activity: Activity, selectedId: Int) {
        categories.keys.forEach { viewId ->
            val selected = viewId == selectedId
            activity.findViewById<TextView>(viewId).apply {
                setBackgroundResource(
                    if (selected) R.color.electric_cyan else R.color.card_bg
                )
                setTextColor(if (selected) Color.BLACK else Color.WHITE)
            }
        }
    }

    private fun openArticle(activity: Activity, url: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(activity, "Cannot open article", Toast.LENGTH_SHORT).show()
        }
    }

    private fun isClosed(activity: Activity) =
        activity.isFinishing || activity.isDestroyed
}