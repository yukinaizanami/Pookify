package com.blazify.music.ui.screens.wrapped

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WrappedConstantsTest {

    @Test
    fun `dynamic year tracking works for 2027 2028 2029 and beyond`() {
        assertEquals(2027, WrappedConstants.year(LocalDate.of(2027, 1, 1)))
        assertEquals(2027, WrappedConstants.year(LocalDate.of(2027, 12, 5)))
        assertEquals(2028, WrappedConstants.year(LocalDate.of(2028, 1, 1)))
        assertEquals(2029, WrappedConstants.year(LocalDate.of(2029, 11, 16)))
    }

    @Test
    fun `auto phases switch smoothly between building cooking and ready`() {
        assertEquals(WrappedPhase.BUILDING, WrappedConstants.phase(LocalDate.of(2027, 1, 1)))
        assertEquals(WrappedPhase.BUILDING, WrappedConstants.phase(LocalDate.of(2027, 11, 15)))
        assertEquals(WrappedPhase.COOKING, WrappedConstants.phase(LocalDate.of(2027, 11, 16)))
        assertEquals(WrappedPhase.COOKING, WrappedConstants.phase(LocalDate.of(2027, 11, 30)))
        assertEquals(WrappedPhase.READY, WrappedConstants.phase(LocalDate.of(2027, 12, 1)))
        assertEquals(WrappedPhase.READY, WrappedConstants.phase(LocalDate.of(2027, 12, 31)))

        assertFalse(WrappedConstants.isSeason(LocalDate.of(2027, 11, 30)))
        assertTrue(WrappedConstants.isSeason(LocalDate.of(2027, 12, 1)))
        assertTrue(WrappedConstants.isSeason(LocalDate.of(2028, 12, 25)))
    }

    @Test
    fun `tracking boundaries auto playlist naming and playback url follow spec`() {
        val start2027 = WrappedConstants.trackingStart(2027)
        val end2027 = WrappedConstants.trackingEnd(2027)
        assertEquals(2027, start2027.year)
        assertEquals(1, start2027.monthValue)
        assertEquals(1, start2027.dayOfMonth)
        assertEquals(11, end2027.monthValue)
        assertEquals(15, end2027.dayOfMonth)
        assertEquals("Your Top Songs 2027", WrappedConstants.autoPlaylistName(2027))
        assertEquals("Your Top Songs 2029", WrappedConstants.autoPlaylistName(2029))
        assertEquals("https://music.youtube.com/watch?v=abc123XYZ00", WrappedConstants.youtubePlaybackUrl("abc123XYZ00"))
    }
}
