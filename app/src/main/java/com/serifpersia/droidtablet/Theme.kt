package com.serifpersia.droidtablet

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

object DT {
    val Bg = Color(0xFF140D1E)
    val Surface = Color(0xFF231532)
    val SurfaceHigh = Color(0xFF2E1B42)
    val Border = Color(0xFF4A2B66)
    val Pink = Color(0xFFF472B6)
    val PinkDeep = Color(0xFFDB2777)
    val PinkSoft = Color(0xFFFFB3D5)
    val Text = Color(0xFFFFFFFF)
    val Muted = Color(0xFFC9A9E0)
}

private val scheme = darkColorScheme(
    primary = DT.Pink,
    onPrimary = DT.Text,
    secondary = DT.PinkSoft,
    background = DT.Bg,
    onBackground = DT.Text,
    surface = DT.Surface,
    onSurface = DT.Text,
    surfaceVariant = DT.SurfaceHigh,
    onSurfaceVariant = DT.Muted,
    outline = DT.Border,
)

@Composable
fun DroidTabletTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalTextSelectionColors provides TextSelectionColors(
                handleColor = DT.Pink,
                backgroundColor = DT.Pink.copy(alpha = 0.4f),
            )
        ) {
            content()
        }
    }
}
