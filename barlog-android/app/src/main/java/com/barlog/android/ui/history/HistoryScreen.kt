package com.barlog.android.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import com.barlog.android.ui.journal.moodOf
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.barlog.android.data.WorkoutSession
import com.barlog.android.ui.RefreshableScreen
import com.barlog.android.ui.components.BarCard
import com.barlog.android.ui.components.ConfirmDialog
import com.barlog.android.ui.components.Divider
import com.barlog.android.ui.components.EmptyState
import com.barlog.android.ui.components.ErrorText
import com.barlog.android.ui.components.LabeledField
import com.barlog.android.ui.components.PageTitle
import com.barlog.android.ui.components.Pill
import com.barlog.android.ui.components.PrimaryButton
import com.barlog.android.ui.components.SecondaryButton
import com.barlog.android.ui.entryLabel
import com.barlog.android.ui.fmtDate
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.userMessage
import kotlinx.coroutines.launch

/** History.jsx: paged sessions with search, notes editing and delete. */
@Composable
fun HistoryScreen(onOpenSet: (String) -> Unit, onOpenJournal: (String) -> Unit) {
    val app = LocalContext.current.barLog
    val unit by app.session.unit.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var sessions by remember { mutableStateOf<List<WorkoutSession>?>(null) }
    var page by remember { mutableStateOf(0) }
    var hasNext by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var refreshing by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pair<String, String>?>(null) }   // session id to draft notes
    var savingNotes by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<WorkoutSession?>(null) }

    suspend fun load(p: Int) {
        try {
            val res = app.api.getSessions(p)
            sessions = if (p == 0) res.items else sessions.orEmpty() + res.items
            page = res.page; hasNext = res.hasNext
            error = ""
        } catch (e: Exception) {
            if (sessions == null) sessions = emptyList()
            error = e.userMessage("Could not load history.")
        }
    }
    LaunchedEffect(Unit) { load(0) }

    val t = query.trim().lowercase()
    val shown = sessions.orEmpty().filter { s ->
        t.isEmpty() || s.notes.orEmpty().lowercase().contains(t) ||
            fmtDate(s.date, "MMMM d").lowercase().contains(t) ||
            s.sets.any { it.exerciseName.lowercase().contains(t) || it.progression.orEmpty().lowercase().contains(t) }
    }

    RefreshableScreen(refreshing, onRefresh = { scope.launch { refreshing = true; load(0); refreshing = false } }) {
        PageTitle("History", "Every session and set you have logged.")
        LabeledField("Search", query, { query = it }, placeholder = "Search exercise or note")
        if (error.isNotEmpty()) ErrorText(error)

        when {
            sessions == null -> Text("Loading…", color = BarLogColors.Muted)
            shown.isEmpty() -> BarCard {
                EmptyState("Nothing found", if (query.isNotBlank()) "Try a different search." else "Log a workout and it will appear here.")
            }
            else -> shown.forEach { s ->
                BarCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(fmtDate(s.date, "EEEE, MMMM d"), style = MaterialTheme.typography.titleMedium)
                            Text("${s.sets.size} sets" + if (s.endedAt == null) " · in progress" else "",
                                color = BarLogColors.Muted, fontSize = 14.sp)
                        }
                        IconButton(onClick = { editing = s.id to s.notes.orEmpty() }) {
                            Icon(Icons.Outlined.Edit, "Edit session notes", tint = BarLogColors.Muted)
                        }
                        IconButton(onClick = { deleting = s }) {
                            Icon(Icons.Outlined.Delete, "Delete session", tint = BarLogColors.Muted)
                        }
                    }
                    val draft = editing
                    if (draft?.first == s.id) {
                        LabeledField("Session notes", draft.second, { editing = s.id to it.take(1000) },
                            placeholder = "Upper body day, park bars", singleLine = false)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(if (savingNotes) "Saving…" else "Save notes", {
                                savingNotes = true
                                scope.launch {
                                    try {
                                        val updated = app.api.updateSessionNotes(s.id, draft.second.trim())
                                        sessions = sessions?.map { if (it.id == s.id) it.copy(notes = updated.notes) else it }
                                        editing = null
                                    } catch (e: Exception) {
                                        error = e.userMessage("Could not save the notes.")
                                    } finally { savingNotes = false }
                                }
                            }, enabled = !savingNotes)
                            SecondaryButton("Cancel", { editing = null }, enabled = !savingNotes)
                        }
                    } else if (!s.notes.isNullOrBlank()) {
                        Text(s.notes, color = BarLogColors.Muted, fontSize = 14.sp)
                    }
                    if (s.endedAt != null) {
                        val m = moodOf(s.mood)
                        Row(Modifier.clickable { onOpenJournal(s.id) }, verticalAlignment = Alignment.CenterVertically) {
                            if (m != null) Box(Modifier.size(10.dp).background(m.color, CircleShape))
                            Text(
                                if (m != null) "  Felt ${m.word.lowercase()} · read journal" else "How did this session feel? Write in your journal",
                                color = BarLogColors.AccentInk, fontSize = 14.sp
                            )
                        }
                    }
                    s.sets.forEachIndexed { i, x ->
                        if (i > 0) Divider()
                        Row(Modifier.clickable { onOpenSet(x.id) }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(x.exerciseName, fontWeight = FontWeight.SemiBold)
                                Text(entryLabel(x, unit) + (x.notes?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                    color = BarLogColors.Muted, fontSize = 14.sp)
                            }
                            if (x.video != null) Pill("Video", "neutral")
                        }
                    }
                }
            }
        }

        if (hasNext && query.isBlank()) {
            SecondaryButton(if (loadingMore) "Loading…" else "Load more", {
                loadingMore = true
                scope.launch { load(page + 1); loadingMore = false }
            }, enabled = !loadingMore, modifier = Modifier.fillMaxWidth())
        }

        deleting?.let { s ->
            ConfirmDialog("Delete this session?", "The whole session and all of its sets will be deleted. This cannot be undone.", "Delete", {
                scope.launch {
                    try {
                        app.api.deleteSession(s.id)
                        sessions = sessions?.filterNot { it.id == s.id }
                    } catch (e: Exception) {
                        error = e.userMessage("Could not delete the session.")
                    }
                }
            }) { deleting = null }
        }
    }
}
