package com.barlog.android.ui.workout

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.barlog.android.data.AnalysisResult
import com.barlog.android.data.ExerciseDto
import com.barlog.android.data.VideoDto
import com.barlog.android.data.VideoUploader
import com.barlog.android.data.WorkoutSession
import com.barlog.android.data.WorkoutSet
import com.barlog.android.ui.RefreshableScreen
import com.barlog.android.ui.components.BarCard
import com.barlog.android.ui.components.ConfirmDialog
import com.barlog.android.ui.components.Divider
import com.barlog.android.ui.components.ErrorText
import com.barlog.android.ui.components.FieldLabel
import com.barlog.android.ui.components.LabeledField
import com.barlog.android.ui.components.LoadingBox
import com.barlog.android.ui.components.PageTitle
import com.barlog.android.ui.components.Pill
import com.barlog.android.ui.components.PrimaryButton
import com.barlog.android.ui.components.SecondaryButton
import com.barlog.android.ui.components.StatusPill
import com.barlog.android.ui.entryLabel
import com.barlog.android.ui.fmtLong
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.trimNumber
import com.barlog.android.ui.userMessage
import com.barlog.android.ui.video.VideoButtons
import com.barlog.android.ui.video.VideoPlayer
import com.barlog.android.ui.video.isAnalyzing
import com.barlog.android.ui.video.rememberVideoSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Video-first entry from Workout.jsx: created as soon as a clip is picked, then filled in by the analysis. */
private data class VideoDraft(val setId: String, val local: Uri, val video: VideoDto?, val stage: String = "")

@Composable
fun WorkoutScreen(onFinished: (sessionId: String) -> Unit, onOpenSet: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.barLog
    val unit by app.session.unit.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf<WorkoutSession?>(null) }
    var exercises by remember { mutableStateOf<List<ExerciseDto>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var startNotes by remember { mutableStateOf("") }
    var form by remember { mutableStateOf(SetDraft()) }
    var draft by remember { mutableStateOf<VideoDraft?>(null) }
    var countHalf by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<WorkoutSet?>(null) }

    suspend fun load() {
        try {
            if (exercises.isEmpty()) exercises = app.api.getExercises()
            session = app.api.getActiveSession()
            if (form.exerciseId == null) exercises.firstOrNull()?.let { form = form.pick(it, exercises) }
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

    fun repsFrom(a: AnalysisResult, half: Boolean) = maxOf(1, (a.repsDetected ?: 0) + if (half) a.partialReps ?: 0 else 0)

    /** The analysis names the exercise and counts it: one video = one set. */
    fun applyAnalysis(a: AnalysisResult?) {
        if (a == null || a.status != "COMPLETED") return
        exercises.firstOrNull { it.type == a.exercise }?.let { form = form.pick(it, exercises, keepProgression = true) }
        val hold = a.holdSeconds
        form = form.copy(work = singleWork(if (hold != null) maxOf(1, hold.roundToInt()) else repsFrom(a, countHalf)))
    }

    // Poll the draft entry until the analysis finishes (FR-015).
    LaunchedEffect(draft?.setId, draft?.stage) {
        val d = draft ?: return@LaunchedEffect
        if (d.stage.isNotEmpty()) return@LaunchedEffect   // still uploading
        while (true) {
            val s = runCatching { app.api.getSet(d.setId) }.getOrNull() ?: return@LaunchedEffect
            draft = draft?.takeIf { it.setId == d.setId }?.copy(video = s.video) ?: return@LaunchedEffect
            if (!s.video.isAnalyzing()) { applyAnalysis(s.video?.parsedAnalysis()); return@LaunchedEffect }
            delay(2000)
        }
    }

    val videoSource = rememberVideoSource { uri ->
        val current = session ?: return@rememberVideoSource
        val err = form.validate(exercises)
        if (err.isNotEmpty()) { error = err; return@rememberVideoSource }
        run("Could not upload the video.") {
            val entry = app.api.addSet(current.id, form.toRequest(exercises, unit))   // placeholder, replaced by the analysis
            draft = VideoDraft(entry.id, uri, null, "Preparing upload…")
            try {
                VideoUploader.uploadForSet(context, app.api, entry.id, uri) { stage -> draft = draft?.copy(stage = stage) }
            } catch (e: Exception) {
                runCatching { app.api.deleteSet(entry.id) }
                draft = null
                throw e
            }
            draft = draft?.copy(stage = "", video = VideoDto(id = "", status = "PROCESSING"))
            session = app.api.getSession(current.id)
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
                    onFinished(current.id)
                }
            }, enabled = !busy && current.sets.isNotEmpty() && draft == null)
        }

        val d = draft
        val a = d?.video?.parsedAnalysis()
        val analyzing = d != null && (d.stage.isNotEmpty() || d.video == null || d.video.isAnalyzing())
        BarCard {
            if (d == null) {
                FieldLabel("Film your set: we'll detect the exercise and count it for you (optional)")
                VideoButtons(videoSource, enabled = !busy)
            } else {
                VideoPlayer(d.local.toString(), height = 300.dp)
                if (d.stage.isNotEmpty()) {
                    Text(d.stage, color = BarLogColors.Muted)
                } else if (analyzing) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.AutoAwesome, null, tint = BarLogColors.Accent)
                        Text("  Analyzing your video: finding the exercise, counting reps and checking form…", color = BarLogColors.Muted)
                    }
                }
                if (d.video?.status == "FAILED") {
                    ErrorText("${a?.summary ?: "We could not analyze this video."} Fill in the details below yourself.")
                }
                if (a?.status == "COMPLETED") {
                    val detected = exercises.firstOrNull { it.type == a.exercise }?.name ?: form.exercise(exercises)?.name
                    val hold = a.holdSeconds
                    Column(Modifier.fillMaxWidth().background(BarLogColors.AccentSoft, RoundedCornerShape(12.dp)).padding(12.dp)) {
                        Text(
                            "Looks like $detected" +
                                (if (hold != null) " held for ${trimNumber(hold)}s" else ", ${a.repsDetected ?: 0} full ${if (a.repsDetected == 1) "rep" else "reps"}") +
                                (a.partialReps?.takeIf { it > 0 }?.let { " and $it half ${if (it == 1) "rep" else "reps"}" } ?: "") + ".",
                            fontWeight = FontWeight.SemiBold
                        )
                        Text("Check it below and fix anything that's off.", color = BarLogColors.Muted, fontSize = 14.sp)
                        if (hold == null && (a.partialReps ?: 0) > 0) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(countHalf, { on ->
                                    countHalf = on
                                    val reps = repsFrom(a, on)
                                    form = form.copy(work = form.work.copy(values = form.work.values.mapIndexed { i, v -> if (i == 0 || form.work.same) reps else v }))
                                }, colors = CheckboxDefaults.colors(checkedColor = BarLogColors.Accent))
                                Text("Count half reps", fontSize = 14.sp)
                            }
                        }
                    }
                }
                TextButton(onClick = {
                    run("Could not remove it.") {
                        runCatching { app.api.deleteSet(d.setId) }
                        draft = null
                        session = app.api.getSession(current.id)
                    }
                }, enabled = !busy) { Text("Remove this video and entry", color = BarLogColors.Muted) }
            }

            SetFormFields(exercises, form, unit) { form = it }
            if (error.isNotEmpty()) ErrorText(error)
            PrimaryButton(if (busy) "Saving…" else if (d != null) "Save exercise" else "Add exercise", {
                val err = form.validate(exercises)
                if (err.isNotEmpty()) { error = err; return@PrimaryButton }
                run("Could not save this exercise. Try again.") {
                    val req = form.toRequest(exercises, unit)
                    if (d != null) app.api.updateSet(d.setId, req) else app.api.addSet(current.id, req)
                    draft = null
                    countHalf = false
                    form = SetDraft().let { blank -> form.exercise(exercises)?.let { blank.pick(it, exercises) } ?: blank }
                    session = app.api.getSession(current.id)
                }
            }, enabled = !busy && !analyzing, big = true, modifier = Modifier.fillMaxWidth())
        }

        BarCard {
            Text("This session", style = MaterialTheme.typography.titleLarge)
            if (current.sets.isEmpty()) {
                Text("Exercises you add will show up here.", color = BarLogColors.Muted)
            } else {
                current.sets.forEachIndexed { i, s ->
                    if (i > 0) Divider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { onOpenSet(s.id) }) {
                            Text(s.exerciseName, fontWeight = FontWeight.SemiBold)
                            Text(entryLabel(s, unit) + (s.notes?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                color = BarLogColors.Muted, fontSize = 14.sp)
                        }
                        if (d?.setId == s.id) Pill("Editing", "neutral") else StatusPill(s.video)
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
                run("Could not remove it.") {
                    app.api.deleteSet(s.id)
                    if (draft?.setId == s.id) draft = null
                    session = app.api.getSession(current.id)
                }
            }) { removing = null }
        }
    }
}
