package com.raj.aimoviestudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class SrtUtilsTest {
    @Test
    fun acceptsValidSequentialCuesIncludingBurmeseText() {
        val srt = "1\n00:00:00,000 --> 00:00:02,500\nမင်္ဂလာပါ\n\n" +
            "2\n00:00:02,500 --> 00:00:05,000\nHello world\n"
        assertNull(SrtUtils.validate(srt))
    }

    @Test
    fun rejectsInvalidMinuteAndSecondValues() {
        val srt = "1\n00:61:00,000 --> 00:61:02,000\nBad timestamp\n"
        assertNotNull(SrtUtils.validate(srt))
    }

    @Test
    fun rejectsOverlappingCues() {
        val srt = "1\n00:00:00,000 --> 00:00:03,000\nFirst\n\n" +
            "2\n00:00:02,500 --> 00:00:04,000\nSecond\n"
        assertNotNull(SrtUtils.validate(srt))
    }

    @Test
    fun rejectsOutOfOrderCueNumbers() {
        val srt = "1\n00:00:00,000 --> 00:00:01,000\nFirst\n\n" +
            "3\n00:00:01,000 --> 00:00:02,000\nThird\n"
        assertNotNull(SrtUtils.validate(srt))
    }

    @Test
    fun generatedRecapSrtIsStructurallyValid() {
        val srt = SrtUtils.makeSrt("ပထမစာကြောင်း\n\nSecond line")
        assertNull(SrtUtils.validate(srt))
        assertEquals(true, srt.contains("ပထမစာကြောင်း"))
    }

    @Test
    fun rejectsEndBeforeStart() {
        val srt = "1\n00:00:02,000 --> 00:00:01,000\nWrong order\n"
        assertNotNull(SrtUtils.validate(srt))
    }
}
