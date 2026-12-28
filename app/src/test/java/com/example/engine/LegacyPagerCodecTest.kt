package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyPagerCodecTest {

    @Test
    fun bch3121Word_verifiesValidAndDetectsFlip() {
        val word = LegacyPagerCodec.encodeBch3121Word(0x12345)
        assertTrue(LegacyPagerCodec.verifyBch3121Word(word))
        assertFalse(LegacyPagerCodec.verifyBch3121Word(word xor 0x10))
    }

    @Test
    fun pagerFrame_roundTripsAlphaNumericAndToneModes() {
        val cap = LegacyPagerCodec.deriveAnonCapcode("node-seed", nowMs = 1_700_000_000_000L)
        assertTrue(cap in 1..LegacyPagerCodec.CAPCODE_MAX)

        val alpha = LegacyPagerCodec.encodeFrame(cap, LegacyPagerCodec.PagerMode.ALPHA, "PING RELAY OK", functionBits = 2)
        val parsedAlpha = LegacyPagerCodec.decodeFrame(alpha)
        assertNotNull(parsedAlpha)
        assertEquals(cap, parsedAlpha!!.capcode)
        assertEquals(2, parsedAlpha.functionBits)
        assertEquals(LegacyPagerCodec.PagerMode.ALPHA, parsedAlpha.mode)
        assertEquals("PING RELAY OK", parsedAlpha.payload)
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations(alpha).isEmpty())

        val num = LegacyPagerCodec.encodeFrame(cap, LegacyPagerCodec.PagerMode.NUMERIC, "911-47470 abc")
        val parsedNum = LegacyPagerCodec.decodeFrame(num)
        assertNotNull(parsedNum)
        assertEquals("911-47470", parsedNum!!.payload)

        val tone = LegacyPagerCodec.encodeFrame(cap, LegacyPagerCodec.PagerMode.TONE, "ignored")
        val parsedTone = LegacyPagerCodec.decodeFrame(tone)
        assertNotNull(parsedTone)
        assertEquals("", parsedTone!!.payload)
    }

    @Test
    fun pagerFrame_rejectsTamperAndRecoversViaMajorityVote() {
        val cap = 0x05A5A
        val clean = LegacyPagerCodec.encodeFrame(cap, LegacyPagerCodec.PagerMode.ALPHA, "STORE FORWARD")
        val corrupt1 = clean.replaceFirst('S', 'X')
        val corrupt2 = clean.replaceFirst('F', 'Z')
        val corrupt3 = clean.replaceFirst('R', 'Q')

        assertNull(LegacyPagerCodec.decodeFrame(corrupt1))

        val recovered = LegacyPagerCodec.majorityVoteRecover(listOf(corrupt1, corrupt2, corrupt3))
        assertEquals(clean, recovered)
    }
}
