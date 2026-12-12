package com.barlog.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barlog.android.data.VideoDto
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.trimNumber

@Composable
fun FieldLabel(text: String) {
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = BarLogColors.Muted)
}

/** `.chip`: pill button; selected uses the accent fill like `aria-pressed`. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) BarLogColors.Accent else BarLogColors.Surface)
            .border(1.dp, if (selected) BarLogColors.Accent else BarLogColors.Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(text, color = if (selected) BarLogColors.Surface else BarLogColors.Ink, fontWeight = FontWeight.Medium, fontSize = 15.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipGroup(label: String, options: List<String>, selected: String?, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { Chip(it, it == selected) { onSelect(it) } }
        }
    }
}

/** A number field that only pushes valid numbers out, so "2." can be typed on the way to "2.5". */
@Composable
fun NumberBox(value: Double, onChange: (Double) -> Unit, modifier: Modifier = Modifier, decimals: Boolean = false) {
    var text by remember { mutableStateOf(trimNumber(value)) }
    LaunchedEffect(value) { if (text.toDoubleOrNull() != value) text = trimNumber(value) }
    val shape = RoundedCornerShape(12.dp)
    BasicTextField(
        value = text,
        onValueChange = { raw ->
            val clean = raw.filter { it.isDigit() || (decimals && it == '.') }.take(6)
            text = clean
            clean.toDoubleOrNull()?.let(onChange)
        },
        singleLine = true,
        textStyle = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = BarLogColors.Ink),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimals) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier
            .height(44.dp)
            .background(BarLogColors.Surface, shape)
            .border(1.dp, BarLogColors.Line, shape)
            .padding(horizontal = 8.dp, vertical = 11.dp)
    )
}

/** `Stepper` from PerSetInputs.jsx: minus, number, plus. */
@Composable
fun Stepper(
    label: String,
    value: Double,
    onChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    step: Double = 1.0,
    min: Double = 0.0,
    decimals: Boolean = false
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(label)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepButton(Icons.Outlined.Remove, "Less $label") { onChange(maxOf(min, round1(value - step))) }
            NumberBox(value, { onChange(maxOf(min, it)) }, Modifier.width(76.dp), decimals)
            StepButton(Icons.Outlined.Add, "More $label") { onChange(round1(value + step)) }
        }
    }
}

private fun round1(v: Double) = Math.round(v * 10) / 10.0

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .size(44.dp)
            .clip(shape)
            .background(BarLogColors.Surface)
            .border(1.dp, BarLogColors.Line, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = BarLogColors.Ink, modifier = Modifier.size(18.dp)) }
}

/** `.pill` variants from styles.css. */
@Composable
fun Pill(text: String, kind: String = "ok") {
    val (bg, fg) = when (kind) {
        "warn" -> BarLogColors.WarnSoft to BarLogColors.Warn
        "bad" -> BarLogColors.BadSoft to BarLogColors.Bad
        "neutral" -> BarLogColors.NeutralPill to BarLogColors.Muted
        else -> BarLogColors.AccentSoft to BarLogColors.AccentInk
    }
    Text(
        text,
        color = fg,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.background(bg, RoundedCornerShape(999.dp)).padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

/** StatusPill from ui.jsx. */
@Composable
fun StatusPill(video: VideoDto?) {
    when {
        video == null -> Unit
        video.status == "PROCESSING" || video.status == "UPLOADED" -> Pill("Analyzing…", "neutral")
        video.status == "FAILED" -> Pill("Analysis failed", "bad")
        video.parsedAnalysis()?.overall == "GOOD" -> Pill("Good form")
        else -> Pill("Needs work", "warn")
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BarLogColors.Surface,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = { Text(text, color = BarLogColors.Muted) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm, color = BarLogColors.Bad, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = BarLogColors.Ink) } }
    )
}

/** List row separator, `.list-item` border-top. */
@Composable
fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(BarLogColors.Line))
}

