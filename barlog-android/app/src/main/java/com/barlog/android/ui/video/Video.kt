package com.barlog.android.ui.video

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.barlog.android.data.AnalysisResult
import com.barlog.android.data.VideoDto
import com.barlog.android.data.failureReasonMessage
import com.barlog.android.ui.components.SecondaryButton
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.trimNumber
import java.io.File

/**
 * Plays a presigned storage URL or a local content:// URI. [onPlayer] hands the player out so
 * Compare can drive two of them together; it is released when the source changes or the view leaves.
 */
@Composable
fun VideoPlayer(source: String, modifier: Modifier = Modifier, height: Dp = 340.dp, onPlayer: (ExoPlayer?) -> Unit = {}) {
    val context = LocalContext.current
    val player = remember(source) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(source))
            prepare()
        }
    }
    DisposableEffect(player) {
        onPlayer(player)
        onDispose { onPlayer(null); player.release() }
    }
    AndroidView(
        factory = { PlayerView(it).apply { this.player = player; setShowNextButton(false); setShowPreviousButton(false) } },
        update = { it.player = player },
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black)
    )
}

/** `.video` placeholder from ui.jsx when there is nothing to play yet. */
@Composable
fun VideoPlaceholder(text: String) {
    Box(
        Modifier.fillMaxWidth().height(180.dp).background(BarLogColors.SegTrack, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.PlayCircle, null, tint = BarLogColors.Muted, modifier = Modifier.size(30.dp))
            Text(text, color = BarLogColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/**
 * "Record" opens the phone's camera app (no CAMERA permission needed), "Choose" opens the system
 * photo picker (no storage permission needed). Both hand back a content URI the uploader streams.
 */
class VideoSource(val record: () -> Unit, val choose: () -> Unit)

@Composable
fun rememberVideoSource(onVideo: (Uri) -> Unit): VideoSource {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val capture = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        val uri = pending?.let(Uri::parse)
        pending = null
        if (ok && uri != null) onVideo(uri)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onVideo(uri)
    }
    return VideoSource(
        record = {
            val uri = newCaptureUri(context)
            pending = uri.toString()
            capture.launch(uri)
        },
        choose = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
    )
}

private fun newCaptureUri(context: Context): Uri {
    val dir = File(context.cacheDir, "videos").apply { mkdirs() }
    // keep the cache small: recordings are uploaded straight away, so old ones can go
    dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
    val file = File(dir, "set_${System.currentTimeMillis()}.mp4")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

@Composable
fun VideoButtons(source: VideoSource, enabled: Boolean = true) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton("Record set", source.record, enabled = enabled,
            leading = { Icon(Icons.Outlined.Videocam, null, tint = BarLogColors.AccentInk, modifier = Modifier.size(18.dp)) })
        SecondaryButton("Choose video", source.choose, enabled = enabled,
            leading = { Icon(Icons.Outlined.PhotoLibrary, null, tint = BarLogColors.AccentInk, modifier = Modifier.size(18.dp)) })
    }
}

fun VideoDto?.isAnalyzing() = this != null && (status == "PROCESSING" || status == "UPLOADED")

/** Feedback from ui.jsx: count line, summary, then one row per POSITIVE/WARNING/ERROR item. */
@Composable
fun Feedback(video: VideoDto?) {
    when {
        video == null -> Text("Attach a video to this set to get form feedback.", color = BarLogColors.Muted)
        video.isAnalyzing() -> Text("Analysis usually takes a minute or two. This page updates on its own.", color = BarLogColors.Muted)
        video.status == "FAILED" -> {
            val a = video.parsedAnalysis()
            val reason = if (a?.failureReason.isNullOrBlank()) a?.summary ?: failureReasonMessage(null) else failureReasonMessage(a?.failureReason)
            Text("$reason Film again with your full body in frame and good light.", color = BarLogColors.Bad)
        }
        else -> video.parsedAnalysis()?.let { FeedbackBody(it) }
            ?: Text("No analysis details were saved for this video.", color = BarLogColors.Muted)
    }
}

@Composable
private fun FeedbackBody(a: AnalysisResult) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val hold = a.holdSeconds
        Text(
            if (hold != null) "${trimNumber(hold)}s held"
            else "${a.repsDetected ?: 0} ${if (a.repsDetected == 1) "rep" else "reps"} counted from the video" +
                (a.partialReps?.takeIf { it > 0 }?.let { " (+$it half)" } ?: ""),
            fontWeight = FontWeight.SemiBold, fontSize = 17.sp
        )
        a.summary?.let { Text(it) }
        a.items.forEach { item ->
            val (bg, bar) = when (item.type) {
                "WARNING" -> BarLogColors.WarnSoft to BarLogColors.WarnBar
                "ERROR" -> BarLogColors.BadSoft to BarLogColors.BadBar
                else -> BarLogColors.AccentSoft to BarLogColors.Accent
            }
            Row(Modifier.fillMaxWidth().background(bg, RoundedCornerShape(12.dp)).padding(12.dp)) {
                Box(Modifier.width(3.dp).height(36.dp).background(bar, RoundedCornerShape(2.dp)))
                Column(Modifier.padding(start = 10.dp)) {
                    item.t?.let { Text(it, color = BarLogColors.Muted, fontSize = 12.sp) }
                    Text(item.text, fontSize = 14.sp)
                }
            }
        }
    }
}
