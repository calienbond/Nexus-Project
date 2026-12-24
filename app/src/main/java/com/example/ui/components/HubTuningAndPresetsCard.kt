package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.CustomEquationTuner
import com.example.engine.CustomTuningEquations
import com.example.engine.DeviceAutoTuneProfile
import com.example.engine.RolePresetCatalog
import com.example.engine.RoleTuningPreset
import com.example.engine.ThermalLevel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.util.Locale

/**
 * Unified Nexus Project Hub panel housing:
 *   1. Live hardware-probed DeviceAutoTuner readout & mmap thrash warning
 *   2. One-tap Role Preset pack (Main, Handler, Coder, Reasoner, Large 3B/4B)
 *   3. Editable on-device tuning equations with deterministic live preview
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HubTuningAndPresetsCard(
    autoTuneProfile: DeviceAutoTuneProfile?,
    customEquations: CustomTuningEquations,
    ramPressure: Float,
    thermalLevel: ThermalLevel,
    avgTokPerSec: Float,
    coherence: Float,
    allowExtendedResponses: Boolean = false,
    onToggleExtendedResponses: (Boolean) -> Unit = {},
    onApplyRolePreset: (RoleTuningPreset) -> Unit,
    onSaveCustomEquations: (CustomTuningEquations) -> Unit,
    onResetCustomEquations: () -> Unit
) {
    val accents = LocalRoleAccents.current
    var selectedPresetId by remember { mutableStateOf(RolePresetCatalog.presets.first().id) }
    var tempExpr by remember(customEquations.temperatureExpr) { mutableStateOf(customEquations.temperatureExpr) }
    var rpExpr by remember(customEquations.repeatPenaltyExpr) { mutableStateOf(customEquations.repeatPenaltyExpr) }
    var maxTokExpr by remember(customEquations.maxTokensExpr) { mutableStateOf(customEquations.maxTokensExpr) }
    var eqEnabled by remember(customEquations.enabled) { mutableStateOf(customEquations.enabled) }

    val draftEq = remember(eqEnabled, tempExpr, rpExpr, maxTokExpr) {
        CustomTuningEquations(
            enabled = eqEnabled,
            temperatureExpr = tempExpr,
            repeatPenaltyExpr = rpExpr,
            maxTokensExpr = maxTokExpr
        )
    }
    val preview = remember(draftEq, ramPressure, thermalLevel, avgTokPerSec, coherence, autoTuneProfile?.modelSizeMb, allowExtendedResponses) {
        CustomEquationTuner.evaluate(
            eq = draftEq,
            ramPressure = ramPressure,
            thermalLevel = thermalLevel,
            avgTokPerSec = avgTokPerSec,
            coherence = coherence,
            loopDetected = false,
            modelSizeMb = autoTuneProfile?.modelSizeMb ?: 0L,
            allowExtendedResponses = allowExtendedResponses
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. Live Universal Device Auto-Tuner Readout
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(
                1.dp,
                if (autoTuneProfile?.willThrashMmap == true) MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
                else accents.coder.copy(alpha = 0.45f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "UNIVERSAL DEVICE AUTO-TUNER",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accents.coder
                )
                Text(
                    text = autoTuneProfile?.summary ?: "Adapts threads, n_ctx, batch size, and history automatically as soon as any GGUF loads.",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurface
                )
                autoTuneProfile?.warning?.let { warn ->
                    Text(
                        text = warn,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Extended Response Length (up to 4096 / n_ctx)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Lifts mobile reply caps up to 4096 tokens when RAM allows; still bounded by n_ctx, free RAM, and heat.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = allowExtendedResponses,
                        onCheckedChange = onToggleExtendedResponses,
                        modifier = Modifier.testTag("extended_responses_switch")
                    )
                }
            }
        }

        // 2. One-Tap Role Presets
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, accents.main.copy(alpha = 0.42f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "ONE-TAP ROLE PRESETS",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accents.main
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    RolePresetCatalog.presets.forEach { preset ->
                        FilterChip(
                            selected = selectedPresetId == preset.id,
                            onClick = {
                                selectedPresetId = preset.id
                                onApplyRolePreset(preset)
                            },
                            label = { Text(preset.label, maxLines = 1, softWrap = false) },
                            modifier = Modifier.testTag("role_preset_${preset.id}")
                        )
                    }
                }
                val activePreset = RolePresetCatalog.presets.firstOrNull { it.id == selectedPresetId }
                if (activePreset != null) {
                    Text(
                        text = activePreset.descriptor,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 3. Editable On-Device Tuning Equations
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "EDITABLE TUNING EQUATIONS",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = accents.custom
                        )
                        Text(
                            text = "Vars: ramPressure, thermalScale, avgTokPerSec, coherence, loopDetected, modelSizeMb",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = eqEnabled,
                        onCheckedChange = { eqEnabled = it },
                        modifier = Modifier.testTag("custom_eq_switch")
                    )
                }

                OutlinedTextField(
                    value = tempExpr,
                    onValueChange = { tempExpr = it },
                    label = { Text("temperature (0.10..1.35)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("custom_eq_temp")
                )
                OutlinedTextField(
                    value = rpExpr,
                    onValueChange = { rpExpr = it },
                    label = { Text("repeat_penalty (1.02..1.30)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("custom_eq_rp")
                )
                OutlinedTextField(
                    value = maxTokExpr,
                    onValueChange = { maxTokExpr = it },
                    label = { Text(if (allowExtendedResponses) "max_tokens (128..4096)" else "max_tokens (128..2048)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("custom_eq_max_tok")
                )

                Text(
                    text = String.format(
                        Locale.US,
                        "Live preview → T=%.2f · rp=%.2f · max=%d%s",
                        preview.temperature,
                        preview.repeatPenalty,
                        preview.maxTokens,
                        preview.errorNote?.let { "  ⚠ $it" } ?: ""
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = if (preview.errorNote != null) MaterialTheme.colorScheme.error else accents.custom
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { onSaveCustomEquations(draftEq) },
                        modifier = Modifier.weight(1f).testTag("custom_eq_save_button")
                    ) {
                        Text("Save Equations", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onResetCustomEquations,
                        modifier = Modifier.weight(1f).testTag("custom_eq_reset_button")
                    ) {
                        Text("Reset", maxLines = 1)
                    }
                }
            }
        }
    }
}
