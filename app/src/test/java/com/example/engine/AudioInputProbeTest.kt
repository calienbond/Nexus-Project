package com.example.engine

import android.app.Application
import android.media.AudioFormat
import android.media.MediaRecorder
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AudioInputProbeTest {

    @Test
    fun preferredSourcesSkipsUnprocessedUnlessAdvertised() {
        val noRaw = AudioInputProbe.preferredSources(preferRaw = true, supportsUnprocessed = false)
        assertFalse(noRaw.contains(MediaRecorder.AudioSource.UNPROCESSED))
        assertEquals(MediaRecorder.AudioSource.MIC, noRaw.first())
        assertTrue(noRaw.contains(MediaRecorder.AudioSource.VOICE_RECOGNITION))

        val withRaw = AudioInputProbe.preferredSources(preferRaw = true, supportsUnprocessed = true)
        assertEquals(MediaRecorder.AudioSource.UNPROCESSED, withRaw.first())
        assertEquals(MediaRecorder.AudioSource.MIC, withRaw[1])
    }

    @Test
    fun openFirstAvailableFailsFastWhenPermissionDenied() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).denyPermissions(android.Manifest.permission.RECORD_AUDIO)

        val result = AudioInputProbe.openFirstAvailable(
            context = app,
            attempts = listOf(AudioCaptureAttempt(44_100, AudioFormat.CHANNEL_IN_MONO, false)),
            preferRaw = true
        )
        assertTrue(result is AudioOpenResult.Failed)
        val failed = result as AudioOpenResult.Failed
        assertTrue(failed.permissionDenied)
        assertTrue(failed.reason.contains("RECORD_AUDIO"))
    }

    @Test
    fun acousticModemRefusesStartWhenPermissionDenied() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).denyPermissions(android.Manifest.permission.RECORD_AUDIO)

        val modem = AcousticModemEngine(app)
        assertFalse(modem.hasMicPermission())
        modem.startListening {}
        assertFalse(modem.state.value.isListening)
        assertTrue(modem.state.value.statusNote.contains("RECORD_AUDIO"))
    }
}
