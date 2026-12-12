package com.barlog.android.ui.set

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.barlog.android.barLog
import com.barlog.android.data.ExerciseDto
import com.barlog.android.data.VideoUploader
import com.barlog.android.data.WorkoutSet
import com.barlog.android.ui.ScreenColumn
import com.barlog.android.ui.components.BarCard
import com.barlog.android.ui.components.ConfirmDialog
import com.barlog.android.ui.components.ErrorText
import com.barlog.android.ui.components.FieldLabel
import com.barlog.android.ui.components.LoadingBox
import com.barlog.android.ui.components.PrimaryButton
import com.barlog.android.ui.components.SecondaryButton
import com.barlog.android.ui.components.StatusPill
import com.barlog.android.ui.fmtLong
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.toDisplayWeight
import com.barlog.android.ui.trimNumber
import com.barlog.android.ui.unitLabel
import com.barlog.android.ui.userMessage
import com.barlog.android.ui.video.Feedback
import com.barlog.android.ui.video.VideoButtons
import com.barlog.android.ui.video.VideoPlaceholder
import com.barlog.android.ui.video.VideoPlayer
import com.barlog.android.ui.video.isAnalyzing
import com.barlog.android.ui.video.rememberVideoSource
import com.barlog.android.ui.workout.SetDraft
import com.barlog.android.ui.workout.SetFormFields
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** SetDetail.jsx: one logged exercise with its video, feedback, edit, delete and re-analysis. */
@Composable
fun SetDetailScreen(setId: String, onBack: () -> Unit, onCompare: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.barLog
    val unit by app.session.unit.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var set by remember { mutableStateOf<WorkoutSet?>(null) }
    var exercises by remember { mutableStateOf<List<ExerciseDto>>(emptyList()) }
    var loadError by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<SetDraft?>(null) }
    var busy by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    // FR-015: analysis is async, so poll until it finishes.
    LaunchedEffect(setId, reload) {
        while (true) {
            try {
                val s = app.api.getSet(setId)
                set = s
                if (!s.video.isAnalyzing()) break
            } catch (e: Exception) {
                if (set == null) loadError = e.userMessage("We could not find that set.")
                break
            }
            delay(3000)
        }
    }
    LaunchedEffect(Unit) { runCatching { exercises = app.api.getExercises() } }

    fun run(fallback: String, block: suspend () -> Unit) {
        busy = true; error = ""
        scope.launch {
            try { block() } catch (e: Exception) { error = e.userMessage(fallback) } finally { busy = false; stage = "" }
        }
    }

    val videoSource = rememberVideoSource { uri ->
        run("Upload failed. Try again.") {
            VideoUploader.uploadForSet(context, app.api, setId, uri) { stage = it }
            reload++
        }
    }

    val s = set
    if (s == null) {
        if (loadError.isNotEmpty()) ScreenColumn {
            ErrorText(loadError)
            SecondaryButton("Back", onBack)
        } else LoadingBox()
        return
    }

    ScreenColumn {
        TextButton(onClick = onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text("Back", color = BarLogColors.AccentInk)
        }
        Column {
            Text(s.exerciseName, style = MaterialTheme.typography.headlineLarge)
            Text(fmtLong(s.createdAt), color = BarLogColors.Muted)
        }

        val url = s.video?.url
        if (url != null) VideoPlayer(url) else VideoPlaceholder(if (s.video != null) "Video preview" else "No video for this set")

        val values = s.perSet?.takeIf { it.isNotEmpty() } ?: listOf(if (s.hold) s.holdSeconds ?: 0 else s.reps)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Sets", "${maxOf(1, s.sets)}", Modifier.weight(1f))
            Stat(if (s.hold) "Seconds per set" else "Reps per set", values.joinToString(" · ") { if (s.hold) "${it}s" else "$it" }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Progression", s.progression.orEmpty(), Modifier.weight(1f))
            Stat("Added weight", "${trimNumber(toDisplayWeight(s.weightKg, unit))} ${unitLabel(unit)}", Modifier.weight(1f))
        }
        if (s.rpe != null || !s.notes.isNullOrBlank()) {
            Text(listOfNotNull(s.rpe?.let { "Effort: RPE $it." }, s.notes?.takeIf { it.isNotBlank() }).joinToString(" "), color = BarLogColors.Muted)
        }

        val form = editing
        if (form != null) {
            BarCard {
                Text("Edit exercise", style = MaterialTheme.typography.titleLarge)
                SetFormFields(exercises, form, unit) { editing = it }
                if (error.isNotEmpty()) ErrorText(error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(if (busy) "Saving…" else "Save changes", {
                        val err = form.validate(exercises)
                        if (err.isNotEmpty()) { error = err; return@PrimaryButton }
                        run("Could not save changes.") {
                            val updated = app.api.updateSet(s.id, form.toRequest(exercises, unit))
                            set = updated.copy(video = s.video)
                            editing = null
                        }
                    }, enabled = !busy)
                    SecondaryButton("Cancel", { editing = null; error = "" }, enabled = !busy)
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton("Edit", { editing = SetDraft.from(s, unit); error = "" }, enabled = exercises.isNotEmpty())
                SecondaryButton("Delete", { confirmDelete = true })
            }
        }

        BarCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Form feedback", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                StatusPill(s.video)
            }
            Feedback(s.video)
            val video = s.video
            if (video != null && (video.status == "COMPLETED" || video.status == "FAILED")) {
                SecondaryButton("Analyze again", {
                    run("Could not restart the analysis.") { app.api.reanalyzeVideo(video.id); reload++ }
                }, enabled = !busy)
            }
            FieldLabel(if (video != null) "Replace the video" else "Add a video of this set")
            VideoButtons(videoSource, enabled = !busy)
            if (stage.isNotEmpty()) Text(stage, color = BarLogColors.Muted)
            if (error.isNotEmpty() && editing == null) ErrorText(error)
        }

        if (s.video?.status == "COMPLETED") {
            SecondaryButton("Compare with another set", { onCompare(s.id) }, modifier = Modifier.fillMaxWidth())
        }

        if (confirmDelete) ConfirmDialog("Delete this exercise?", "It will be removed from the workout. This cannot be undone.", "Delete", {
            run("Could not delete the set.") { app.api.deleteSet(s.id); onBack() }
        }) { confirmDelete = false }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.background(BarLogColors.Surface, shape).border(1.dp, BarLogColors.Line, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(label, color = BarLogColors.Muted, fontSize = 12.sp)
        Text(value, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    }
}
