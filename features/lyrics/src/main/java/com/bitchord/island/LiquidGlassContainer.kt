package com.bitchord.island

import android.graphics.Bitmap
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.annotation.SuppressLint
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.dynamiccore.core.ui.glass.liquidGlassBackdropEffect
import com.dynamiccore.core.ui.glass.liquidPressEffect

private const val LIQUID_GLASS_TAG = "LiquidGlass"

private val LiquidGlassShader = """
    uniform shader backdrop;
    uniform float2 resolution;
    uniform float cornerRadius;
    uniform float4 tint;

    float roundedRectSdf(float2 point) {
        float2 halfSize = resolution * 0.5;
        float2 q = abs(point - halfSize) - (halfSize - cornerRadius);
        return length(max(q, float2(0.0))) +
            min(max(q.x, q.y), 0.0) - cornerRadius;
    }

    half4 main(float2 point) {
        float distance = roundedRectSdf(point);
        float2 gradient = float2(
            roundedRectSdf(point + float2(1.0, 0.0)) -
                roundedRectSdf(point - float2(1.0, 0.0)),
            roundedRectSdf(point + float2(0.0, 1.0)) -
                roundedRectSdf(point - float2(0.0, 1.0))
        );
        float2 normal = gradient / max(length(gradient), 0.0001);
        float edge = 1.0 - smoothstep(0.0, 5.0, abs(distance));
        float2 refractedPoint = point + normal * edge * 2.0;

        half4 base = backdrop.eval(refractedPoint);
        half red = backdrop.eval(refractedPoint + normal * edge * 0.65).r;
        half blue = backdrop.eval(refractedPoint - normal * edge * 0.65).b;
        half3 color = half3(red, base.g, blue);
        half luminance = dot(color, half3(0.2126, 0.7152, 0.0722));
        color = mix(half3(luminance), color, 1.2);
        color = mix(color, half3(tint.rgb), tint.a);
        return half4(color, base.a);
    }
""".trimIndent()

@Composable
fun LiquidGlassContainer(
    modifier: Modifier = Modifier,
    cover: Bitmap?,
    tintColor: Color,
    shape: Shape = RoundedCornerShape(24.dp),
    cornerRadius: androidx.compose.ui.unit.Dp = 24.dp,
    onClick: (() -> Unit)? = null,
    pressedScale: Float = 0.97f,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    val cornerRadiusPx = with(density) { cornerRadius.toPx() }
    val blurRadiusPx = with(density) { 20.dp.toPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressBoost by animateFloatAsState(
        targetValue = if (pressed) 0.08f else 0f,
        animationSpec = spring(
            dampingRatio = 0.6f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "liquidGlassPressBrightness"
    )
    val activeTint = tintColor.copy(alpha = (tintColor.alpha + pressBoost).coerceIn(0f, 1f))

    val renderEffect = remember(size, activeTint, cornerRadiusPx, blurRadiusPx) {
        createGlassRenderEffect(
            width = size.width.toFloat(),
            height = size.height.toFloat(),
            cornerRadiusPx = cornerRadiusPx,
            blurRadiusPx = blurRadiusPx,
            tintColor = activeTint
        )
    }
    val coverImage = remember(cover) {
        cover?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }?.asImageBitmap()
    }
    val borderBrush = remember(pressBoost) {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = (0.55f + pressBoost).coerceAtMost(1f)),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = (0.25f + pressBoost).coerceAtMost(1f))
            )
        )
    }

    Box(
        modifier = modifier
            .onSizeChanged { size = it }
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.liquidPressEffect(
                        onClick = onClick,
                        pressedScale = pressedScale,
                        interactionSource = interactionSource
                    )
                } else {
                    Modifier
                }
            )
            .border(1.dp, borderBrush, shape),
        contentAlignment = contentAlignment
    ) {
        if (coverImage != null) {
            Image(
                bitmap = coverImage,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { this.renderEffect = renderEffect }
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .liquidGlassBackdropEffect(tintColor)
                .background(activeTint.copy(alpha = (0.18f + pressBoost).coerceAtMost(0.5f)))
        )
        CompositionLocalProvider(LocalContentColor provides Color.White.copy(alpha = 0.96f)) {
            content()
        }
    }
}

@SuppressLint("ObsoleteSdkInt")
private fun createGlassRenderEffect(
    width: Float,
    height: Float,
    cornerRadiusPx: Float,
    blurRadiusPx: Float,
    tintColor: Color
): androidx.compose.ui.graphics.RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || width <= 0f || height <= 0f) {
        return null
    }

    val blur = AndroidRenderEffect.createBlurEffect(
        blurRadiusPx,
        blurRadiusPx,
        Shader.TileMode.CLAMP
    )
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return blur.asComposeRenderEffect()
    }

    return try {
        createAgslRenderEffect(width, height, cornerRadiusPx, tintColor, blur)
            .asComposeRenderEffect()
    } catch (exception: RuntimeException) {
        Log.e(LIQUID_GLASS_TAG, "AGSL glass effect unavailable; using blur fallback", exception)
        blur.asComposeRenderEffect()
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@SuppressLint("ObsoleteSdkInt")
private fun createAgslRenderEffect(
    width: Float,
    height: Float,
    cornerRadiusPx: Float,
    tintColor: Color,
    blur: AndroidRenderEffect
): AndroidRenderEffect {
    val shader = RuntimeShader(LiquidGlassShader).apply {
        setFloatUniform("resolution", width, height)
        setFloatUniform("cornerRadius", cornerRadiusPx)
        setFloatUniform(
            "tint",
            tintColor.red,
            tintColor.green,
            tintColor.blue,
            0.18f
        )
    }
    val glassEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "backdrop")
    return AndroidRenderEffect.createChainEffect(glassEffect, blur)
}
