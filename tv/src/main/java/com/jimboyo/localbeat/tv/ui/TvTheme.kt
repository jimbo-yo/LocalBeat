package com.jimboyo.localbeat.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object TvColors {
    val navy = Color(0xFF1B2A3A)
    val navyLight = Color(0xFF2A3D52)
    val navyDark = Color(0xFF121D28)
    val gold = Color(0xFFF2B33D)
    val text = Color(0xFFFFFFFF)
    val dim = Color(0xFFA9B4C0)
    val error = Color(0xFFFF8080)
}

@Composable
fun LocalBeatTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = TvColors.gold,
            onPrimary = TvColors.navy,
            background = TvColors.navy,
            onBackground = TvColors.text,
            surface = TvColors.navyLight,
            onSurface = TvColors.text,
        ),
        content = content,
    )
}

/** High-contrast D-pad focusable pill button for 10-foot TV viewing. */
@Composable
fun TvButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    minWidth: Dp = 132.dp,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .widthIn(min = minWidth)
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(if (focused) TvColors.gold else TvColors.navyLight)
            .border(
                width = 2.dp,
                color = if (focused) TvColors.text else Color.Transparent,
                shape = shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            color = if (focused) TvColors.navy else TvColors.text,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}
