package com.barlog.android.ui.login

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barlog.android.barLog
import com.barlog.android.data.ApiException
import com.barlog.android.data.SignInCancelled
import com.barlog.android.data.requestGoogleIdToken
import com.barlog.android.ui.components.BarLogLogo
import com.barlog.android.ui.components.ErrorText
import com.barlog.android.ui.components.LabeledField
import com.barlog.android.ui.components.PrimaryButton
import com.barlog.android.ui.components.SecondaryButton
import com.barlog.android.ui.theme.BarLogColors
import kotlinx.coroutines.launch

/** Same wording as barlog-web Login.jsx: tell "server is down" apart from "credentials rejected". */
private fun loginError(e: Throwable, rejected: String): String = when {
    e !is ApiException -> rejected
    e.statusCode == 0 -> e.message ?: "Cannot reach the BarLog server. Check your connection and try again."
    e.statusCode >= 500 -> "The server had a problem signing you in. Try again in a moment."
    else -> rejected
}

@Composable
fun LoginScreen() {
    val context = LocalContext.current
    val app = context.barLog
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    var busy by rememberSaveable { mutableStateOf(false) }

    fun signInWithPassword() {
        if (email.isBlank() || password.isEmpty()) {
            error = "Please enter your email and password."
            return
        }
        busy = true; error = ""
        scope.launch {
            try {
                app.api.login(email.trim(), password)
            } catch (e: Exception) {
                error = loginError(e, "Invalid email or password.")
            } finally {
                busy = false
            }
        }
    }

    fun signInWithGoogle() {
        val activity = context as? Activity ?: return
        busy = true; error = ""
        scope.launch {
            try {
                val idToken = requestGoogleIdToken(activity)
                app.api.googleSignIn(idToken)
            } catch (_: SignInCancelled) {
                // the user closed the sheet; nothing to report
            } catch (e: ApiException) {
                error = if (e.statusCode == 0 && e.message?.startsWith("Cannot reach") != true) {
                    e.message.orEmpty()   // a Credential Manager problem, already worded for the user
                } else {
                    loginError(e, "Invalid or expired Google sign-in. Please try again.")
                }
            } catch (e: Exception) {
                error = "Google sign-in failed. Please try again."
            } finally {
                busy = false
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(BarLogColors.Bg)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            BarLogLogo(56.dp)
            Text("BarLog", style = MaterialTheme.typography.headlineLarge)
            Text(
                "Log your sets, film them, and see how your form changes over time.",
                color = BarLogColors.Muted,
                textAlign = TextAlign.Center
            )

            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LabeledField(
                    "Email", email, { email = it },
                    placeholder = "you@example.com",
                    enabled = !busy,
                    keyboardType = KeyboardType.Email
                )
                LabeledField(
                    "Password", password, { password = it },
                    placeholder = "••••••••",
                    enabled = !busy,
                    password = true
                )
                PrimaryButton(
                    if (busy) "Signing in…" else "Sign in",
                    ::signInWithPassword,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(1.dp).background(BarLogColors.Line))
                Text("or", color = BarLogColors.Muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 12.dp))
                Box(Modifier.weight(1f).height(1.dp).background(BarLogColors.Line))
            }

            SecondaryButton(
                "Sign in with Google",
                ::signInWithGoogle,
                enabled = !busy,
                shape = RoundedCornerShape(999.dp),
                leading = { Text("G", fontWeight = FontWeight.Bold, color = BarLogColors.Accent, fontSize = 18.sp) }
            )

            if (error.isNotEmpty()) ErrorText(error, Modifier.fillMaxWidth())
        }
    }
}
