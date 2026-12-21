package com.yaseen.kirana.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val StoreColors = lightColorScheme(
    primary = Color(StoreConfig.BRAND_GREEN),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE4EFE7),
    onPrimaryContainer = Color(0xFF163D2A),
    secondary = Color(StoreConfig.BRAND_GOLD),
    onSecondary = Color(0xFF352B1A),
    secondaryContainer = Color(0xFFF5EBD7),
    onSecondaryContainer = Color(0xFF4D3A1F),
    background = Color(StoreConfig.BRAND_PAPER),
    onBackground = Color(0xFF202923),
    surface = Color.White,
    onSurface = Color(0xFF202923),
    surfaceVariant = Color(0xFFF1F4EF),
    onSurfaceVariant = Color(0xFF58665B),
    outline = Color(0xFFD8E0D6),
    outlineVariant = Color(0xFFE8EDE6)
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
    titleSmall = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodySmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold
    ),
    labelMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium
    )
)


/**
 * Premium store surface shared by Customer and Admin.
 * Combines restrained skeuomorphic depth, a soft neumorphic highlight and
 * a translucent-looking top edge without requiring blur or heavy rendering.
 */
@Composable
fun StorePremiumSurface(
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(20.dp),
    content: @Composable () -> Unit
) {
    val motion = LocalStoreMotion.current
    val shadowDepth = when (motion.tier) {
        StoreMotionTier.LIGHT -> 5.dp
        StoreMotionTier.BALANCED -> 8.dp
        StoreMotionTier.RICH -> 10.dp
    }
    Box(
        modifier = modifier
            .shadow(shadowDepth, shape, clip = false)
            .clip(shape)
            .background(
                brush = androidx.compose.ui.graphics.Brush.linearGradient(
                    colors = listOf(Color(0xFFFFFFFF), Color(0xFFFAFCF8), Color(0xFFF0F5EF))
                ),
                shape = shape
            )
            .border(1.dp, Color(0xFFDFE8DE), shape)
    ) {
        content()
    }
}

@Composable
fun StoreGlassSurface(
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(18.dp),
    content: @Composable () -> Unit
) {
    val motion = LocalStoreMotion.current
    val shadowDepth = when (motion.tier) {
        StoreMotionTier.LIGHT -> 6.dp
        StoreMotionTier.BALANCED -> 9.dp
        StoreMotionTier.RICH -> 11.dp
    }
    Box(
        modifier = modifier
            .shadow(shadowDepth, shape, clip = false)
            .clip(shape)
            .background(
                brush = androidx.compose.ui.graphics.Brush.linearGradient(
                    colors = listOf(Color(0xF7FFFFFF), Color(0xEFFFFFFF), Color(0xEAF0F5EF))
                ),
                shape = shape
            )
            .border(1.dp, Color(0xD6FFFFFF), shape)
    ) {
        content()
    }
}

enum class StoreMotionTier { LIGHT, BALANCED, RICH }

data class StoreMotionSpec(
    val tier: StoreMotionTier,
    val entranceDurationMs: Int,
    val reducedMotion: Boolean
)

val LocalStoreMotion = compositionLocalOf {
    StoreMotionSpec(StoreMotionTier.BALANCED, 160, false)
}

/**
 * A conservative startup capability check shared by Customer and Admin.
 * It never changes business logic; it only selects the cost of visual motion.
 */
private fun detectStoreMotion(context: Context): StoreMotionSpec {
    val memory = android.app.ActivityManager.MemoryInfo()
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    manager?.getMemoryInfo(memory)
    // maxMemory() is the app heap limit, not physical RAM; using it as a fallback
    // incorrectly classifies many otherwise capable devices as LIGHT.
    val totalRam = memory.totalMem.takeIf { it > 0L }
    val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    val refreshRate = runCatching {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.refreshRate
    }.getOrDefault(60f)
    val animationScale = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f)
    val transitionScale = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
    }.getOrDefault(1f)
    val windowScale = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.WINDOW_ANIMATION_SCALE, 1f)
    }.getOrDefault(1f)
    val reducedMotion = animationScale <= 0f || transitionScale <= 0f || windowScale <= 0f
    val powerSaveMode = runCatching {
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
    }.getOrDefault(false)
    val isLowRamDevice = runCatching {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT && manager?.isLowRamDevice == true
    }.getOrDefault(false)
    val tier = when {
        memory.lowMemory || isLowRamDevice || powerSaveMode || (totalRam != null && totalRam < 3_500_000_000L) || cores <= 4 -> StoreMotionTier.LIGHT
        totalRam != null && totalRam >= 7_500_000_000L && cores >= 8 && refreshRate >= 90f -> StoreMotionTier.RICH
        else -> StoreMotionTier.BALANCED
    }
    val duration = when {
        reducedMotion -> 0
        tier == StoreMotionTier.LIGHT -> 100
        tier == StoreMotionTier.RICH -> 220
        else -> 160
    }
    return StoreMotionSpec(tier, duration, reducedMotion)
}

@Composable
fun StoreScreenEntrance(content: @Composable () -> Unit) {
    val motion = LocalStoreMotion.current
    val enter = if (motion.reducedMotion) {
        EnterTransition.None
    } else {
        fadeIn(animationSpec = tween(motion.entranceDurationMs)) +
            slideInVertically(
                initialOffsetY = { fullHeight -> fullHeight / 36 },
                animationSpec = tween(motion.entranceDurationMs)
            )
    }
    AnimatedVisibility(visible = true, modifier = Modifier.fillMaxSize(), enter = enter) {
        content()
    }
}

@Composable
fun StoreTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val motion = remember(context) { runCatching { detectStoreMotion(context) }.getOrDefault(StoreMotionSpec(StoreMotionTier.LIGHT, 0, true)) }
    CompositionLocalProvider(LocalStoreMotion provides motion) {
        MaterialTheme(
            colorScheme = StoreColors,
            typography = StoreTypography,
            shapes = StoreShapes,
            content = content
        )
    }
}
