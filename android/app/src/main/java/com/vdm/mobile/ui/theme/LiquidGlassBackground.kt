package com.vdm.mobile.ui.theme

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val AETHER_LIQUID_AGSL = """
uniform float2 uResolution;
uniform float uTime;
uniform half4 uBg;
uniform half4 uAccent;
uniform half4 uSecondary;
uniform float uLightMode;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uResolution, float2(1.0));
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.5);

    float t = uTime * 0.22;
    float2 c1 = float2(sin(t * 1.1) * 0.28, cos(t * 0.85) * 0.26 - 0.14);
    float2 c2 = float2(cos(t * 0.75) * 0.34, sin(t * 0.95) * 0.28 + 0.18);
    float2 c3 = float2(sin(t * 0.6 + 2.0) * 0.24, cos(t * 0.7 + 1.1) * 0.24);

    float d1 = length(p - c1);
    float d2 = length(p - c2);
    float d3 = length(p - c3);

    float glow1 = exp(-d1 * d1 * 4.2);
    float glow2 = exp(-d2 * d2 * 3.6);
    float ribbon = exp(-abs(sin(p.x * 3.2 + p.y * 2.1 + t * 1.4)) * 5.0) * exp(-d3 * d3 * 2.4);

    float intensity = mix(0.20, 0.14, uLightMode);
    half3 col = uBg.rgb;
    col = mix(col, uAccent.rgb, half(glow1 * intensity));
    col = mix(col, uSecondary.rgb, half(glow2 * intensity * 0.85));
    col = mix(col, mix(uAccent.rgb, uSecondary.rgb, half(0.5)), half(ribbon * intensity * 0.45));

    // Subtle optical vignette
    float vig = smoothstep(1.15, 0.25, length(p));
    col *= half(mix(0.88, 1.0, vig));
    return half4(col, 1.0);
}
"""

@Composable
fun LiquidGlassBackground(modifier: Modifier = Modifier) {
    val colors = LocalAetherColors.current
    val transition = rememberInfiniteTransition(label = "aether_bg")
    val time by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI * 4.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 36_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "aether_time"
    )

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember {
            runCatching { RuntimeShader(AETHER_LIQUID_AGSL) }.getOrNull()
        }
        if (shader != null) {
            Canvas(modifier = modifier.fillMaxSize()) {
                shader.setFloatUniform("uResolution", size.width, size.height)
                shader.setFloatUniform("uTime", time)
                shader.setFloatUniform("uBg", colors.bg.red, colors.bg.green, colors.bg.blue, 1f)
                shader.setFloatUniform("uAccent", colors.accent.red, colors.accent.green, colors.accent.blue, 1f)
                shader.setFloatUniform(
                    "uSecondary",
                    colors.accentSecondary.red,
                    colors.accentSecondary.green,
                    colors.accentSecondary.blue,
                    1f
                )
                shader.setFloatUniform("uLightMode", if (colors.isDark) 0f else 1f)
                drawRect(brush = ShaderBrush(shader))
            }
            return
        }
    }

    // Smooth Canvas multi-orb optical ambient fallback for Android 8–12
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = colors.bg)
        val w = size.width
        val h = size.height
        val alpha1 = if (colors.isDark) 0.18f else 0.14f
        val alpha2 = if (colors.isDark) 0.14f else 0.11f

        val cx1 = w * (0.5f + 0.24f * sin(time * 0.22f))
        val cy1 = h * (0.28f + 0.14f * cos(time * 0.18f))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.accent.copy(alpha = alpha1), Color.Transparent),
                center = Offset(cx1, cy1),
                radius = w * 0.85f
            ),
            radius = w * 0.85f,
            center = Offset(cx1, cy1)
        )

        val cx2 = w * (0.5f + 0.26f * cos(time * 0.16f))
        val cy2 = h * (0.72f + 0.14f * sin(time * 0.20f))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.accentSecondary.copy(alpha = alpha2), Color.Transparent),
                center = Offset(cx2, cy2),
                radius = w * 0.9f
            ),
            radius = w * 0.9f,
            center = Offset(cx2, cy2)
        )
    }
}
