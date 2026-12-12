package com.barlog.android.ui

import com.barlog.android.data.ExerciseDto
import com.barlog.android.data.WorkoutSet
import com.barlog.android.ui.workout.SetDraft
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    private val pullUp = ExerciseDto(1, "Pull-Up", "PULL_UP", progressions = listOf("Negative", "Strict"))
    private val plank = ExerciseDto(2, "Plank", "PLANK", hold = true)
    private val all = listOf(pullUp, plank)

    private fun set(perSet: List<Int>?, weightKg: Double = 0.0, hold: Boolean = false) = WorkoutSet(
        id = "s1", exerciseId = if (hold) 2 else 1, exerciseName = "x", reps = perSet?.sum() ?: 8,
        progression = "Strict", weightKg = weightKg, sets = perSet?.size ?: 1, hold = hold, perSet = perSet
    )

    @Test
    fun entryLabelMatchesTheWeb() {
        assertEquals("3 × 8 · Strict", entryLabel(set(listOf(8, 8, 8)), "KG"))
        assertEquals("8, 6, 5 · Strict · +10 kg", entryLabel(set(listOf(8, 6, 5), 10.0), "KG"))
        assertEquals("1 × 8 · Strict · +22 lb", entryLabel(set(listOf(8), 10.0), "LB"))
        assertEquals("2 × 45s · Strict", entryLabel(set(listOf(45, 45), hold = true), "KG"))
    }

    @Test
    fun editingASetRoundTripsToTheSameRequest() {
        val draft = SetDraft.from(set(listOf(8, 6, 5), 10.0), "LB")
        assertEquals(22.0, draft.weight, 0.0)
        assertEquals(false, draft.work.same)
        val req = draft.toRequest(all, "LB")
        assertEquals(listOf(8, 6, 5), req.perSet)
        assertEquals(3, req.sets)
        assertEquals(10.0, req.weightKg, 0.0)   // 22 lb back to 10.0 kg
        assertEquals("Strict", req.progression)
    }

    @Test
    fun switchingBetweenRepsAndHoldsResetsTheWork() {
        val reps = SetDraft().pick(pullUp, all)
        assertEquals("Negative", reps.progression)
        assertEquals(listOf(8, 8, 8), reps.work.values)
        val hold = reps.pick(plank, all)
        assertEquals(listOf(30, 30, 30), hold.work.values)
        assertEquals("Standard", hold.progression)
        assertEquals("Each set needs a hold between 1 and 3600 seconds.", hold.copy(work = hold.work.copy(values = listOf(0, 30, 30))).validate(all))
    }
}
