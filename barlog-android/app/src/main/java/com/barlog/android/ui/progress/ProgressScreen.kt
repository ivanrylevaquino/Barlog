package com.barlog.android.ui.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barlog.android.barLog
import com.barlog.android.data.ExerciseDto
import com.barlog.android.data.ProgressResponse
import com.barlog.android.ui.RefreshableScreen
import com.barlog.android.ui.components.BarCard
import com.barlog.android.ui.components.ChipGroup
import com.barlog.android.ui.components.EmptyState
import com.barlog.android.ui.components.ErrorText
import com.barlog.android.ui.components.PageTitle
import com.barlog.android.ui.components.SecondaryButton
import com.barlog.android.ui.components.Segmented
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.userMessage
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val RANGES = listOf("7" to "7 days", "30" to "30 days", "90" to "90 days", "all" to "All time")
private val METRICS = listOf("volume" to "Total reps", "maxReps" to "Max reps", "sessions" to "Sessions")

/** Progress.jsx (FR-021..023): range, exercise and stage filters, totals, and a chart per metric. */
@Composable
fun ProgressScreen(onCompare: () -> Unit) {
    val app = LocalContext.current.barLog
    val scope = rememberCoroutineScope()
    var range by remember { mutableStateOf("30") }
    var exerciseId by remember { mutableStateOf<Long?>(null) }
    var progression by remember { mutableStateOf<String?>(null) }
    var metric by remember { mutableStateOf("volume") }
    var exercises by remember { mutableStateOf<List<ExerciseDto>>(emptyList()) }
    var data by remember { mutableStateOf<ProgressResponse?>(null) }
    var error by remember { mutableStateOf("") }
    var refreshing by remember { mutableStateOf(false) }

    suspend fun load() {
        try {
            if (exercises.isEmpty()) exercises = app.api.getExercises()
            data = app.api.getProgress(range, exerciseId, progression)
            error = ""
        } catch (e: Exception) {
            error = e.userMessage("Could not load your progress.")
        }
    }
    LaunchedEffect(range, exerciseId, progression) { data = null; load() }

    val stages = exercises.firstOrNull { it.id == exerciseId }?.progressions.orEmpty()

    RefreshableScreen(refreshing, onRefresh = { scope.launch { refreshing = true; load(); refreshing = false } }) {
        PageTitle("Progress", "See how your volume and strength are trending.")
        Segmented(RANGES, range, Modifier.fillMaxWidth()) { range = it }
        ChipGroup("Exercise", listOf("All exercises") + exercises.map { it.name },
            exercises.firstOrNull { it.id == exerciseId }?.name ?: "All exercises") { name ->
            exerciseId = exercises.firstOrNull { it.name == name }?.id
            progression = null
        }
        if (stages.isNotEmpty()) {
            ChipGroup("Progression stage", listOf("All stages") + stages, progression ?: "All stages") {
                progression = if (it == "All stages") null else it
            }
        }

        val totals = data?.totals
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Total("Total reps", totals?.volume?.toString(), Modifier.weight(1f))
            Total("Best set", totals?.maxReps?.toString(), Modifier.weight(1f))
            Total("Sessions", totals?.sessions?.toString(), Modifier.weight(1f))
        }
        if (error.isNotEmpty()) ErrorText(error)

        BarCard {
            Segmented(METRICS, metric, Modifier.fillMaxWidth()) { metric = it }
            val points = data?.points
            when {
                points == null -> Text("Loading…", color = BarLogColors.Muted)
                points.isEmpty() -> EmptyState("No data in this range", "Log a workout or pick a longer range.")
                else -> {
                    val labels = points.map { p ->
                        runCatching { LocalDate.parse(p.date).format(DateTimeFormatter.ofPattern("MMM d")) }.getOrDefault(p.date)
                    }
                    val values = points.map {
                        when (metric) { "maxReps" -> it.maxReps; "sessions" -> it.sessions; else -> it.volume.toInt() }
                    }
                    ProgressChart(labels, values, bars = metric == "sessions",
                        valueName = METRICS.first { it.first == metric }.second.lowercase())
                    Text("Tap the chart to read a day's value.", color = BarLogColors.Muted, fontSize = 12.sp)
                }
            }
        }
        SecondaryButton("Compare two videos", onCompare, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun Total(label: String, value: String?, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.background(BarLogColors.Surface, shape).border(1.dp, BarLogColors.Line, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(label, color = BarLogColors.Muted, fontSize = 12.sp)
        Text(value ?: "–", fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

