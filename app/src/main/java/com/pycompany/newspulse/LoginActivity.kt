package com.pycompany.newspulse

import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import android.util.Log
import android.util.Patterns
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest

class LoginActivity : AppCompatActivity() {

    private val auth = FirebaseAuth.getInstance()
    private var creatingAccount = false

    private lateinit var heading: TextView
    private lateinit var nameInput: EditText
    private lateinit var emailInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var messageText: TextView
    private lateinit var mainButton: TextView
    private lateinit var googleButton: TextView
    private lateinit var forgotButton: TextView
    private lateinit var switchButton: TextView
    private lateinit var progress: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Already login panniyirundha nera Home
        if (auth.currentUser?.isEmailVerified == true) {
            openHome()
            return
        }

        setContentView(R.layout.activity_login)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.loginRoot)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        heading = findViewById(R.id.loginHeading)
        nameInput = findViewById(R.id.nameInput)
        emailInput = findViewById(R.id.emailInput)
        passwordInput = findViewById(R.id.passwordInput)
        messageText = findViewById(R.id.loginMessage)
        mainButton = findViewById(R.id.loginButton)
        googleButton = findViewById(R.id.googleButton)
        forgotButton = findViewById(R.id.forgotButton)
        switchButton = findViewById(R.id.switchButton)
        progress = findViewById(R.id.loginProgress)

        mainButton.setOnClickListener { submit() }
        googleButton.setOnClickListener { loginWithGoogle() }
        forgotButton.setOnClickListener { resetPassword() }
        switchButton.setOnClickListener {
            creatingAccount = !creatingAccount
            showMode()
        }
        passwordInput.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) submit()
            false
        }
        showMode()
    }

    private fun showMode() {
        heading.text = if (creatingAccount) "Create account" else "Welcome back"
        mainButton.text = if (creatingAccount) "Create account" else "Login"
        switchButton.text =
            if (creatingAccount) "Already have an account? Login"
            else "New here? Create account"
        nameInput.visibility = if (creatingAccount) View.VISIBLE else View.GONE
        forgotButton.visibility = if (creatingAccount) View.GONE else View.VISIBLE
        showMessage("")
    }

    private fun submit() {
        if (!mainButton.isEnabled) return
        val name = nameInput.text.toString().trim()
        val password = passwordInput.text.toString()
        val email = validEmail() ?: return

        when {
            creatingAccount && name.isEmpty() -> showMessage("Enter your name")
            password.isEmpty() -> showMessage("Enter your password")
            creatingAccount && password.length < 8 ->
                showMessage("Password needs at least 8 characters")
            creatingAccount -> createAccount(name, email, password)
            else -> login(email, password)
        }
    }

    private fun validEmail(): String? {
        val email = emailInput.text.toString().trim()
        if (Patterns.EMAIL_ADDRESS.matcher(email).matches()) return email
        showMessage("Enter a valid email")
        return null
    }

    // ---------- Email login ----------

    private fun login(email: String, password: String) {
        setBusy(true)
        auth.signInWithEmailAndPassword(email, password)
            .addOnSuccessListener { result ->
                val user = result.user
                if (user == null || user.isEmailVerified) {
                    openHome()
                } else {
                    user.sendEmailVerification().addOnCompleteListener {
                        auth.signOut()
                        setBusy(false)
                        showMessage(
                            "Verify your email first. Open the link sent to $email, " +
                                "then login. Check Spam too.",
                            true
                        )
                    }
                }
            }
            .addOnFailureListener { showError(it) }
    }

    private fun createAccount(name: String, email: String, password: String) {
        setBusy(true)
        auth.createUserWithEmailAndPassword(email, password)
            .addOnSuccessListener { result ->
                val user = result.user ?: return@addOnSuccessListener
                val profile = UserProfileChangeRequest.Builder().setDisplayName(name).build()
                user.updateProfile(profile).addOnCompleteListener {
                    user.sendEmailVerification().addOnCompleteListener { mail ->
                        auth.signOut()
                        setBusy(false)
                        creatingAccount = false
                        passwordInput.text.clear()
                        showMode()
                        if (mail.isSuccessful) {
                            showMessage(
                                "Account created. Open the link sent to $email, " +
                                    "then login. Check Spam too.",
                                true
                            )
                        } else {
                            showMessage("Account created. Login to get the verification mail.")
                        }
                    }
                }
            }
            .addOnFailureListener { showError(it) }
    }

    private fun resetPassword() {
        val email = validEmail() ?: return
        setBusy(true)
        auth.sendPasswordResetEmail(email).addOnCompleteListener { task ->
            val error = task.exception
            if (error != null && error !is FirebaseAuthInvalidUserException) {
                showError(error)
            } else {
                setBusy(false)
                showMessage("If $email has an account, a reset link is on its way.", true)
            }
        }
    }

    // ---------- Google login ----------

    private fun loginWithGoogle() {
        setBusy(true)
        val option = GetSignInWithGoogleOption.Builder(
            getString(R.string.default_web_client_id)
        ).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()

        CredentialManager.create(this).getCredentialAsync(
            this,
            request,
            CancellationSignal(),
            ContextCompat.getMainExecutor(this),
            object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                override fun onResult(result: GetCredentialResponse) = onGoogleResult(result)

                override fun onError(e: GetCredentialException) {
                    Log.e("Login", "Google login failed", e)
                    setBusy(false)
                    showMessage(
                        when (e) {
                            is GetCredentialCancellationException -> "Google login cancelled"
                            is NoCredentialException ->
                                "Add a Google account in phone Settings, then try again"
                            else -> "Google login failed: ${e.message}"
                        }
                    )
                }
            }
        )
    }

    private fun onGoogleResult(result: GetCredentialResponse) {
        val credential = result.credential
        if (credential !is CustomCredential ||
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            setBusy(false)
            showMessage("Google login failed. Try again.")
            return
        }
        val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
        auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null))
            .addOnSuccessListener { openHome() }
            .addOnFailureListener { showError(it) }
    }

    // ---------- Screen ----------

    private fun openHome() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun setBusy(busy: Boolean) {
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        listOf<View>(mainButton, googleButton, forgotButton, switchButton).forEach {
            it.isEnabled = !busy
            it.alpha = if (busy) 0.5f else 1f
        }
        if (busy) showMessage("")
    }

    private fun showMessage(message: String, good: Boolean = false) {
        messageText.text = message
        messageText.visibility = if (message.isEmpty()) View.GONE else View.VISIBLE
        messageText.setTextColor(
            if (good) getColor(R.color.electric_cyan) else 0xFFFF8A9B.toInt()
        )
    }

    private fun showError(error: Exception) {
        Log.e("Login", "Login failed", error)
        setBusy(false)
        showMessage(
            when (error) {
                is FirebaseAuthWeakPasswordException -> "Choose a stronger password"
                is FirebaseAuthUserCollisionException ->
                    "This email already has an account. Login instead."
                is FirebaseAuthInvalidCredentialsException,
                is FirebaseAuthInvalidUserException -> "Wrong email or password"
                is FirebaseNetworkException -> "No internet connection"
                is FirebaseTooManyRequestsException -> "Too many tries. Wait a few minutes."
                else -> error.message ?: "Something went wrong"
            }
        )
    }
}