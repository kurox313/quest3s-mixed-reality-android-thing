package io.github.kurox313.roomtop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Dark glass look. Panels are see-through so the room shows around them. */
@Composable
fun RoomtopTheme(accent: Long, content: @Composable () -> Unit) {
    val accentColor = Color(accent.toInt())
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = accentColor,
            onPrimary = Color.White,
            secondary = accentColor,
            surface = Color(0xCC1C1E26),
            onSurface = Color.White,
            surfaceVariant = Color(0x33FFFFFF),
            onSurfaceVariant = Color(0xDDFFFFFF),
            background = Color.Transparent,
            onBackground = Color.White,
        ),
        content = content,
    )
}

val accentChoices = listOf(
    0xFF7AA7FFL, // sky
    0xFF9E8CFFL, // lavender
    0xFF5ED6B0L, // mint
    0xFFFFB86BL, // amber
    0xFFFF7A9CL, // rose
    0xFFE8E8E8L, // silver
)
