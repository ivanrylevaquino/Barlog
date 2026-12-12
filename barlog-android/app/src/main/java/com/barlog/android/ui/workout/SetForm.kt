package com.barlog.android.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barlog.android.data.ExerciseDto
import com.barlog.android.data.SetRequest
import com.barlog.android.data.WorkoutSet
import com.barlog.android.ui.components.ChipGroup
import com.barlog.android.ui.components.FieldLabel
import com.barlog.android.ui.components.LabeledField
import com.barlog.android.ui.components.NumberBox
import com.barlog.android.ui.components.Stepper
import com.barlog.android.ui.progressionsFor
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.toDisplayWeight
import com.barlog.android.ui.toKg
import com.barlog.android.ui.unitLabel
import kotlin.math.roundToInt

/** Sets plus reps (or seconds) per set, as in PerSetInputs.jsx. */
data class Work(val sets: Int, val same: Boolean, val values: List<Int>)

fun defaultWork(hold: Boolean) = Work(3, true, List(3) { if (hold) 30 else 8 })
fun singleWork(v: Int) = Work(1, true, listOf(v))

private fun resize(values: List<Int>, n: Int, fill: Int): List<Int> =
    List(n) { i -> values.getOrNull(i) ?: values.lastOrNull() ?: fill }

/** Everything the exercise form edits; weight is in the user's display unit. */
data class SetDraft(
    val exerciseId: Long? = null,
    val progression: String? = null,
    val work: Work = defaultWork(false),
    val weight: Double = 0.0,
    val rpe: Int? = null,
    val notes: String = ""
) {
    fun exercise(all: List<ExerciseDto>) = all.firstOrNull { it.id == exerciseId }

    /** Switch exercise; keep the stage when it exists there too, reset reps/seconds when hold-ness flips. */
    fun pick(ex: ExerciseDto, all: List<ExerciseDto>, keepProgression: Boolean = false): SetDraft {
        val was = exercise(all)
        val stages = progressionsFor(ex)
        return copy(
            exerciseId = ex.id,
            progression = if (keepProgression && progression in stages) progression else stages.first(),
            work = if (was == null || was.hold != ex.hold) defaultWork(ex.hold) else work
        )
    }

    fun validate(all: List<ExerciseDto>): String {
        val hold = exercise(all)?.hold == true
        val max = if (hold) 3600 else 500
        return when {
            exerciseId == null -> "Choose an exercise."
            work.values.any { it < 1 || it > max } ->
                if (hold) "Each set needs a hold between 1 and 3600 seconds." else "Each set needs a whole number of reps from 1 to 500."
            weight < 0 -> "Added weight cannot be negative."
            else -> ""
        }
    }

    fun toRequest(all: List<ExerciseDto>, unit: String) = SetRequest(
        exerciseId = exerciseId ?: 0,
        progression = progression ?: progressionsFor(exercise(all)).first(),
        sets = work.sets,
        perSet = work.values,
        weightKg = toKg(weight, unit),
        rpe = rpe,
        notes = notes.trim()
    )

    companion object {
        /** fromEntry in PerSetInputs.jsx. */
        fun from(s: WorkoutSet, unit: String): SetDraft {
            val values = s.perSet?.takeIf { it.isNotEmpty() }
                ?: listOf(if (s.hold) s.holdSeconds ?: 30 else s.reps.coerceAtLeast(1))
            return SetDraft(
                exerciseId = s.exerciseId,
                progression = s.progression,
                work = Work(values.size, values.all { it == values[0] }, values),
                weight = toDisplayWeight(s.weightKg, unit),
                rpe = s.rpe,
                notes = s.notes.orEmpty()
            )
        }
    }
}

@Composable
fun SetFormFields(exercises: List<ExerciseDto>, draft: SetDraft, unit: String, onChange: (SetDraft) -> Unit) {
    val exercise = draft.exercise(exercises)
    val hold = exercise?.hold == true
    val work = draft.work
    fun setWork(w: Work) = onChange(draft.copy(work = w))

    ChipGroup("Exercise", exercises.map { it.name }, exercise?.name) { name ->
        onChange(draft.pick(exercises.first { it.name == name }, exercises))
    }
    val stages = progressionsFor(exercise).let { if (draft.progression != null && draft.progression !in it) it + draft.progression else it }
    ChipGroup("Progression", stages, draft.progression) { onChange(draft.copy(progression = it)) }

    val unitWord = if (hold) "Seconds" else "Reps"
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Stepper("Sets", work.sets.toDouble(), { n ->
            val count = n.roundToInt().coerceIn(1, 50)
            setWork(work.copy(sets = count, values = resize(work.values, count, if (hold) 30 else 8)))
        }, min = 1.0)
        if (work.same) Stepper("$unitWord per set", work.values.first().toDouble(), { v ->
            setWork(work.copy(values = List(work.sets) { v.roundToInt() }))
        }, min = 1.0, step = if (hold) 5.0 else 1.0)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = work.same,
            onCheckedChange = { on -> setWork(work.copy(same = on, values = if (on) List(work.sets) { work.values.first() } else work.values)) },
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
                            setWork(work.copy(values = work.values.mapIndexed { k, x -> if (k == i) n.roundToInt() else x }))
                        }, Modifier.width(68.dp))
                    }
                }
            }
        }
    }

    Stepper("Added weight (${unitLabel(unit)})", draft.weight, { onChange(draft.copy(weight = it)) },
        step = if (unit == "LB") 5.0 else 2.5, decimals = true)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel("Effort (RPE, optional)")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (1..10).forEach { n ->
                RpeButton(n, draft.rpe == n, Modifier.weight(1f)) { onChange(draft.copy(rpe = if (draft.rpe == n) null else n)) }
            }
        }
    }
    LabeledField("Notes for this exercise (optional)", draft.notes, { onChange(draft.copy(notes = it.take(500))) },
        placeholder = "Felt easy, grip slipped…")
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
