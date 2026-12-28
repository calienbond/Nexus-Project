package com.example.engine

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NexusMicProtocolTest {

    @Test
    fun formatHeardPacket_usesExactWireFormatAndSanitizes() {
        val packet = NexusMicProtocol.formatHeardPacket("node-abc|1", "hello\nworld | test   msg")
        assertEquals("NEXUS_HEARD|node-abc_1|hello world / test msg", packet)
        assertEquals(47470, NexusMicProtocol.UDP_PORT)
    }

    @Test
    fun formatHeardPacket_defaultsBlankNodeId() {
        val packet = NexusMicProtocol.formatHeardPacket("   ", "ping")
        assertEquals("NEXUS_HEARD|node|ping", packet)
    }

    @Test
    fun parseHeardPacket_parsesValidAndRejectsInvalid() {
        assertEquals(
            "node-42" to "status nominal",
            NexusMicProtocol.parseHeardPacket("NEXUS_HEARD|node-42|status nominal")
        )
        assertNull(NexusMicProtocol.parseHeardPacket("{\"type\":\"mesh\"}"))
        assertNull(NexusMicProtocol.parseHeardPacket("NEXUS_HEARD||missing id"))
        assertNull(NexusMicProtocol.parseHeardPacket("NEXUS_HEARD|node-42|   "))
        assertNull(NexusMicProtocol.parseHeardPacket("NEXUS_HEARD|no-second-pipe"))
    }

    @Test
    fun computeRetryDelayMs_preventsBusyLoopAndStopsOnPermissionError() {
        assertEquals(
            -1L,
            NexusMicProtocol.computeRetryDelayMs(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, 1)
        )
        assertEquals(
            900L,
            NexusMicProtocol.computeRetryDelayMs(SpeechRecognizer.ERROR_NO_MATCH, 5)
        )
        assertEquals(
            900L,
            NexusMicProtocol.computeRetryDelayMs(SpeechRecognizer.ERROR_SPEECH_TIMEOUT, 3)
        )

        val busy1 = NexusMicProtocol.computeRetryDelayMs(SpeechRecognizer.ERROR_RECOGNIZER_BUSY, 1)
        val busy2 = NexusMicProtocol.computeRetryDelayMs(SpeechRecognizer.ERROR_RECOGNIZER_BUSY, 2)
        val busyMax = NexusMicProtocol.computeRetryDelayMs(SpeechRecognizer.ERROR_RECOGNIZER_BUSY, 10)
        assertEquals(1_800L, busy1)
        assertEquals(3_600L, busy2)
        assertEquals(7_200L, busyMax) // 1800 * (1 shl 2)

        val net1 = NexusMicProtocol.computeRetryDelayMs(SpeechRecognizer.ERROR_NETWORK, 1)
        val netCap = NexusMicProtocol.computeRetryDelayMs(SpeechRecognizer.ERROR_NETWORK, 20)
        assertEquals(1_500L, net1)
        assertEquals(24_000L, netCap) // 1500 * (1 shl 4)
    }

    @Test
    fun formatAndParseLogLine_roundTripsEscapedCharacters() {
        val original = ListenLogEntry(
            timestampMs = 1_700_000_000_123L,
            nodeId = "node|a\\b",
            text = "line1\nline2 | path\\to\\file",
            deltaHash = "abc123",
            source = "LOCAL"
        )
        val encoded = NexusMicProtocol.formatLogLine(original)
        val decoded = NexusMicProtocol.parseLogLine(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun appendToFile_isStrictlyAppendOnly() {
        val tempFile = File.createTempFile("nexus_listen_log_test", ".txt")
        try {
            tempFile.delete() // start fresh
            val e1 = ListenLogEntry(1_000L, "node-1", "first utterance", "h1", "LOCAL")
            val e2 = ListenLogEntry(2_000L, "node-2", "second utterance", "h2", "MESH_RX")
            val e3 = ListenLogEntry(3_000L, "node-1", "third utterance", "h3", "LOCAL")

            NexusMicProtocol.appendToFile(tempFile, e1)
            NexusMicProtocol.appendToFile(tempFile, e2)
            NexusMicProtocol.appendToFile(tempFile, e3)

            val (recent, totalCount) = NexusMicProtocol.readRecentFromFile(tempFile, maxEntries = 10)
            assertEquals(3, totalCount)
            assertEquals(listOf(e3, e2, e1), recent)

            val rawLines = tempFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
            assertEquals(3, rawLines.size)
            assertTrue(rawLines[0].contains("first utterance"))
            assertTrue(rawLines[1].contains("second utterance"))
            assertTrue(rawLines[2].contains("third utterance"))
        } finally {
            tempFile.delete()
        }
    }
}
