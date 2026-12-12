package com.barlog.android.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.barlog.android.ui.components.Divider
import com.barlog.android.ui.components.EmptyState
import com.barlog.android.ui.components.ErrorText
import com.barlog.android.ui.components.PageTitle
import com.barlog.android.ui.components.PrimaryButton
import com.barlog.android.ui.components.SecondaryButton
import com.barlog.android.ui.components.StatusPill
import com.barlog.android.ui.fmtDate
import com.barlog.android.ui.parseInstant
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.userMessage
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** Dashboard.jsx: week stats, recent sessions, latest form check, all from the newest 50 sessions. */
@Composable
fun HomeScreen(
    onStartWorkout: () -> Unit,
    onSeeHistory: () -> Unit,
    onOpenSet: (String) -> Unit,
    onJournal: () -> Unit,
    onCompare: () -> Unit
) {
    val app = LocalContext.current.barLog
    val user by app.session.user.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var sessions by remember { mutableStateOf<List<WorkoutSession>?>(null) }
    var error by remember { mutableStateOf("") }
    var refreshing by remember { mutableStateOf(false) }

    suspend fun load() {
        try {
            sessions = app.api.getSessions(0, 50).items
            error = ""
        } catch (e: Exception) {
            if (sessions == null) sessions = emptyList()
            error = e.userMessage("Could not load your sessions.")
        }
    }
    LaunchedEffect(Unit) { load() }

    val weekAgo = Instant.now().minus(Duration.ofDays(7))
    val week = sessions.orEmpty().filter { parseInstant(it.date)?.isAfter(weekAgo) == true }
    val weekSets = week.flatMap { it.sets }
    val latestVideoSet = sessions.orEmpty().flatMap { it.sets }.firstOrNull { it.video?.status == "COMPLETED" }

    RefreshableScreen(refreshing, onRefresh = { scope.launch { refreshing = true; load(); refreshing = false } }) {
        PageTitle("Hi, ${user?.displayName?.split(" ")?.firstOrNull().orEmpty()}", "Ready for today’s session?")
        PrimaryButton("Start workout", onStartWorkout, big = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Journal", onJournal, modifier = Modifier.weight(1f))
            SecondaryButton("Compare", onCompare, modifier = Modifier.weight(1f))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Sessions this week", week.size, Modifier.weight(1f))
            Stat("Reps this week", weekSets.sumOf { it.reps }, Modifier.weight(1f))
            Stat("Sets filmed", weekSets.count { it.video != null }, Modifier.weight(1f))
        }

        BarCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Recent sessions", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Text("See all", color = BarLogColors.AccentInk, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onSeeHistory))
            }
            if (error.isNotEmpty()) ErrorText(error)
            val list = sessions
            when {
                list == null -> Text("Loading…", color = BarLogColors.Muted)
                list.isEmpty() -> EmptyState("No sessions yet", "Log your first workout to see it here.")
                else -> list.take(4).forEachIndexed { i, s ->
                    if (i > 0) Divider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(fmtDate(s.date, "EEEE, MMM d"), fontWeight = FontWeight.SemiBold)
                            Text(s.sets.map { it.exerciseName }.distinct().joinToString(", ").ifEmpty { "No sets" },
                                color = BarLogColors.Muted, fontSize = 14.sp)
                        }
                        Text("${s.sets.size} sets", color = BarLogColors.Muted, fontSize = 14.sp)
                    }
                }
            }
        }

        latestVideoSet?.let { s ->
            BarCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Latest form check", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    StatusPill(s.video)
                }
                Text("${s.exerciseName}, ${fmtDate(s.createdAt)}", color = BarLogColors.Muted)
                s.video?.parsedAnalysis()?.summary?.let { Text(it) }
                Text("Open set", color = BarLogColors.AccentInk, fontSize = 14.sp, modifier = Modifier.clickable { onOpenSet(s.id) })
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: Int, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .background(BarLogColors.Surface, shape)
            .border(1.dp, BarLogColors.Line, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(label, color = BarLogColors.Muted, fontSize = 12.sp, lineHeight = 15.sp)
        Text("$value", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BarLogColors.Ink)
    }
}
