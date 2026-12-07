package com.yaseen.kirana.core

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val StoreColors = lightColorScheme(
    primary = Color(StoreConfig.BRAND_GREEN),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2EEE7),
    onPrimaryContainer = Color(0xFF173D32),
    secondary = Color(StoreConfig.BRAND_GOLD),
    onSecondary = Color(0xFF2E2415),
    secondaryContainer = Color(0xFFF4EBD9),
    onSecondaryContainer = Color(0xFF49391F),
    background = Color(StoreConfig.BRAND_PAPER),
    onBackground = Color(0xFF202923),
    surface = Color.White,
    onSurface = Color(0xFF202923),
    surfaceVariant = Color(0xFFF0F2EE),
    onSurfaceVariant = Color(0xFF59645D),
    outline = Color(0xFFD9E0DA),
    outlineVariant = Color(0xFFE9EDE9)
)

private val StoreShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private val StoreTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        color = Color(0xFF202923)
    ),
    titleLarge = TextStyle(
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Bold
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 23.sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold
    )
)

@Composable
fun StoreTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StoreColors,
        typography = StoreTypography,
        shapes = StoreShapes,
        content = content
    )
}
