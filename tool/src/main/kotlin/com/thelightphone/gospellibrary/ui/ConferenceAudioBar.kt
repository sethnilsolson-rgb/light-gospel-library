package com.thelightphone.gospellibrary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.thelightphone.gospellibrary.data.ConferenceAudioController
import com.thelightphone.gospellibrary.data.ConferenceAudioUiState
import com.thelightphone.sdk.ui.LightIcon
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.lightClickable

/**
 * Compact, native Light Phone III audio player bar for General Conference talks.
 *
 * Supports streaming with disk caching, optional offline MP3 saving, speed cycling,
 * ±15s skip, scrubbable progress line, and previous/next talk queue controls.
 */
@Composable
fun ConferenceAudioBar(
    state: ConferenceAudioUiState,
    showTitleRow: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipBack15: () -> Unit,
    onSkipForward15: () -> Unit,
    onPreviousTalk: () -> Unit,
    onNextTalk: () -> Unit,
    onSeekToFraction: (Float) -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleSaveOffline: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    showOpenTalkHint: Boolean = false,
    onOpenActiveTalk: (() -> Unit)? = null,
) {
    val fg = LightThemeTokens.colors.content
    val bg = LightThemeTokens.colors.background
    val canSeek = state.durationMs > 0L
    val progress = if (canSeek) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    var trackWidthPx by remember { mutableIntStateOf(0) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(bg)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        HorizontalDivider(
            color = fg.copy(alpha = 0.35f),
            thickness = 1.dp,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            if (showTitleRow && state.activeTitle.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .let { base ->
                            if (onOpenActiveTalk != null) {
                                base.lightClickable(onClick = onOpenActiveTalk)
                            } else {
                                base
                            }
                        }
                        .padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        LightText(
                            text = state.activeTitle,
                            variant = LightTextVariant.Detail,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.activeSpeaker.isNotBlank()) {
                            LightText(
                                text = state.activeSpeaker,
                                variant = LightTextVariant.Superfine,
                                lighten = true,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (showOpenTalkHint && onOpenActiveTalk != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .border(
                                    width = 1.dp,
                                    color = fg.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(4.dp),
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            LightText(
                                text = "Read",
                                variant = LightTextVariant.Superfine,
                            )
                        }
                    }
                }
            }

            // Scrubbable monochrome progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp)
                    .onSizeChanged { trackWidthPx = it.width }
                    .pointerInput(canSeek, trackWidthPx) {
                        if (!canSeek || trackWidthPx <= 0) return@pointerInput
                        detectTapGestures { offset ->
                            onSeekToFraction((offset.x / trackWidthPx.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    .pointerInput(canSeek, trackWidthPx) {
                        if (!canSeek || trackWidthPx <= 0) return@pointerInput
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            onSeekToFraction((change.position.x / trackWidthPx.toFloat()).coerceIn(0f, 1f))
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(fg.copy(alpha = 0.22f), RoundedCornerShape(2.dp)),
                )
                if (progress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceAtLeast(0.015f))
                            .height(3.dp)
                            .background(fg, RoundedCornerShape(2.dp)),
                    )
                }
            }

            // Status / time + speed + offline save + close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val statusText = when {
                    state.errorMessage != null -> state.errorMessage
                    state.isPreparing || (state.isBuffering && state.durationMs <= 0L) -> "Loading audio..."
                    canSeek -> "${ConferenceAudioController.formatAudioTime(state.positionMs)} / ${ConferenceAudioController.formatAudioTime(state.durationMs)}"
                    else -> "${ConferenceAudioController.formatAudioTime(state.positionMs)} / --:--"
                }
                LightText(
                    text = statusText,
                    variant = LightTextVariant.Superfine,
                    monospace = state.errorMessage == null && !state.isPreparing && !(state.isBuffering && state.durationMs <= 0L),
                    lighten = state.errorMessage == null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                Spacer(modifier = Modifier.width(6.dp))

                // Speed cycle pill
                Box(
                    modifier = Modifier
                        .border(
                            width = 1.dp,
                            color = fg.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(4.dp),
                        )
                        .lightClickable(onClick = onCycleSpeed)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LightText(
                        text = ConferenceAudioController.formatPlaybackSpeed(state.speed),
                        variant = LightTextVariant.Superfine,
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Save offline pill
                val saveLabel = when {
                    state.isCurrentDownloadingOffline -> "Saving..."
                    state.isCurrentSavedOffline -> "Saved"
                    else -> "Save"
                }
                val isSaved = state.isCurrentSavedOffline && !state.isCurrentDownloadingOffline
                Box(
                    modifier = Modifier
                        .background(
                            color = if (isSaved) fg else Color.Transparent,
                            shape = RoundedCornerShape(4.dp),
                        )
                        .border(
                            width = 1.dp,
                            color = fg.copy(alpha = if (isSaved) 0.9f else 0.55f),
                            shape = RoundedCornerShape(4.dp),
                        )
                        .lightClickable(onClick = onToggleSaveOffline)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LightText(
                        text = saveLabel,
                        variant = LightTextVariant.Superfine,
                        color = if (isSaved) bg else fg,
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Close / stop button
                Box(
                    modifier = Modifier
                        .lightClickable(onClick = onClose)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LightIcon(
                        icon = LightIcons.CLOSE,
                        size = 1.15f,
                        contentDescription = "Close audio player",
                    )
                }
            }

            // Native Light SDK transport controls row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .alpha(if (state.hasPrevious) 1f else 0.35f)
                        .lightClickable(onClick = onPreviousTalk),
                    contentAlignment = Alignment.Center,
                ) {
                    LightIcon(
                        icon = LightIcons.REWIND,
                        size = 1.65f,
                        contentDescription = "Previous talk",
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .alpha(if (canSeek) 1f else 0.35f)
                        .let { if (canSeek) it.lightClickable(onClick = onSkipBack15) else it },
                    contentAlignment = Alignment.Center,
                ) {
                    LightIcon(
                        icon = LightIcons.SKIP_BACKWARD_FIFTEEN,
                        size = 1.85f,
                        contentDescription = "Skip back 15 seconds",
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .lightClickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    LightIcon(
                        icon = if (state.isPlaying) LightIcons.PAUSE else LightIcons.PLAY,
                        size = 2.0f,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .alpha(if (canSeek) 1f else 0.35f)
                        .let { if (canSeek) it.lightClickable(onClick = onSkipForward15) else it },
                    contentAlignment = Alignment.Center,
                ) {
                    LightIcon(
                        icon = LightIcons.SKIP_FORWARD_FIFTEEN,
                        size = 1.85f,
                        contentDescription = "Skip forward 15 seconds",
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .alpha(if (state.hasNext) 1f else 0.35f)
                        .let { if (state.hasNext) it.lightClickable(onClick = onNextTalk) else it },
                    contentAlignment = Alignment.Center,
                ) {
                    LightIcon(
                        icon = LightIcons.FAST_FORWARD,
                        size = 1.65f,
                        contentDescription = "Next talk",
                    )
                }
            }
        }
    }
}
