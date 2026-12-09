package com.exerciseinstructor.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.exerciseinstructor.data.ResolvedExercise
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import java.io.File

/**
 * Hybrid demo player:
 * 1. Plays local recorded/attached MP4 clip offline via Media3 ExoPlayer if present.
 * 2. Else embeds YouTube video via android-youtube-player jumping to startSeconds.
 * 3. If no video is attached yet (or YouTube fails/offline), renders a crisp coaching card
 *    with one-tap "Watch on YouTube" and "Attach Video / Record Clip".
 */
@Composable
fun ExerciseVideoPanel(
    resolved: ResolvedExercise,
    onAttachVideoClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val localPath = resolved.effectiveLocalVideoPath
    val youtubeId = resolved.effectiveYoutubeId

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(18.dp)),
        color = Color(0xFF0F1E22),
        tonalElevation = 2.dp
    ) {
        when {
            localPath != null -> {
                LocalLoopingVideoPlayer(localPath = localPath)
            }

            !youtubeId.isNullOrBlank() -> {
                var youtubeFailed by remember(youtubeId) { mutableStateOf(false) }
                if (youtubeFailed) {
                    CoachingVideoPlaceholder(
                        resolved = resolved,
                        statusNote = "Embedded video couldn't load (offline or embed disabled). Open directly in YouTube or attach a local clip.",
                        onOpenYouTube = { openYouTubeVideo(context, youtubeId, resolved.effectiveYoutubeStartSeconds) },
                        onAttachVideoClick = onAttachVideoClick
                    )
                } else {
                    EmbeddedYouTubePlayer(
                        videoId = youtubeId,
                        startSeconds = resolved.effectiveYoutubeStartSeconds,
                        onError = { youtubeFailed = true }
                    )
                }
            }

            else -> {
                CoachingVideoPlaceholder(
                    resolved = resolved,
                    statusNote = "Follow the setup & form cues below, or tap below to watch a demo on YouTube or attach your own clip.",
                    onOpenYouTube = { openYouTubeSearch(context, resolved.exercise.youtubeSearchQuery) },
                    onAttachVideoClick = onAttachVideoClick
                )
            }
        }
    }
}

@Composable
private fun EmbeddedYouTubePlayer(
    videoId: String,
    startSeconds: Int,
    onError: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current

    key(videoId, startSeconds) {
        val playerView = remember(videoId, startSeconds) {
            YouTubePlayerView(context).apply {
                addYouTubePlayerListener(object : AbstractYouTubePlayerListener() {
                    override fun onReady(youTubePlayer: YouTubePlayer) {
                        youTubePlayer.cueVideo(videoId, startSeconds.toFloat())
                    }

                    override fun onError(
                        youTubePlayer: YouTubePlayer,
                        error: PlayerConstants.PlayerError
                    ) {
                        onError()
                    }
                })
            }
        }

        DisposableEffect(lifecycleOwner, playerView) {
            lifecycleOwner.lifecycle.addObserver(playerView)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(playerView)
                playerView.release()
            }
        }

        AndroidView(
            factory = { playerView },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun LocalLoopingVideoPlayer(localPath: String) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    key(localPath) {
        val exoPlayer = remember(localPath) {
            ExoPlayer.Builder(context).build().apply {
                val uri = Uri.fromFile(File(localPath))
                setMediaItem(MediaItem.fromUri(uri))
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = true
                prepare()
            }
        }

        DisposableEffect(lifecycleOwner, exoPlayer) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> exoPlayer.pause()
                    Lifecycle.Event.ON_RESUME -> exoPlayer.play()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                exoPlayer.release()
            }
        }

        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun CoachingVideoPlaceholder(
    resolved: ResolvedExercise,
    statusNote: String,
    onOpenYouTube: () -> Unit,
    onAttachVideoClick: (() -> Unit)?
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF132A2E), Color(0xFF1B3B42), Color(0xFF0E1D21))
                )
            )
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.PlayCircle,
                contentDescription = null,
                tint = Color(0xFF2DD4BF),
                modifier = Modifier.size(38.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = resolved.exercise.equipment.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = Color(0xFF2DD4BF),
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = statusNote,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFCBD5E1),
                textAlign = TextAlign.Center,
                maxLines = 3
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onOpenYouTube,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF2DD4BF),
                        contentColor = Color(0xFF0B1F22)
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("YouTube Demo", style = MaterialTheme.typography.labelMedium)
                }
                if (onAttachVideoClick != null) {
                    OutlinedButton(
                        onClick = onAttachVideoClick,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VideoCall,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Add Clip/URL", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

fun openYouTubeSearch(context: Context, query: String) {
    val encoded = Uri.encode(query)
    val intent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("https://www.youtube.com/results?search_query=$encoded")
    ).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    runCatching { context.startActivity(intent) }
}

fun openYouTubeVideo(context: Context, videoId: String, startSeconds: Int = 0) {
    val suffix = if (startSeconds > 0) "&t=${startSeconds}s" else ""
    val intent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("https://www.youtube.com/watch?v=$videoId$suffix")
    ).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    runCatching { context.startActivity(intent) }
}
