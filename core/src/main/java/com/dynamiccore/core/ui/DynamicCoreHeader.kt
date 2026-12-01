package com.dynamiccore.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.dynamiccore.core.ui.glass.LiquidGlassPreset
import com.dynamiccore.core.ui.glass.LiquidGlassSurface

@Composable
fun DynamicCoreHeader(
    title: String,
    subtitle: String,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    titleColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 12.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
    modifier = Modifier.weight(1f),
    verticalArrangement = Arrangement.spacedBy(2.dp)
) {
    Text(
        text = title, 
        style = MaterialTheme.typography.headlineSmall, 
        color = titleColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
    Text(
        text = subtitle, 
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

        LiquidGlassSurface(
            modifier = Modifier.size(44.dp),
            shape = CircleShape,
            preset = LiquidGlassPreset.FloatingGlass,
            onClick = onOpenSettings
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "Impostazioni",
                tint = Color.White
            )
        }
    }
}
