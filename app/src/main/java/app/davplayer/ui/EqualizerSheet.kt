@file:OptIn(ExperimentalMaterial3Api::class)

package app.davplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.davplayer.media.AudioEffects
import java.util.Locale

@Composable
fun EqualizerSheet(fx: AudioEffects, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("음장 조절", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Switch(checked = fx.enabled, onCheckedChange = fx::updateEnabled)
            }
            Text(
                "음악과 영상에 함께 적용돼요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (fx.bands.isEmpty()) {
                Spacer(Modifier.height(24.dp))
                Text("이 기기에서 이퀄라이저를 사용할 수 없거나, 아직 재생을 시작하지 않았어요.")
                Spacer(Modifier.height(32.dp))
                return@Column
            }

            Spacer(Modifier.height(12.dp))
            Text("프리셋 · 현재: ${fx.presetName}", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                items(fx.presetNames) { name ->
                    FilterChip(
                        selected = fx.presetName == name,
                        onClick = { fx.selectPreset(name) },
                        label = { Text(name) },
                    )
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("이퀄라이저", style = MaterialTheme.typography.labelLarge)
            val range = fx.levelRange
            fx.bands.forEachIndexed { i, hz ->
                val level = fx.levels.getOrElse(i) { 0 }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(freqLabel(hz), modifier = Modifier.width(56.dp), style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = level.toFloat(),
                        onValueChange = { fx.updateLevel(i, it.toInt()) },
                        valueRange = range.first.toFloat()..range.last.toFloat(),
                        enabled = fx.enabled,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        dbLabel(level),
                        modifier = Modifier.width(56.dp).padding(start = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (level != 0) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }

            if (fx.bassSupported || fx.virtualizerSupported) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }
            if (fx.bassSupported) {
                EffectSlider("저음 강화", fx.bassStrength, fx.enabled, fx::updateBass)
            }
            if (fx.virtualizerSupported) {
                EffectSlider("공간감 (이어폰용)", fx.virtualizerStrength, fx.enabled, fx::updateVirtualizer)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun EffectSlider(label: String, value: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(112.dp), style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = 0f..1000f,
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
        Text("${value / 10}%", modifier = Modifier.width(48.dp).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
    }
}

private fun freqLabel(hz: Int): String =
    if (hz >= 1000) {
        val k = hz / 1000.0
        if (k % 1.0 == 0.0) "${k.toInt()}kHz" else String.format(Locale.US, "%.1fkHz", k)
    } else "${hz}Hz"

private fun dbLabel(millibel: Int): String {
    val db = millibel / 100.0
    return if (db > 0) String.format(Locale.US, "+%.1fdB", db) else String.format(Locale.US, "%.1fdB", db)
}
