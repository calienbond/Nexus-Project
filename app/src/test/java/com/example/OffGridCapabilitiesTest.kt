package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.GgufModelEntity
import com.example.data.model.ModelRole
import com.example.engine.OfflineMathEngine
import com.example.engine.SelfTuningEngine
import com.example.engine.SelfTuningState
import com.example.engine.TankTuningProfile
import com.example.engine.VoiceChannelEngine
import com.example.engine.VoiceModPreset
import com.example.forge.VisualCategory
import com.example.forge.VisualMemoryEngine
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OffGridCapabilitiesTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        File(app.filesDir, "visual_library").deleteRecursively()
        File(app.cacheDir, "test_leaf.jpg").delete()
        File(app.cacheDir, "test_copper.jpg").delete()
    }

    @Test
    fun offlineMathEngineEvaluatesSimpleAndComplexMath() {
        assertTrue(OfflineMathEngine.looksLikeMathQuery("@math 2+2"))
        assertTrue(OfflineMathEngine.looksLikeMathQuery("solve 1,-3,2"))
        assertTrue(OfflineMathEngine.looksLikeMathQuery("2*(3+4)^2"))
        assertFalse(OfflineMathEngine.looksLikeMathQuery("Tell me a story about electricity"))

        assertEquals("110", OfflineMathEngine.evaluate("2*(3+4)^2 + sqrt(144)").output)
        assertTrue(OfflineMathEngine.evaluate("solve 1, -3, 2").output.contains("2"))
        assertTrue(OfflineMathEngine.evaluate("solve 1, 2, 5").output.contains("i")) // complex roots
        assertTrue(OfflineMathEngine.evaluate("diff x^3 x=2").output.contains("12"))
        assertTrue(OfflineMathEngine.evaluate("integrate sin(x) 0..pi").output.contains("2"))
        assertTrue(OfflineMathEngine.evaluate("stats 2,4,6,8").output.contains("mean=5"))
        assertTrue(OfflineMathEngine.evaluate("base 0xFF").output.contains("DEC=255"))
        assertTrue(OfflineMathEngine.evaluate("ohm V=12 R=4").output.contains("I=3A"))
        assertTrue(OfflineMathEngine.evaluate("lorentz 0.8660254").output.contains("γ = 2"))
        assertTrue(OfflineMathEngine.evaluate("convert 100 c f").output.contains("212"))
    }

    @Test
    fun visualMemoryEngineLearnsAndMatchesBotanicalColorSignature() = runTest {
        val leafBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(34, 160, 48))
        }
        val leafFile = File(app.cacheDir, "test_leaf.jpg")
        FileOutputStream(leafFile).use { leafBmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }

        val copperBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(190, 95, 45))
        }
        val copperFile = File(app.cacheDir, "test_copper.jpg")
        FileOutputStream(copperFile).use { copperBmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }

        val savedLeaf = VisualMemoryEngine.saveSpecimen(app, leafFile.absolutePath, "Mint Leaf", VisualCategory.PLANT, "Square stem").getOrThrow()
        VisualMemoryEngine.saveSpecimen(app, copperFile.absolutePath, "Copper Bus", VisualCategory.HARDWARE, "12V rail").getOrThrow()

        assertTrue(savedLeaf.signature.excessGreenIndex > 0.25f)

        val reloaded = VisualMemoryEngine.loadSpecimens(app)
        assertEquals(2, reloaded.size)

        val querySig = VisualMemoryEngine.computeSignature(leafBmp)
        val matches = VisualMemoryEngine.findMatches(querySig, reloaded)
        assertEquals("Mint Leaf", matches.first().specimen.label)
        assertTrue(matches.first().similarityPercent >= 85)

        leafBmp.recycle()
        copperBmp.recycle()
    }

    @Test
    fun selfTuningTankAdaptsToRamAndThroughput() {
        val eco = SelfTuningEngine.recordMeasurement(SelfTuningState(), tokensPerSec = 10f, availableRamMb = 1100L)
        assertEquals(TankTuningProfile.OFFGRID_ECO, eco.profile)

        val burst = SelfTuningEngine.recordMeasurement(SelfTuningState(), tokensPerSec = 3.2f, availableRamMb = 3000L)
        assertEquals(TankTuningProfile.SPEED_BURST, burst.profile)

        val model = GgufModelEntity(
            id = "m1",
            displayName = "TestModel",
            fileName = "test.gguf",
            filePath = "/tmp/test.gguf",
            fileSizeBytes = 100L,
            role = ModelRole.MAIN.key,
            contextLength = 4096
        )
        val tunedLowRam = SelfTuningEngine.applyProfileToModel(model, TankTuningProfile.DEEP_PRECISION, availableRamMb = 1200L)
        assertEquals(1024, tunedLowRam.contextLength)
    }

    @Test
    fun voiceEngineAppliesModulationPresetsAndClampsBounds() {
        val voice = VoiceChannelEngine(app)
        voice.selectModPreset(VoiceModPreset.DEEP_SYNTH)
        assertEquals(0.72f, voice.state.value.pitch, 0.001f)
        voice.setPitch(5.0f)
        assertEquals(1.65f, voice.state.value.pitch, 0.001f)
        voice.setSpeechRate(0.1f)
        assertEquals(0.60f, voice.state.value.speechRate, 0.001f)
        voice.release()
    }

    @Test
    fun scalarCouplingBusAdaptsBudgetAndTemperatureLightweight() {
        val lowRam = com.example.engine.ScalarCouplingBus.compute(
            ncm = com.example.engine.NcmState(coherence = 0.8f, resonance = 0.7f),
            ram = com.example.engine.RamTelemetry(availableMb = 700L, totalMb = 4000L),
            avgTokensPerSec = 4f,
            isGenerating = true,
            isVoiceActive = false
        )
        assertTrue(lowRam.ramPressure > 0.78f)
        assertEquals(0.55f, lowRam.contextBudgetScale, 0.001f)
        val nudgedTemp = com.example.engine.ScalarCouplingBus.coupledTemperature(0.7f, lowRam)
        assertTrue(nudgedTemp in 0.1f..1.35f)
    }
}
