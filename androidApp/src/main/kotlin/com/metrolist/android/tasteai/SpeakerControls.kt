/**
 * Music AI (fork of Metrolist) — controls for the speaker the Pi is playing on (e.g. Jarvis)
 * Licensed under GPL-3.0
 */

package com.metrolist.android.tasteai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.musicai_next
import com.metrolist.shared.generated.resources.musicai_pause
import com.metrolist.shared.generated.resources.musicai_play
import com.metrolist.shared.generated.resources.musicai_previous
import com.metrolist.shared.generated.resources.musicai_speaker_play_here
import com.metrolist.shared.generated.resources.musicai_speaker_playing_on
import com.metrolist.shared.generated.resources.musicai_speaker_stop
import com.metrolist.shared.ui.icons.MetrolistIcons
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** "Playing on Jarvis" with previous / pause / next. Nothing when no speaker is playing. */
@Composable
fun SpeakerControls(
    textColor: Color,
    modifier: Modifier = Modifier,
    showTakeBack: Boolean = false,
    onTakenBack: () -> Unit = {},
) {
    val sync = MusicAi.deviceSync.collectAsState().value ?: return
    val session = sync.speakerSession.collectAsState().value ?: return
    val scope = rememberCoroutineScope()
    fun control(action: String) {
        scope.launch { sync.controlSpeaker(action) }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(Res.string.musicai_speaker_playing_on, session.device),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        session.track?.let { track ->
            Text(
                text = listOf(track.title, track.artists.joinToString(", ")).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        session.error?.let {
            Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 2)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = { control("previous") }) {
                Icon(MetrolistIcons.Rounded.SkipPrevious, stringResource(Res.string.musicai_previous), tint = textColor)
            }
            IconButton(onClick = { control(if (session.playing) "pause" else "resume") }) {
                Icon(
                    if (session.playing) MetrolistIcons.Rounded.Pause else MetrolistIcons.Rounded.PlayArrow,
                    stringResource(if (session.playing) Res.string.musicai_pause else Res.string.musicai_play),
                    tint = textColor,
                )
            }
            IconButton(onClick = { control("next") }) {
                Icon(MetrolistIcons.Rounded.SkipNext, stringResource(Res.string.musicai_next), tint = textColor)
            }
            if (showTakeBack) {
                TextButton(onClick = {
                    scope.launch {
                        sync.continueFromSpeaker()
                        onTakenBack()
                    }
                }) { Text(stringResource(Res.string.musicai_speaker_play_here)) }
                TextButton(onClick = { control("stop") }) { Text(stringResource(Res.string.musicai_speaker_stop)) }
            }
        }
    }
}
