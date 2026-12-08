package com.jimboyo.localbeat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Whether the Listening Room colours are on (else Material You): felt fields only show with them. */
val LocalRoom = staticCompositionLocalOf { true }

/** The round play/pause button: a solid disc in the play colour (brass in Listening Room). */
@Composable
fun PlayPauseButton(playing: Boolean, onClick: () -> Unit, size: Dp, iconSize: Dp, enabled: Boolean = true) {
    val icon = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow
    val play = LocalPlayColors.current
    FilledIconButton(
        onClick = onClick, enabled = enabled, modifier = Modifier.size(size),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = play.fill, contentColor = play.onFill),
    ) { Icon(icon, "Play/pause", Modifier.size(iconSize)) }
}

/** The screen's main play action: a solid pill in the play colour. */
@Composable
fun AccentPill(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val play = LocalPlayColors.current
    androidx.compose.material3.Button(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = play.fill, contentColor = play.onFill),
        contentPadding = PaddingValues(start = 16.dp, end = 22.dp),
        content = content,
    )
}

/** A thin progress line: the part played in the play colour. */
@Composable
fun ThinProgress(fraction: Float, modifier: Modifier = Modifier, height: Dp = 3.dp) {
    val track = MaterialTheme.colorScheme.outlineVariant
    val primary = LocalPlayColors.current.fill
    Canvas(modifier.fillMaxWidth().height(height)) {
        drawRect(track)
        val w = size.width * fraction.coerceIn(0f, 1f)
        if (w > 0f) drawRect(primary, size = Size(w, size.height))
    }
}

/** The seek bar: a slim track filled in the play colour up to a narrow knob in the same colour. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeekSlider(value: Float, onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val primary = LocalPlayColors.current.fill
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interaction,
        thumb = {
            SliderDefaults.Thumb(interactionSource = interaction, colors = SliderDefaults.colors(thumbColor = primary), thumbSize = androidx.compose.ui.unit.DpSize(6.dp, 22.dp))
        },
        track = { state: SliderState ->
            val track = MaterialTheme.colorScheme.outlineVariant
            Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                val r = CornerRadius(size.height / 2, size.height / 2)
                drawRoundRect(track, cornerRadius = r)
                val w = size.width * state.value.coerceIn(0f, 1f)
                if (w > 0f) drawRoundRect(primary, size = Size(w, size.height), cornerRadius = r)
            }
        },
    )
}

/** The LocalBeat mark (gold disc, navy note): the launcher icon, drawn. */
@Composable
fun LocalBeatMark(size: Dp = 24.dp) {
    Canvas(Modifier.size(size)) {
        val k = this.size.minDimension / 52f
        fun at(x: Float, y: Float) = Offset((x - 28f) * k, (y - 28f) * k)
        drawCircle(Room.brandGold, 26f * k, at(54f, 54f))
        drawCircle(Room.brandNavy, 5f * k, at(54f, 54f))
        drawRect(Room.brandNavy, at(58f, 36f), Size(4f * k, 28f * k))
        drawRect(Room.brandNavy, at(58f, 36f), Size(10f * k, 6f * k))
        drawCircle(Room.brandNavy, 7f * k, at(55f, 64f))
    }
}
