package com.endiq.turtlelauncher.ui.liquidglass

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.endiq.turtlelauncher.R
import kotlinx.coroutines.launch

/** Bảng điều khiển kính mới, được nhúng ngay trong Settings → Trình khởi chạy. */
@Composable
fun LiquidGlassSettingsPanel(
    manager: GlassPerformanceManager,
    initiallyEnabled: Boolean,
    backdrop: GlassBackdropSnapshot?,
    onEnabledChange: (Boolean) -> Unit
) {
    LiquidGlassEnvironment(manager, backdrop) {
        LiquidGlassSettingsPanelContent(manager, initiallyEnabled, onEnabledChange)
    }
}

@Composable
private fun LiquidGlassSettingsPanelContent(
    manager: GlassPerformanceManager,
    initiallyEnabled: Boolean,
    onEnabledChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val quality by manager.quality.collectAsState()
    val mode by manager.qualityMode.collectAsState()
    LaunchedEffect(manager) {
        manager.downgrades.collect { event ->
            Toast.makeText(
                context,
                context.getString(
                    R.string.liquid_glass_downgrade_notice,
                    context.getString(event.from.labelResource()),
                    context.getString(event.to.labelResource())
                ),
                Toast.LENGTH_LONG
            ).show()
        }
    }
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(initiallyEnabled) }
    val paneShape = RoundedCornerShape(26.dp)
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (enabled) {
                    Modifier.liquidGlass(
                        shape = paneShape,
                        blurRadius = 22.dp,
                        refraction = 0.28f,
                        tint = Color(0xFFB88AEF).copy(alpha = 0.13f),
                        highlightIntensity = 0.30f,
                        quality = quality
                    )
                } else {
                    Modifier.clip(paneShape)
                }
            )
            .then(if (!enabled) Modifier.padding(1.dp) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.liquid_glass_enabled_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                Text(
                    text = stringResource(R.string.liquid_glass_enabled_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = { checked ->
                    enabled = checked
                    manager.setGlassEnabled(checked)
                    onEnabledChange(checked)
                }
            )
        }

        Text(
            text = stringResource(R.string.liquid_glass_quality_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface
        )
        Text(
            text = stringResource(R.string.liquid_glass_quality_desc),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )

        qualityModeChoices().forEach { (choice, labelRes, summaryRes) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        scope.launch { manager.setQualityMode(choice) }
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = mode == choice,
                    onClick = { scope.launch { manager.setQualityMode(choice) } },
                    enabled = enabled
                )
                Column(modifier = Modifier.padding(start = 6.dp)) {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface
                    )
                    Text(
                        text = stringResource(summaryRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(
                R.string.liquid_glass_quality_current,
                stringResource(quality.labelResource())
            ),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant
        )

        val previewModifier = if (enabled) {
            Modifier.liquidGlass(
                shape = RoundedCornerShape(22.dp),
                blurRadius = 22.dp,
                refraction = 0.30f,
                tint = Color(0xFF55C982).copy(alpha = 0.18f),
                highlightIntensity = 0.42f,
                quality = quality
            )
        } else {
            Modifier
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = if (enabled) Color.Transparent else colors.surfaceVariant.copy(alpha = 0.70f),
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(previewModifier)
                    .padding(horizontal = 16.dp, vertical = 13.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = stringResource(R.string.liquid_glass_preview_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.liquid_glass_preview_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface
                    )
                    Text(
                        text = stringResource(R.string.liquid_glass_preview_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun qualityModeChoices(): List<Triple<GlassQualityMode, Int, Int>> = listOf(
    Triple(GlassQualityMode.RECOMMENDED, R.string.liquid_glass_mode_recommended, R.string.liquid_glass_mode_recommended_desc),
    Triple(GlassQualityMode.AUTO, R.string.liquid_glass_mode_auto, R.string.liquid_glass_mode_auto_desc),
    Triple(GlassQualityMode.HIGH, R.string.liquid_glass_mode_high, R.string.liquid_glass_mode_high_desc),
    Triple(GlassQualityMode.MEDIUM, R.string.liquid_glass_mode_medium, R.string.liquid_glass_mode_medium_desc),
    Triple(GlassQualityMode.LOW, R.string.liquid_glass_mode_low, R.string.liquid_glass_mode_low_desc)
)

private fun GlassQuality.labelResource(): Int = when (this) {
    GlassQuality.HIGH -> R.string.liquid_glass_mode_high
    GlassQuality.MEDIUM -> R.string.liquid_glass_mode_medium
    GlassQuality.LOW -> R.string.liquid_glass_mode_low
}
