package com.barlog.android.ui.compare

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import com.barlog.android.barLog
import com.barlog.android.data.WorkoutSet
import com.barlog.android.ui.ScreenColumn
import com.barlog.android.ui.components.BarCard
import com.barlog.android.ui.components.EmptyState
import com.barlog.android.ui.components.ErrorText
import com.barlog.android.ui.components.LoadingBox
import com.barlog.android.ui.components.PageTitle
import com.barlog.android.ui.components.SecondaryButton
import com.barlog.android.ui.components.SelectField
import com.barlog.android.ui.components.StatusPill
import com.barlog.android.ui.fmtDate
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.userMessage
import com.barlog.android.ui.video.Feedback
import com.barlog.android.ui.video.VideoPlaceholder
import com.barlog.android.ui.video.VideoPlayer

private fun label(s: WorkoutSet) = "${fmtDate(s.createdAt, "MMM d, yyyy")}, ${s.reps} reps, ${s.progression.orEmpty()}"
private fun count(s: WorkoutSet, type: String) = s.video?.parsedAnalysis()?.items.orEmpty().count { it.type == type }

/** Compare.jsx (FR-027): two filmed sets side by side, each with its own controls plus play/pause/restart both. */
@Composable
fun CompareScreen(initialA: String?, onBack: () -> Unit) {
    val app = LocalContext.current.barLog
    var sets by remember { mutableStateOf<List<WorkoutSet>?>(null) }
    var error by remember { mutableStateOf("") }
    var exId by remember { mutableStateOf<Long?>(null) }
    var aId by remember { mutableStateOf(initialA) }
    var bId by remember { mutableStateOf<String?>(null) }
    var playerA by remember { mutableStateOf<ExoPlayer?>(null) }
    var playerB by remember { mutableStateOf<ExoPlayer?>(null) }

    LaunchedEffect(Unit) {
        try {
            val list = app.api.getVideoSets()
            sets = list
            exId = (list.firstOrNull { it.id == initialA } ?: list.firstOrNull())?.exerciseId
        } catch (e: Exception) {
            sets = emptyList(); error = e.userMessage("Could not load your videos.")
        }
    }

    val all = sets
    if (all == null) { LoadingBox(); return }
    val pool = all.filter { it.exerciseId == exId }
    // default: earliest vs latest set of the chosen exercise
    LaunchedEffect(exId, all) {
        if (pool.isEmpty()) return@LaunchedEffect
        if (pool.none { it.id == aId }) aId = pool.last().id
        if (pool.none { it.id == bId } || bId == aId) bId = pool.first().id
    }

    ScreenColumn {
        TextButton(onClick = onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text("Back", color = BarLogColors.AccentInk)
        }
        PageTitle("Compare", "Put two sets next to each other to see what changed.")
        if (error.isNotEmpty()) ErrorText(error)
        if (all.size < 2) {
            BarCard { EmptyState("Not enough videos yet", "Film two sets of the same exercise to compare them here.") }
            return@ScreenColumn
        }
        SelectField("Exercise", all.map { it.exerciseId to it.exerciseName }.distinct(), exId) { exId = it }

        val a = pool.firstOrNull { it.id == aId }
        val b = pool.firstOrNull { it.id == bId }
        listOf(
            Triple("Earlier set", a) { id: String -> aId = id },
            Triple("Recent set", b) { id: String -> bId = id }
        ).forEachIndexed { i, (title, s, pick) ->
            BarCard {
                SelectField(title, pool.map { it.id to label(it) }, s?.id) { pick(it) }
                if (s != null) {
                    val url = s.video?.url
                    if (url != null) VideoPlayer(url, height = 260.dp, onPlayer = { p -> if (i == 0) playerA = p else playerB = p })
                    else VideoPlaceholder("Video preview")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${s.video?.parsedAnalysis()?.repsDetected ?: 0} reps detected", color = BarLogColors.Muted,
                            fontSize = 14.sp, modifier = Modifier.weight(1f))
                        StatusPill(s.video)
                    }
                    Feedback(s.video)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val both = listOfNotNull(playerA, playerB)
            SecondaryButton("Play both", { both.forEach { it.play() } },
                leading = { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)) })
            SecondaryButton("Pause", { both.forEach { it.pause() } },
                leading = { Icon(Icons.Outlined.Pause, null, Modifier.size(18.dp)) })
            SecondaryButton("Restart", { both.forEach { it.seekTo(0); it.play() } },
                leading = { Icon(Icons.Outlined.Replay, null, Modifier.size(18.dp)) })
        }

        if (a != null && b != null && a.id != b.id) {
            BarCard {
                Text("What changed", style = MaterialTheme.typography.titleLarge)
                val d = b.reps - a.reps
                Text("${if (d >= 0) "+" else ""}$d reps compared with the earlier set.")
                Text("Warnings and errors: ${count(a, "WARNING") + count(a, "ERROR")} earlier, ${count(b, "WARNING") + count(b, "ERROR")} recent.")
                Text("Good points: ${count(a, "POSITIVE")} earlier, ${count(b, "POSITIVE")} recent.")
            }
        }
    }
}
