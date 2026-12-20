package com.thatone.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val MarkerColor = Color(0xFFC5F8D6)
internal val PhotoMat = Color(0xFF172620)
private val Light = lightColorScheme(
    primary = Color(0xFF225C47),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5ECDE),
    onPrimaryContainer = Color(0xFF173B2F),
    secondary = Color(0xFF4D6156),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0EBE2),
    onSecondaryContainer = Color(0xFF243B30),
    background = Color(0xFFFBF8F1),
    surface = Color(0xFFFBF8F1),
    surfaceVariant = Color(0xFFECE9DF),
    onSurface = Color(0xFF192923),
    onBackground = Color(0xFF192923),
    onSurfaceVariant = Color(0xFF495950),
    outline = Color(0xFF69786E),
    error = Color(0xFF962D22),
    onError = Color.White,
    errorContainer = Color(0xFFFFE2DA),
    onErrorContainer = Color(0xFF641A14),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFACDEC0),
    onPrimary = Color(0xFF13392B),
    primaryContainer = Color(0xFF254C3B),
    onPrimaryContainer = Color(0xFFDCF4E5),
    secondary = Color(0xFFB9CFC0),
    onSecondary = Color(0xFF243B30),
    secondaryContainer = Color(0xFF344D41),
    onSecondaryContainer = Color(0xFFE0F2E6),
    background = Color(0xFF141E1A),
    surface = Color(0xFF141E1A),
    surfaceVariant = Color(0xFF25342D),
    onSurface = Color(0xFFF2F5ED),
    onBackground = Color(0xFFF2F5ED),
    onSurfaceVariant = Color(0xFFC1CEC4),
    outline = Color(0xFF8C9D91),
    error = Color(0xFFFFB8A8),
    onError = Color(0xFF5C180E),
    errorContainer = Color(0xFF63291E),
    onErrorContainer = Color(0xFFFFDDD4),
)
private val Type = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal,
        fontSize = 42.sp, lineHeight = 45.sp, letterSpacing = (-1.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal,
        fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.6).sp,
    ),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 21.sp),
)

@Composable
internal fun ThatOneTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = Type, content = content)
}

@Composable
internal fun Wordmark() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(34.dp).background(PhotoMat, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(20.dp)) {
                drawArc(MarkerColor, 35f, 290f, useCenter = false, style = Stroke(1.35.dp.toPx()))
                drawCircle(Color(0xFFFF9A78), 2.2.dp.toPx())
            }
        }
        Text("THAT ONE", fontSize = 13.sp, letterSpacing = 2.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun ScreenHeading(title: String, description: String, modifier: Modifier = Modifier, hero: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = if (hero) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() })
        if (description.isNotEmpty()) {
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
internal fun StatusCard(message: String, error: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(14.dp),
        color = if (error) colors.errorContainer else colors.primaryContainer,
        contentColor = if (error) colors.onErrorContainer else colors.onPrimaryContainer,
    ) {
        Text(message, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun ActionButton(label: String, action: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(action, modifier.heightIn(min = 52.dp), enabled = enabled, shape = RoundedCornerShape(15.dp)) {
        Text(label)
    }
}
