package com.tiagoventura.superbeatmaker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Ink {
    val bg = Color(0xFF17141F)
    val panel = Color(0xFF221E2D)
    val raised = Color(0xFF322C41)
    val line = Color(0xFF423B54)
    val text = Color(0xFFF4F1EA)
    val dim = Color(0xFFB0A8C0)
    val accent = Color(0xFFFF6B4A)
    val onAccent = Color(0xFF1D0E09)
    val ok = Color(0xFF5BD66F)
}
val Condensed = FontFamily(Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Medium), Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Bold))

@Composable fun Theme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(primary = Ink.accent, onPrimary = Ink.onAccent, background = Ink.bg, surface = Ink.panel, onSurface = Ink.text, onBackground = Ink.text, onSurfaceVariant = Ink.dim,
        surfaceContainerHigh = Ink.panel, surfaceContainerHighest = Ink.raised, surfaceVariant = Ink.raised, outline = Ink.line, secondaryContainer = Ink.raised, onSecondaryContainer = Ink.text, inverseSurface = Ink.text, inverseOnSurface = Ink.bg, inversePrimary = Color(0xFFB23A1E)),
    content = { Surface(color = Ink.bg, contentColor = Ink.text, content = content) },
)

object Ic {
    private fun i(d: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).addPath(addPathNodes(d), fill = SolidColor(Color.White)).build()
    val play = i("M7 4.5v15a1 1 0 0 0 1.5 .86l12-7.5a1 1 0 0 0 0-1.72l-12-7.5A1 1 0 0 0 7 4.5z")
    val pause = i("M6 5h4v14h-4zM14 5h4v14h-4z")
    val stop = i("M6 6h12v12h-12z")
    val start = i("M6 5h2.5v14h-2.5zM19 5.5v13l-9-6.5z")
    val mic = i("M12 14c1.66 0 3-1.34 3-3V5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zM17 11c0 2.76-2.24 5-5 5s-5-2.24-5-5H5c0 3.53 2.61 6.43 6 6.92V21h2v-3.08c3.39-.49 6-3.39 6-6.92z")
    val tune = i("M4 5h9v2H4zM17 5h3v2h-3zM14 3h2v6h-2zM4 11h3v2H4zM11 11h9v2h-9zM8 9h2v6H8zM4 17h7v2H4zM15 17h5v2h-5zM12 15h2v6h-2z")
    val volume = i("M3 9v6h4l5 5V4L7 9zM16.5 12A4.5 4.5 0 0 0 14 7.97v8.05A4.5 4.5 0 0 0 16.5 12z")
    val end = i("M15.5 5h2.5v14h-2.5zM5 5.5v13l9-6.5z")
    val loop = i("M7 7h10v3l4-4-4-4v3H5v6h2zM17 17H7v-3l-4 4 4 4v-3h12v-6h-2z")
    val undo = i("M12.5 8c-2.65 0-5.05 1-6.9 2.6L2 7v9h9l-3.62-3.62c1.39-1.16 3.16-1.88 5.12-1.88 3.54 0 6.55 2.31 7.6 5.5l2.37-.78C21.08 11.03 17.15 8 12.5 8z")
    val redo = i("M18.4 10.6C16.55 9 14.15 8 11.5 8c-4.65 0-8.58 3.03-9.96 7.22L3.9 16c1.05-3.19 4.05-5.5 7.6-5.5 1.95 0 3.73.72 5.12 1.88L13 16h9V7z")
    val search = i("M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19zM9.5 14a4.5 4.5 0 1 1 0-9 4.5 4.5 0 0 1 0 9z")
    val menu = i("M4 6h16v2h-16zM4 11h16v2h-16zM4 16h16v2h-16z")
    val back = i("M20 11H7.8l5.6-5.6L12 4l-8 8 8 8 1.4-1.4L7.8 13H20z")
    val close = i("M19 6.4L17.6 5 12 10.6 6.4 5 5 6.4 10.6 12 5 17.6 6.4 19 12 13.4 17.6 19 19 17.6 13.4 12z")
    val delete = i("M6 19a2 2 0 0 0 2 2h8a2 2 0 0 0 2-2V7H6zM19 4h-3.5l-1-1h-5l-1 1H5v2h14z")
    val copy = i("M16 1H4a2 2 0 0 0-2 2v14h2V3h12zM19 5H8a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h11a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2zM19 21H8V7h11z")
    val cut = i("M11 2h2v5h-2zM11 9.5h2v5h-2zM11 17h2v5h-2zM2 8h6v8h-6zM16 8h6v8h-6z")
    val download = i("M19 9h-4V3H9v6H5l7 7zM5 18v2h14v-2z")
    val folder = i("M10 4H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-8z")
    val add = i("M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6z")
    val minus = i("M5 11h14v2h-14z")
    val wave = i("M3 10h2v4h-2zM7 6h2v12h-2zM11 3h2v18h-2zM15 7h2v10h-2zM19 10h2v4h-2z")
}

@Composable fun IconBtn(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, on: Boolean = false, tint: Color = Ink.text, onClick: () -> Unit) {
    Box(modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Ink.accent else Color.Transparent).clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label }.alpha(if (enabled) 1f else .35f), Alignment.Center) {
        Icon(icon, null, Modifier.size(24.dp), tint = if (on) Ink.onAccent else tint)
    }
}
@Composable fun Chip(text: String, on: Boolean = false, modifier: Modifier = Modifier, color: Color = Ink.accent, label: String = text, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).background(if (on) color else Ink.raised).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }.padding(horizontal = 14.dp), Alignment.Center) {
        Text(text, color = if (on) Ink.onAccent else Ink.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable fun MainButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, solid: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) {
    val s = RoundedCornerShape(12.dp)
    Row(modifier.heightIn(min = 48.dp).alpha(if (enabled) 1f else .4f).clip(s).background(if (solid) Ink.accent else Color.Transparent).then(if (solid) Modifier else Modifier.border(1.5.dp, Ink.line, s)).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        val c = if (solid) Ink.onAccent else Ink.text
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = c)
        Text(text, color = c, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
fun clock(s: Int) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
