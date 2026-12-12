package com.barlog.android.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.barlog.android.barLog
import com.barlog.android.ui.ScreenColumn
import com.barlog.android.ui.components.BarCard
import com.barlog.android.ui.components.ErrorText
import com.barlog.android.ui.components.FieldLabel
import com.barlog.android.ui.components.LabeledField
import com.barlog.android.ui.components.PageTitle
import com.barlog.android.ui.components.PrimaryButton
import com.barlog.android.ui.components.SecondaryButton
import com.barlog.android.ui.components.Segmented
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.userMessage
import kotlinx.coroutines.launch

/** Profile.jsx: identity, display name, weight units, set/change password, sign out. */
@Composable
fun ProfileScreen(onJournal: () -> Unit) {
    val app = LocalContext.current.barLog
    val user by app.session.user.collectAsStateWithLifecycle()
    val unit by app.session.unit.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val u = user ?: return

    var displayName by remember(u.userId) { mutableStateOf(u.displayName) }
    var profileMsg by remember { mutableStateOf("") }
    var profileErr by remember { mutableStateOf("") }
    var savingProfile by remember { mutableStateOf(false) }
    var unitErr by remember { mutableStateOf("") }

    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var pwMsg by remember { mutableStateOf("") }
    var pwErr by remember { mutableStateOf("") }
    var savingPw by remember { mutableStateOf(false) }

    val initials = (u.displayName.ifBlank { u.email }.ifBlank { "?" })
        .split(" ").filter { it.isNotEmpty() }.map { it.first() }.joinToString("").take(2).uppercase()

    ScreenColumn {
        PageTitle("Profile")
        BarCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).background(BarLogColors.AccentSoft, CircleShape), contentAlignment = Alignment.Center) {
                    Text(initials, color = BarLogColors.AccentInk, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
                Column(Modifier.padding(start = 12.dp)) {
                    Text(u.displayName, fontWeight = FontWeight.SemiBold)
                    Text(u.email, color = BarLogColors.Muted, fontSize = 14.sp)
                }
            }
            LabeledField("Display name", displayName, { displayName = it.take(100) }, enabled = !savingProfile)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryButton(if (savingProfile) "Saving…" else "Save profile", {
                    profileMsg = ""; profileErr = ""
                    if (displayName.isBlank()) { profileErr = "Display name cannot be empty."; return@PrimaryButton }
                    savingProfile = true
                    scope.launch {
                        try { app.api.updateMe(displayName.trim()); profileMsg = "Profile updated." }
                        catch (e: Exception) { profileErr = e.userMessage("Could not update profile.") }
                        finally { savingProfile = false }
                    }
                }, enabled = !savingProfile)
                if (profileMsg.isNotEmpty()) Text(profileMsg, color = BarLogColors.AccentInk, fontSize = 14.sp)
            }
            if (profileErr.isNotEmpty()) ErrorText(profileErr)

            FieldLabel("Weight units")
            Segmented(listOf("KG" to "kg", "LB" to "lb"), unit, Modifier.width(160.dp)) { picked ->
                if (picked == unit) return@Segmented
                unitErr = ""
                val previous = unit
                app.session.setUnit(picked)   // show it straight away, then save it to the account
                scope.launch {
                    try { app.api.updatePreferences(picked) }
                    catch (e: Exception) { app.session.setUnit(previous); unitErr = e.userMessage("Could not save your units.") }
                }
            }
            if (unitErr.isNotEmpty()) ErrorText(unitErr)
        }

        BarCard {
            Text(if (u.hasPassword) "Change password" else "Set password", style = MaterialTheme.typography.titleLarge)
            Text(
                if (u.hasPassword) "Update the password used to sign in with your email."
                else "Add a password so you can also sign in with your email and password.",
                color = BarLogColors.Muted, fontSize = 14.sp
            )
            if (u.hasPassword) LabeledField("Current password", current, { current = it }, password = true, enabled = !savingPw)
            LabeledField("New password", next, { next = it }, password = true, enabled = !savingPw)
            LabeledField("Confirm new password", confirm, { confirm = it }, password = true, enabled = !savingPw)
            if (pwErr.isNotEmpty()) ErrorText(pwErr)
            if (pwMsg.isNotEmpty()) Text(pwMsg, color = BarLogColors.AccentInk, fontSize = 14.sp)
            PrimaryButton(if (savingPw) "Saving…" else if (u.hasPassword) "Update password" else "Set password", {
                pwMsg = ""; pwErr = ""
                when {
                    u.hasPassword && current.isEmpty() -> pwErr = "Please enter your current password."
                    next.length < 6 -> pwErr = "New password must be at least 6 characters."
                    next != confirm -> pwErr = "New passwords do not match."
                    else -> {
                        savingPw = true
                        val had = u.hasPassword
                        scope.launch {
                            try {
                                app.api.changePassword(if (had) current else null, next)
                                current = ""; next = ""; confirm = ""
                                pwMsg = if (had) "Password updated." else "Password set. You can now sign in with email and password."
                            } catch (e: Exception) {
                                pwErr = e.userMessage("Could not update password.")
                            } finally { savingPw = false }
                        }
                    }
                }
            }, enabled = !savingPw)
        }

        SecondaryButton("Open journal", onJournal, modifier = Modifier.fillMaxWidth())
        SecondaryButton("Sign out", { scope.launch { app.api.logout() } }, modifier = Modifier.fillMaxWidth())
    }
}
