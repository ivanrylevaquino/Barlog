package com.barlog.android.ui.journal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barlog.android.barLog
import com.barlog.android.data.JournalDto
import com.barlog.android.data.JournalRecap
import com.barlog.android.data.JournalRequest
import com.barlog.android.data.WorkoutSession
import com.barlog.android.ui.ScreenColumn
import com.barlog.android.ui.components.BarCard
import com.barlog.android.ui.components.Chip
import com.barlog.android.ui.components.ConfirmDialog
import com.barlog.android.ui.components.EmptyState
import com.barlog.android.ui.components.ErrorText
import com.barlog.android.ui.components.FieldLabel
import com.barlog.android.ui.components.LabeledField
import com.barlog.android.ui.components.LoadingBox
import com.barlog.android.ui.components.PageTitle
import com.barlog.android.ui.components.PrimaryButton
import com.barlog.android.ui.components.SecondaryButton
import com.barlog.android.ui.fmtDate
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.userMessage
import kotlinx.coroutines.launch

/** Port of barlog-web/src/journal.js. */
data class Mood(val value: String, val word: String, val line: String, val color: Color)

val MOODS = listOf(
    Mood("DRAINED", "Drained", "Running on empty", Color(0xFFA05555)),
    Mood("TIRED", "Tired", "Worn out, but here", Color(0xFFB0853A)),
    Mood("OKAY", "Okay", "Got it done", Color(0xFF8FA9BD)),
    Mood("GOOD", "Good", "Felt solid", Color(0xFF5B8A78)),
    Mood("GREAT", "Great", "On fire today", Color(0xFF3F6B59))
)
fun moodOf(v: String?) = MOODS.firstOrNull { it.value == v }

private val TAGS = listOf("STRONG" to "strong", "PUMPED" to "pumped", "FOCUSED" to "focused", "PROUD" to "proud",
    "LIGHT" to "light", "SORE" to "sore", "TIGHT" to "tight", "HEAVY" to "heavy", "DISTRACTED" to "distracted",
    "FRUSTRATED" to "frustrated", "PAIN" to "in pain")
private fun tagLabel(v: String) = TAGS.firstOrNull { it.first == v }?.second ?: v.lowercase()
private const val MAX_TAGS = 6
private val ENERGY = listOf("Empty tank", "Low", "Some left", "Plenty left", "Could go again")

private val PROMPTS = mapOf(
    "high" to listOf("What clicked today?", "Which set are you proudest of, and why?",
        "What do you want to carry into the next session?", "Did anything feel easier than last time?"),
    "mid" to listOf("What would make next time a little better?", "Was there a moment you almost stopped? What kept you going?",
        "How did your form feel on the last set?", "What is one small thing to work on next session?"),
    "low" to listOf("What made today hard?", "Did sleep, food or stress play a part today?",
        "What is one thing you still did well?", "What does your body need before the next session?")
)
private fun promptsFor(mood: String?) = when (mood) {
    "GREAT", "GOOD" -> PROMPTS.getValue("high")
    "DRAINED", "TIRED" -> PROMPTS.getValue("low")
    else -> PROMPTS.getValue("mid")
}

private fun journalDate(iso: String?) = fmtDate(iso, "EEEE, d MMMM yyyy")
private fun recapLine(r: JournalRecap?): String {
    if (r == null) return ""
    val ex = r.exercises.joinToString(", ")
    return "$ex${if (ex.isNotEmpty()) " · " else ""}${r.sets} ${if (r.sets == 1) "set" else "sets"} · ${r.reps} reps"
}

@Composable
private fun MoodDot(color: Color) = Box(Modifier.size(10.dp).background(color, CircleShape))

/** Journal.jsx: entries grouped by month. */
@Composable
fun JournalListScreen(onOpen: (String) -> Unit, onBack: () -> Unit) {
    val app = LocalContext.current.barLog
    var entries by remember { mutableStateOf<List<JournalDto>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        try { entries = app.api.listJournal() } catch (e: Exception) { entries = emptyList(); error = e.userMessage("Could not open your journal.") }
    }
    ScreenColumn {
        TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) { Text("Back", color = BarLogColors.AccentInk) }
        PageTitle("Journal", "How each session felt, in your own words.")
        if (error.isNotEmpty()) ErrorText(error)
        val list = entries
        when {
            list == null -> Text("Opening your journal…", color = BarLogColors.Muted)
            list.isEmpty() -> BarCard { EmptyState("Your journal is empty", "Finish a workout and write a few lines about how it felt.") }
            else -> list.groupBy { fmtDate(it.sessionDate, "MMMM yyyy") }.forEach { (month, items) ->
                Text(month, style = MaterialTheme.typography.titleMedium, color = BarLogColors.Muted)
                items.forEach { e ->
                    val m = moodOf(e.mood)
                    Column(Modifier.clickable { onOpen(e.sessionId) }) {
                        BarCard(padding = 18.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(journalDate(e.sessionDate), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                m?.let { MoodDot(it.color); Text("  ${it.word}", fontSize = 14.sp) }
                            }
                            Text(recapLine(e.recap), color = BarLogColors.Muted, fontSize = 13.sp)
                            Text(e.body?.takeIf { it.isNotBlank() } ?: "No words this time.",
                                color = if (e.body.isNullOrBlank()) BarLogColors.Muted else BarLogColors.Ink, maxLines = 3)
                            if (e.tags.isNotEmpty()) Text(e.tags.joinToString(" · ") { tagLabel(it) }, color = BarLogColors.Muted, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

/** JournalEntry.jsx: write, read, edit or tear out the entry for one finished session. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JournalEntryScreen(sessionId: String, isNew: Boolean, onDone: () -> Unit, onWorkout: () -> Unit) {
    val app = LocalContext.current.barLog
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<WorkoutSession?>(null) }
    var entry by remember { mutableStateOf<JournalDto?>(null) }
    var editing by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf("") }
    var mood by remember { mutableStateOf<String?>(null) }
    var energy by remember { mutableStateOf<Int?>(null) }
    var tags by remember { mutableStateOf<List<String>>(emptyList()) }
    var body by remember { mutableStateOf("") }
    var promptIx by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var confirmTear by remember { mutableStateOf(false) }

    fun fill(e: JournalDto) { mood = e.mood; energy = e.energy; tags = e.tags; body = e.body.orEmpty() }

    LaunchedEffect(sessionId) {
        try {
            session = app.api.getSession(sessionId)
            val e = app.api.getJournal(sessionId)
            entry = e; editing = e == null
            e?.let(::fill)
        } catch (ex: Exception) {
            loadError = ex.userMessage("We could not open this journal page.")
        }
    }

    val s = session
    if (s == null) {
        if (loadError.isNotEmpty()) ScreenColumn { ErrorText(loadError); SecondaryButton("Back", onDone) } else LoadingBox()
        return
    }

    ScreenColumn {
        TextButton(onClick = onDone, contentPadding = PaddingValues(0.dp)) {
            Text(if (isNew) "Skip for now" else "Back", color = BarLogColors.AccentInk)
        }
        Text(journalDate(s.date), style = MaterialTheme.typography.headlineLarge.copy(fontSize = 24.sp))
        val recap = JournalRecap(s.sets.map { it.exerciseName }.distinct(), s.sets.size, s.sets.sumOf { it.reps })
        Text("${fmtDate(s.date, "h:mm a")} · ${recapLine(recap)}", color = BarLogColors.Muted, fontSize = 14.sp)

        if (s.endedAt == null) {
            BarCard {
                Text("This workout is still going. Finish it first, then come back and write about how it went.")
                SecondaryButton("Back to workout", onWorkout)
            }
            return@ScreenColumn
        }

        val e = entry
        if (!editing && e != null) {
            BarCard {
                moodOf(e.mood)?.let { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) { MoodDot(m.color); Text("  Felt ${m.word.lowercase()}", fontWeight = FontWeight.SemiBold) }
                }
                e.energy?.let { Text("Energy: ${ENERGY.getOrNull(it - 1) ?: it}", color = BarLogColors.Muted, fontSize = 14.sp) }
                if (e.tags.isNotEmpty()) Text(e.tags.joinToString(" · ") { tagLabel(it) }, color = BarLogColors.Muted, fontSize = 14.sp)
                Text(e.body?.takeIf { it.isNotBlank() } ?: "No words this time.", color = if (e.body.isNullOrBlank()) BarLogColors.Muted else BarLogColors.Ink)
                if (error.isNotEmpty()) ErrorText(error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Edit", { fill(e); editing = true })
                    SecondaryButton("Tear out", { confirmTear = true })
                }
            }
        } else {
            BarCard {
                if (isNew) Text("Nice work. Before you close this, take a minute for yourself.", fontWeight = FontWeight.SemiBold)
                FieldLabel("How do you feel after this session?")
                MOODS.forEach { m ->
                    val on = mood == m.value
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier.fillMaxWidth().clip(shape)
                            .background(if (on) BarLogColors.AccentSoft else BarLogColors.Surface)
                            .border(1.dp, if (on) m.color else BarLogColors.Line, shape)
                            .clickable { mood = m.value; promptIx = 0; error = "" }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MoodDot(m.color)
                        Text("  ${m.word}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(m.line, color = BarLogColors.Muted, fontSize = 13.sp)
                    }
                }
                FieldLabel("Energy left (optional)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ENERGY.forEachIndexed { i, label -> Chip(label, energy == i + 1) { energy = if (energy == i + 1) null else i + 1 } }
                }
                FieldLabel("A few words (up to $MAX_TAGS)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TAGS.forEach { (v, label) ->
                        Chip(label, v in tags) {
                            error = ""
                            tags = when {
                                v in tags -> tags - v
                                tags.size >= MAX_TAGS -> { error = "Pick up to $MAX_TAGS words."; tags }
                                else -> tags + v
                            }
                        }
                    }
                }
                val prompts = promptsFor(mood)
                LabeledField(prompts[promptIx % prompts.size], body, { body = it.take(5000) }, singleLine = false, placeholder = "Write as much or as little as you like")
                TextButton(onClick = { promptIx++ }, contentPadding = PaddingValues(0.dp)) { Text("Another question", color = BarLogColors.AccentInk) }
                if (error.isNotEmpty()) ErrorText(error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(if (saving) "Saving…" else "Save entry", {
                        val m = mood
                        if (m == null) { error = "Pick how you feel first."; return@PrimaryButton }
                        saving = true; error = ""
                        scope.launch {
                            try {
                                entry = app.api.saveJournal(sessionId, JournalRequest(m, energy, tags, body))
                                editing = false
                            } catch (ex: Exception) { error = ex.userMessage("Could not save your entry. Try again.") }
                            finally { saving = false }
                        }
                    }, enabled = !saving)
                    if (e != null) SecondaryButton("Cancel", { editing = false; error = "" }, enabled = !saving)
                }
            }
        }

        if (confirmTear) ConfirmDialog("Tear out this page?", "Your journal entry will be deleted. This cannot be undone.", "Tear out", {
            scope.launch {
                try { app.api.deleteJournal(sessionId); onDone() } catch (ex: Exception) { error = ex.userMessage("Could not delete this entry.") }
            }
        }) { confirmTear = false }
    }
}
