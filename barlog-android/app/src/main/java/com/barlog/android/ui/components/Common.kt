package com.barlog.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barlog.android.ui.theme.BarLogColors

/** The pull-up bar mark from barlog-web/src/components/Logo.jsx, drawn on a 32-unit grid. */
@Composable
fun BarLogLogo(size: Dp = 28.dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 32f
        drawLine(BarLogColors.Ink, Offset(5 * u, 28 * u), Offset(5 * u, 8 * u), 2.5f * u, StrokeCap.Round)
        drawLine(BarLogColors.Ink, Offset(27 * u, 28 * u), Offset(27 * u, 8 * u), 2.5f * u, StrokeCap.Round)
        drawLine(BarLogColors.Accent, Offset(5 * u, 8 * u), Offset(27 * u, 8 * u), 3.5f * u, StrokeCap.Round)
        drawCircle(BarLogColors.Sky, 3.5f * u, Offset(16 * u, 18 * u))
    }
}

/** `.card`: white, 1px line border, 18dp corners, 22dp padding. */
@Composable
fun BarCard(modifier: Modifier = Modifier, padding: Dp = 22.dp, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .fillMaxWidth()
            .background(BarLogColors.Surface, shape)
            .border(1.dp, BarLogColors.Line, shape)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    big: Boolean = false
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(if (big) 14.dp else 12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = BarLogColors.Accent,
            contentColor = BarLogColors.Surface,
            disabledContainerColor = BarLogColors.Accent.copy(alpha = 0.5f),
            disabledContentColor = BarLogColors.Surface
        ),
        contentPadding = if (big) PaddingValues(24.dp, 14.dp) else PaddingValues(18.dp, 10.dp)
    ) {
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = if (big) 17.sp else 15.sp)
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: RoundedCornerShape = RoundedCornerShape(12.dp),
    leading: (@Composable () -> Unit)? = null
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = shape,
        border = BorderStroke(1.dp, BarLogColors.Line),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = BarLogColors.Surface,
            contentColor = BarLogColors.Ink
        ),
        contentPadding = PaddingValues(18.dp, 10.dp)
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.size(10.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

/** `.field`: muted bold label above a 12dp-rounded input. */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    enabled: Boolean = true,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = BarLogColors.Muted)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            placeholder = { Text(placeholder, color = BarLogColors.Muted) },
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = BarLogColors.Surface,
                unfocusedContainerColor = BarLogColors.Surface,
                disabledContainerColor = BarLogColors.Surface,
                unfocusedBorderColor = BarLogColors.Line,
                focusedBorderColor = BarLogColors.Accent
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun ErrorText(text: String, modifier: Modifier = Modifier) {
    Text(text, color = BarLogColors.Bad, fontSize = 14.sp, modifier = modifier)
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier.fillMaxSize()) {
    Box(modifier, contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = BarLogColors.Accent, strokeWidth = 3.dp)
    }
}

/** `.empty`: centered heading plus muted hint. */
@Composable
fun EmptyState(title: String, hint: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 36.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(hint, color = BarLogColors.Muted, fontSize = 14.sp)
    }
}

/** Page heading used at the top of each tab, like the web `h1`. */
@Composable
fun PageTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineLarge)
        if (subtitle != null) Text(subtitle, color = BarLogColors.Muted, fontSize = 15.sp)
        Spacer(Modifier.height(4.dp))
    }
}
