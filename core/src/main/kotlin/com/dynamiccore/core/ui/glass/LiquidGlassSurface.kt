package com.dynamiccore.core.ui.glass

import android.content.Context
import android.util.AttributeSet
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView

class LiquidGlassSurface @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : androidx.compose.ui.platform.ComposeView(context, attrs, defStyleAttr) {

    init {
        setContent {
            LiquidGlassSurfaceContent()
        }
    }
}

@Composable
fun LiquidGlassSurfaceContent() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF000000), Color(0x80000000))
                )
            )
    )
}
