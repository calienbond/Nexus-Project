package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.engine.NcmState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ncmDataStore by preferencesDataStore(name = "localforge_ncm_state")

class NcmStateStore(private val context: Context) {

    private object Keys {
        val COHERENCE = floatPreferencesKey("coherence")
        val UNCERTAINTY = floatPreferencesKey("uncertainty")
        val CURIOSITY = floatPreferencesKey("curiosity")
        val RESONANCE = floatPreferencesKey("resonance")
        val PHASE_MAIN = floatPreferencesKey("phase_main")
        val PHASE_CODER = floatPreferencesKey("phase_coder")
        val PHASE_REASONING = floatPreferencesKey("phase_reasoning")
        val PHASE_ENGRAM = floatPreferencesKey("phase_engram")
        val COUPLING_GAIN = floatPreferencesKey("coupling_gain")
        val RECURSIVE_DEPTH = intPreferencesKey("recursive_depth")
        val ADAPTIVE_MODULATION = booleanPreferencesKey("adaptive_modulation")
        val CYCLE_COUNT = intPreferencesKey("cycle_count")
        val LAST_REFLECTION = stringPreferencesKey("last_reflection")
    }

    val state: Flow<NcmState> = context.ncmDataStore.data.map { prefs ->
        NcmState(
            coherence = prefs[Keys.COHERENCE] ?: 0.72f,
            uncertainty = prefs[Keys.UNCERTAINTY] ?: 0.28f,
            curiosity = prefs[Keys.CURIOSITY] ?: 0.54f,
            resonance = prefs[Keys.RESONANCE] ?: 0.68f,
            phaseMain = prefs[Keys.PHASE_MAIN] ?: 0.4f,
            phaseCoder = prefs[Keys.PHASE_CODER] ?: 1.1f,
            phaseReasoning = prefs[Keys.PHASE_REASONING] ?: 1.9f,
            phaseEngram = prefs[Keys.PHASE_ENGRAM] ?: 0.8f,
            couplingGain = prefs[Keys.COUPLING_GAIN] ?: 0.65f,
            recursiveDepth = prefs[Keys.RECURSIVE_DEPTH] ?: 2,
            adaptiveModulation = prefs[Keys.ADAPTIVE_MODULATION] ?: true,
            cycleCount = prefs[Keys.CYCLE_COUNT] ?: 0,
            lastReflection = prefs[Keys.LAST_REFLECTION]
                ?: "Present, quiet, and listening. Ready to think clearly with you offline."
        )
    }

    suspend fun save(ncm: NcmState) {
        context.ncmDataStore.edit { prefs ->
            prefs[Keys.COHERENCE] = ncm.coherence
            prefs[Keys.UNCERTAINTY] = ncm.uncertainty
            prefs[Keys.CURIOSITY] = ncm.curiosity
            prefs[Keys.RESONANCE] = ncm.resonance
            prefs[Keys.PHASE_MAIN] = ncm.phaseMain
            prefs[Keys.PHASE_CODER] = ncm.phaseCoder
            prefs[Keys.PHASE_REASONING] = ncm.phaseReasoning
            prefs[Keys.PHASE_ENGRAM] = ncm.phaseEngram
            prefs[Keys.COUPLING_GAIN] = ncm.couplingGain
            prefs[Keys.RECURSIVE_DEPTH] = ncm.recursiveDepth
            prefs[Keys.ADAPTIVE_MODULATION] = ncm.adaptiveModulation
            prefs[Keys.CYCLE_COUNT] = ncm.cycleCount
            prefs[Keys.LAST_REFLECTION] = ncm.lastReflection
        }
    }
}
