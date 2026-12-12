package com.barlog.android.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.barlog.android.barLog
import com.barlog.android.data.ExerciseDto
import com.barlog.android.data.SetRequest
import com.barlog.android.data.WorkoutSession
import com.barlog.android.data.WorkoutSet
import com.barlog.android.ui.RefreshableScreen
import com.barlog.android.ui.components.BarCard
import com.barlog.android.ui.components.ChipGroup
import com.barlog.android.ui.components.ConfirmDialog
import com.barlog.android.ui.components.Divider
import com.barlog.android.ui.components.ErrorText
import com.barlog.android.ui.components.FieldLabel
import com.barlog.android.ui.components.LabeledField
import com.barlog.android.ui.components.LoadingBox
import com.barlog.android.ui.components.NumberBox
import com.barlog.android.ui.components.PageTitle
import com.barlog.android.ui.components.PrimaryButton
import com.barlog.android.ui.components.SecondaryButton
import com.barlog.android.ui.components.StatusPill
import com.barlog.android.ui.components.Stepper
import com.barlog.android.ui.entryLabel
import com.barlog.android.ui.fmtLong
import com.barlog.android.ui.progressionsFor
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.toKg
import com.barlog.android.ui.unitLabel
import com.barlog.android.ui.userMessage
import kotlinx.coroutines.launch

/** Sets plus reps (or seconds) per set, as in PerSetInputs.jsx. */
private data class Work(val sets: Int, val same: Boolean, val values: List<Int>)

private fun defaultWork(hold: Boolean) = Work(3, true, List(3) { if (hold) 30 else 8 })

private fun resize(values: List<Int>, n: Int, fill: Int): List<Int> =
    List(n) { i -> values.getOrNull(i) ?: values.lastOrNull() ?: fill }

private fun checkWork(w: Work, hold: Boolean): String {
    val max = if (hold) 3600 else 500
    return if (w.values.any { it < 1 || it > max }) {
        if (hold) "Each set needs a hold between 1 and 3600 seconds." else "Each set needs a whole number of reps from 1 to 500."
    } else ""
}

@Composable
fun WorkoutScreen(onFinished: () -> Unit) {
    val app = LocalContext.current.barLog
    val unit by app.session.unit.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf<WorkoutSession?>(null) }
    var exercises by remember { mutableStateOf<List<ExerciseDto>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var startNotes by remember { mutableStateOf("") }

    var exId by remember { mutableStateOf<Long?>(null) }
    var prog by remember { mutableStateOf<String?>(null) }
    var work by remember { mutableStateOf(defaultWork(false)) }
    var weight by remember { mutableStateOf(0.0) }
    var rpe by remember { mutableStateOf<Int?>(null) }
    var notes by remember { mutableStateOf("") }

    var confirmDiscard by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<WorkoutSet?>(null) }

    val exercise = exercises.firstOrNull { it.id == exId }
    val hold = exercise?.hold == true

    suspend fun load() {
        try {
            if (exercises.isEmpty()) exercises = app.api.getExercises()
            session = app.api.getActiveSession()
            if (exId == null) exercises.firstOrNull()?.let { exId = it.id; prog = progressionsFor(it).first() }
            error = ""
        } catch (e: Exception) {
            error = e.userMessage("Could not load your workout.")
        }
    }

    LaunchedEffect(Unit) { load(); loading = false }

    fun run(fallback: String, block: suspend () -> Unit) {
        busy = true; error = ""
        scope.launch {
            try { block() } catch (e: Exception) { error = e.userMessage(fallback) } finally { busy = false }
        }
    }

    if (loading) { LoadingBox(); return }

    RefreshableScreen(refreshing, onRefresh = { scope.launch { refreshing = true; load(); refreshing = false } }) {
        val current = session
        if (current == null) {
            PageTitle("Workout", "Start a session, then add each exercise as you go.")
            BarCard {
                LabeledField("Session notes (optional)", startNotes, { startNotes = it.take(1000) },
                    placeholder = "Upper body day, park bars", singleLine = false)
                if (error.isNotEmpty()) ErrorText(error)
                PrimaryButton("Start workout", {
                    run("Could not start the workout.") {
                        session = app.api.createSession(startNotes.trim().ifEmpty { null })
                        startNotes = ""
                    }
                }, enabled = !busy, big = true, modifier = Modifier.fillMaxWidth())
            }
            return@RefreshableScreen
        }

        PageTitle("Workout", fmtLong(current.date))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (current.sets.isEmpty()) SecondaryButton("Discard", { confirmDiscard = true }, enabled = !busy)
            SecondaryButton("Finish workout", {
                run("Could not finish the workout.") {
                    app.api.finishSession(current.id)
                    session = null
                    onFinished()
                }
            }, enabled = !busy && current.sets.isNotEmpty())
        }

        BarCard {
            ChipGroup("Exercise", exercises.map { it.name }, exercise?.name) { name ->
                val ex = exercises.first { it.name == name }
                if (ex.id != exId) {
                    exId = ex.id
                    prog = progressionsFor(ex).first()
                    work = defaultWork(ex.hold)
                }
            }
            ChipGroup("Progression", progressionsFor(exercise), prog) { prog = it }

            val unitWord = if (hold) "Seconds" else "Reps"
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Stepper("Sets", work.sets.toDouble(), { n ->
                    val count = n.toInt().coerceIn(1, 50)
                    work = work.copy(sets = count, values = resize(work.values, count, if (hold) 30 else 8))
                }, min = 1.0)
                if (work.same) Stepper("$unitWord per set", work.values.first().toDouble(), { v ->
                    work = work.copy(values = List(work.sets) { v.toInt() })
                }, min = 1.0, step = if (hold) 5.0 else 1.0)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = work.same,
                    onCheckedChange = { on -> work = work.copy(same = on, values = if (on) List(work.sets) { work.values.first() } else work.values) },
                    colors = CheckboxDefaults.colors(checkedColor = BarLogColors.Accent)
                )
                Text("Same ${unitWord.lowercase()} for every set", fontSize = 14.sp)
            }
            if (!work.same) {
                work.values.chunked(4).forEachIndexed { row, chunk ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        chunk.forEachIndexed { j, v ->
                            val i = row * 4 + j
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                FieldLabel("Set ${i + 1}")
                                NumberBox(v.toDouble(), { n ->
                                    work = work.copy(values = work.values.mapIndexed { k, x -> if (k == i) n.toInt() else x })
                                }, Modifier.width(68.dp))
                            }
                        }
                    }
                }
            }

            Stepper("Added weight (${unitLabel(unit)})", weight, { weight = it },
                step = if (unit == "LB") 5.0 else 2.5, decimals = true)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel("Effort (RPE, optional)")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..10).forEach { n -> RpeButton(n, rpe == n, Modifier.weight(1f)) { rpe = if (rpe == n) null else n } }
                }
            }
            LabeledField("Notes for this exercise (optional)", notes, { notes = it.take(500) },
                placeholder = "Felt easy, grip slipped…")
            if (error.isNotEmpty()) ErrorText(error)
            PrimaryButton(if (busy) "Saving…" else "Add exercise", {
                val ex = exercise ?: return@PrimaryButton
                val err = checkWork(work, hold).ifEmpty { if (weight < 0) "Added weight cannot be negative." else "" }
                if (err.isNotEmpty()) { error = err; return@PrimaryButton }
                run("Could not save this exercise. Try again.") {
                    app.api.addSet(current.id, SetRequest(
                        exerciseId = ex.id,
                        progression = prog ?: progressionsFor(ex).first(),
                        sets = work.sets,
                        perSet = work.values,
                        weightKg = toKg(weight, unit),
                        rpe = rpe,
                        notes = notes.trim()
                    ))
                    session = app.api.getSession(current.id)
                    work = defaultWork(hold); weight = 0.0; rpe = null; notes = ""
                }
            }, enabled = !busy, big = true, modifier = Modifier.fillMaxWidth())
        }

        BarCard {
            Text("This session", style = MaterialTheme.typography.titleLarge)
            if (current.sets.isEmpty()) {
                Text("Exercises you add will show up here.", color = BarLogColors.Muted)
            } else {
                current.sets.forEachIndexed { i, s ->
                    if (i > 0) Divider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.exerciseName, fontWeight = FontWeight.SemiBold)
                            Text(entryLabel(s, unit) + (s.notes?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                color = BarLogColors.Muted, fontSize = 14.sp)
                        }
                        StatusPill(s.video)
                        IconButton(onClick = { removing = s }, enabled = !busy) {
                            Icon(Icons.Outlined.Delete, "Remove ${s.exerciseName}", tint = BarLogColors.Muted)
                        }
                    }
                }
            }
        }

        if (confirmDiscard) ConfirmDialog("Discard workout?", "This cannot be undone.", "Discard", {
            run("Could not discard the workout.") { app.api.deleteSession(current.id); session = null }
        }) { confirmDiscard = false }

        removing?.let { s ->
            ConfirmDialog("Remove ${s.exerciseName}?", "It will be removed from this workout.", "Remove", {
                run("Could not remove it.") { app.api.deleteSet(s.id); session = app.api.getSession(current.id) }
            }) { removing = null }
        }
    }
}

@Composable
private fun RpeButton(n: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) BarLogColors.Accent else BarLogColors.Surface)
            .border(1.dp, if (selected) BarLogColors.Accent else BarLogColors.Line, shape)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) { Text("$n", color = if (selected) BarLogColors.Surface else BarLogColors.Ink, fontWeight = FontWeight.SemiBold) }
}
