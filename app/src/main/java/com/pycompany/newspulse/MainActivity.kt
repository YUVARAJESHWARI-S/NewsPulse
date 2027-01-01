package com.pycompany.newspulse

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.pycompany.newspulse.network.NewsLoader

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Login pannama ulla vara mudiyadhu
        if (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser == null) {
            openLogin()
            return
        }
        setContentView(R.layout.activity_main)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setupSearch()
        setupNavigation()
        showAllNews(false)
        NewsLoader.start(this)
    }

    private fun setupSearch() {
        val searchBar = findViewById<EditText>(R.id.searchBar)

        searchBar.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val query = searchBar.text.toString().trim()
                if (query.isEmpty()) {
                    Toast.makeText(this, "Type something to search", Toast.LENGTH_SHORT).show()
                } else {
                    hideKeyboard(searchBar)
                    NewsLoader.search(this, query)
                }
                true
            } else {
                false
            }
        }
    }

    private fun setupNavigation() {
        findViewById<View>(R.id.aiAssistantButton).setOnClickListener { openAIChat() }

        // Order: 0 Home, 1 Explore, 2 Saved, 3 AI Chat, 4 Profile
        val bottomNav = findViewById<LinearLayout>(R.id.bottomNav)

        bottomNav.getChildAt(0).setOnClickListener {
            val searchBar = findViewById<EditText>(R.id.searchBar)
            searchBar.text.clear()
            hideKeyboard(searchBar)
            findViewById<ScrollView>(R.id.newsScroll).smoothScrollTo(0, 0)
            showAllNews(false)
            NewsLoader.loadHome(this)
        }
        bottomNav.getChildAt(2).setOnClickListener {
            hideKeyboard(findViewById(R.id.searchBar))
            findViewById<ScrollView>(R.id.newsScroll).smoothScrollTo(0, 0)
            showAllNews(false)
            NewsLoader.showSaved(this)
        }
        greetingView().text = "Hello, ${userName()} \uD83D\uDC4B"
        bottomNav.getChildAt(1).setOnClickListener { openExplore() }
        bottomNav.getChildAt(4).setOnClickListener { openProfile() }
        bottomNav.getChildAt(3).setOnClickListener { openAIChat() }
    }

    // See All: news list mattum full screen-la kaattum
    private fun showAllNews(showAll: Boolean) {
        val container = findViewById<LinearLayout>(R.id.trendingNewsContainer)
        val content = container.parent as LinearLayout
        val headingIndex = content.indexOfChild(container) - 1

        for (i in 0 until headingIndex) {
            content.getChildAt(i).visibility = if (showAll) View.GONE else View.VISIBLE
        }

        val heading = content.getChildAt(headingIndex) as LinearLayout
        val link = heading.getChildAt(1) as android.widget.TextView
        link.text = if (showAll) "\u2190 Back" else "See All \u2192"
        link.setPadding(40, 30, 0, 30)
        link.setOnClickListener { showAllNews(!showAll) }

        findViewById<ScrollView>(R.id.newsScroll).scrollTo(0, 0)
    }

    private fun prefs() = getSharedPreferences("profile", MODE_PRIVATE)

    private fun user() = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser

    private fun nameKey() = "name_" + user()?.uid

    private fun userName(): String =
        prefs().getString(nameKey(), null)
            ?: user()?.displayName?.takeIf { it.isNotBlank() }
            ?: "Reader"

    private fun openLogin() {
        val intent = Intent(this, LoginActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }

    private fun logout() {
        com.google.firebase.auth.FirebaseAuth.getInstance().signOut()
        openLogin()
    }

    private fun greetingView(): android.widget.TextView {
        val scroll = findViewById<ScrollView>(R.id.newsScroll)
        val content = scroll.getChildAt(0) as LinearLayout
        return content.getChildAt(1) as android.widget.TextView
    }

    private fun openExplore() {
        val names = arrayOf(
            "World", "India", "Technology", "Business",
            "Sports", "Science", "Health", "Entertainment"
        )
        val topics = arrayOf(
            "world", "nation", "technology", "business",
            "sports", "science", "health", "entertainment"
        )
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Explore topics")
            .setItems(names) { _, index ->
                showAllNews(false)
                findViewById<ScrollView>(R.id.newsScroll).scrollTo(0, 0)
                NewsLoader.loadTopic(this, topics[index])
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun openProfile() {
        val savedCount = com.pycompany.newspulse.network.SavedNews.all(this).size
        val nameInput = EditText(this)
        nameInput.setText(userName())
        nameInput.hint = "Your name"
        nameInput.maxLines = 1

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Profile")
            .setMessage(
                "${user()?.email ?: ""}\n\n" +
                "Saved news: $savedCount\n\n" +
                    "NEWS PULSE\nCreated by Pugazhenthi R and Yuvarajeshwari S\n\n" +
                    "Your name:"
            )
            .setView(nameInput)
            .setNeutralButton("Logout") { _, _ -> logout() }
            .setPositiveButton("Save") { _, _ ->
                val name = nameInput.text.toString().trim()
                if (name.isNotEmpty()) {
                    prefs().edit().putString(nameKey(), name).apply()
                    greetingView().text = "Hello, $name \uD83D\uDC4B"
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun openAIChat() {
        startActivity(Intent(this, AIAssistantActivity::class.java))
    }

    private fun hideKeyboard(view: View) {
        val manager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        manager.hideSoftInputFromWindow(view.windowToken, 0)
        view.clearFocus()
    }
}