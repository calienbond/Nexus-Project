package com.example.ui.components

import com.example.data.model.EngramEntity
import com.example.data.model.GgufModelEntity
import com.example.engine.AgentCapability
import com.example.engine.AgentEcosystemState
import com.example.engine.MeshWatchdogState
import com.example.engine.PowerPrivacyMode
import com.example.engine.StationaryAiNode

/**
 * Bundled UI state + callbacks for the Watchdog, AI Partners permissions/actions,
 * shared AI Memory Search/Diff, full ecosystem context feeding, and stationary
 * AI compute nodes on the Globe. Keeps Compose methods well below the 64 KB JVM limit.
 */
data class EcosystemUiBundle(
    val watchdogState: MeshWatchdogState = MeshWatchdogState(),
    val agentEcosystem: AgentEcosystemState = AgentEcosystemState(),
    val models: List<GgufModelEntity> = emptyList(),
    val engrams: List<EngramEntity> = emptyList(),
    val stationaryAiNodes: List<StationaryAiNode> = emptyList(),
    val onRunWatchdogNow: () -> Unit = {},
    val onToggleWatchdogEnabled: (Boolean) -> Unit = {},
    val onToggleWatchdogAutoApply: (Boolean) -> Unit = {},
    val onSelectPowerPrivacyMode: (PowerPrivacyMode) -> Unit = {},
    val onToggleAgentCapability: (roleKey: String, cap: AgentCapability) -> Unit = { _, _ -> },
    val onGrantAllAgentCapabilities: (roleKey: String) -> Unit = {},
    val onRevertAgentAction: (recordId: String) -> Unit = {},
    val onApproveAgentAction: (recordId: String) -> Unit = {},
    val onToggleEngramPin: (EngramEntity) -> Unit = {},
    val onDeleteEngram: (EngramEntity) -> Unit = {},
    val onFeedFullContextToChat: (rolePrefix: String) -> Unit = {},
    val onSendTextToAiChat: (String) -> Unit = {},
    val onRegisterStationaryAiNode: (label: String, endpoint: String, modelTag: String, geohash: String) -> Unit = { _, _, _, _ -> },
    val onToggleStationaryAiConnected: (id: String) -> Unit = {},
    val onRemoveStationaryAiNode: (id: String) -> Unit = {}
)
