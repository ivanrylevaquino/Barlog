package com.barlog.android.ui

import com.barlog.android.data.ApiException
import com.barlog.android.data.ExerciseDto
import com.barlog.android.data.WorkoutSet
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Ports of barlog-web/src/utils.js so both clients describe the same data the same way. */

private val zone: ZoneId get() = ZoneId.systemDefault()

fun parseInstant(iso: String?): Instant? = iso?.let { runCatching { Instant.parse(it) }.getOrNull() }

fun fmtDate(iso: String?, pattern: String = "MMM d"): String =
    parseInstant(iso)?.atZone(zone)?.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault())) ?: ""

fun fmtLong(iso: String?) = fmtDate(iso, "EEEE, MMMM d")

fun unitLabel(unit: String) = unit.lowercase()

/** Whole numbers print without ".0"; anything else keeps one decimal. */
fun trimNumber(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else "%.1f".format(v)

fun toDisplayWeight(kg: Double, unit: String): Double =
    if (unit == "LB") (kg * 2.20462).roundToInt().toDouble() else kg

fun toKg(value: Double, unit: String): Double =
    if (unit == "LB") ((value / 2.20462) * 10).roundToInt() / 10.0 else value

val PROGRESSIONS = mapOf(
    "PUSH_UP" to listOf("Incline", "Standard", "Diamond", "Archer"),
    "PULL_UP" to listOf("Negative", "Assisted", "Strict", "Weighted"),
    "SQUAT" to listOf("Assisted", "Bodyweight", "Split squat", "Pistol"),
    "DIP" to listOf("Bench", "Assisted", "Parallel bar", "Weighted")
)

fun progressionsFor(ex: ExerciseDto?): List<String> =
    ex?.progressions?.takeIf { it.isNotEmpty() } ?: PROGRESSIONS[ex?.type] ?: listOf("Standard")

/** "3 × 8 · Incline · +5 kg" or "2 × 45s · Forearm". */
fun entryLabel(s: WorkoutSet, unit: String): String {
    val isHold = s.hold || s.holdSeconds != null
    val values = s.perSet?.takeIf { it.isNotEmpty() }
        ?: List(maxOf(1, s.sets)) { if (isHold) s.holdSeconds ?: 0 else s.reps }
    fun fmt(v: Int) = if (isHold) "${v}s" else "$v"
    val work = if (values.all { it == values[0] }) "${values.size} × ${fmt(values[0])}"
    else values.joinToString(", ") { fmt(it) }
    val weight = if (s.weightKg > 0) " · +${trimNumber(toDisplayWeight(s.weightKg, unit))} ${unitLabel(unit)}" else ""
    return "$work · ${s.progression.orEmpty()}$weight"
}

fun Throwable.userMessage(fallback: String): String =
    (this as? ApiException)?.message?.takeIf { it.isNotBlank() } ?: fallback
