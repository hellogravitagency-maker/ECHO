package com.spotify.clone

import com.spotify.clone.core.lyrics.LrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsLrcParserUnitTest {

    @Test
    fun `standard lines, sorting and fraction widths`() {
        val r = LrcParser.parse("[00:10.5]ten\n[00:05.25]five\n[01:00.125]sixty\n[00:20]twenty")
        assertEquals(listOf(5_250L, 10_500L, 20_000L, 60_125L), r.lines.map { it.timestampMs })
        assertEquals(listOf("five", "ten", "twenty", "sixty"), r.lines.map { it.words })
    }

    @Test
    fun `multiple timestamps repeat the text`() {
        val r = LrcParser.parse("[00:10.00][00:45.00]la la test\n[00:22.00]other line")
        assertEquals(3, r.lines.size)
        assertEquals(listOf(10_000L, 22_000L, 45_000L), r.lines.map { it.timestampMs })
        assertEquals("la la test", r.lines[2].words)
    }

    @Test
    fun `offset tag shifts lines earlier when positive and is reported`() {
        val r = LrcParser.parse("[offset:+500]\n[00:10.00]line one\n[00:02.00]line zero")
        assertEquals(500L, r.offsetMs)
        assertEquals(1_500L, r.lines[0].timestampMs)
        assertEquals(9_500L, r.lines[1].timestampMs)
        val raw = LrcParser.parse("[offset:+500]\n[00:10.00]line one", applyOffset = false)
        assertEquals(10_000L, raw.lines[0].timestampMs)
        val neg = LrcParser.parse("[offset:-300]\n[00:01.00]line one")
        assertEquals(1_300L, neg.lines[0].timestampMs)
        val clamped = LrcParser.parse("[offset:5000]\n[00:01.00]line one")
        assertEquals(0L, clamped.lines[0].timestampMs)
    }

    @Test
    fun `metadata tags are collected and never become lines`() {
        val r = LrcParser.parse("[ti:Test Song]\n[ar:Test Artist]\n[al:Test Album]\n[by:someone]\n[00:01.00]line one")
        assertEquals(1, r.lines.size)
        assertEquals("Test Song", r.metadata["ti"])
        assertEquals("Test Artist", r.metadata["ar"])
        assertEquals("someone", r.metadata["by"])
    }

    @Test
    fun `BOM CRLF CR and malformed lines are tolerated`() {
        val text = "﻿[00:01.00]line one\r\n\r\n[xx:yy]garbage\r[00:03.00]line two\n[00:0 5]bad\nplain unsynced row\n[00:04.00"
        val r = LrcParser.parse(text)
        assertEquals(listOf("line one", "line two"), r.lines.map { it.words })
        assertTrue(LrcParser.parse("").isEmpty)
        assertTrue(LrcParser.parse("\n\n   \n").isEmpty)
    }

    @Test
    fun `blank timestamped line ends the previous line`() {
        val r = LrcParser.parse("[00:10.00]line one\n[00:13.00]\n[00:30.00]line two\n[00:33.50]")
        assertEquals(2, r.lines.size)
        assertEquals(3_000L, r.lines[0].durationMs)
        assertEquals(3_500L, r.lines[1].durationMs)
    }

    @Test
    fun `lines without a stated end keep duration zero so nothing is invented`() {
        val r = LrcParser.parse("[00:10.00]line one\n[00:20.00]line two")
        assertTrue(r.lines.all { it.durationMs == 0L })
        assertFalse(r.hasWordTimings)
    }

    @Test
    fun `enhanced lrc word tags give word timings and clean text`() {
        val r = LrcParser.parse("[00:10.00]<00:10.00>la <00:10.50>la <00:11.20>test<00:12.00>\n[00:15.00]line two")
        assertTrue(r.hasWordTimings)
        val line = r.lines[0]
        assertEquals("la la test", line.words)
        assertEquals(2_000L, line.durationMs)
        assertEquals(3, line.wordTimings.size)
        assertEquals(10_000L, line.wordTimings[0].startMs)
        assertEquals(10_500L, line.wordTimings[0].endMs)
        assertEquals(11_200L, line.wordTimings[2].startMs)
        assertEquals(12_000L, line.wordTimings[2].endMs)
        assertEquals(line.words.length, line.wordTimings.sumOf { it.numChars })
        assertFalse(line.words.contains('<'))
        assertTrue(r.lines[1].wordTimings.isEmpty())
    }

    @Test
    fun `enhanced lrc without trailing tag still ends before the next line`() {
        val r = LrcParser.parse("[00:10.00]<00:10.00>one <00:10.80>two\n[00:11.50]next")
        val w = r.lines[0].wordTimings
        assertEquals(2, w.size)
        assertTrue(w[1].endMs in 10_801L..11_500L)
    }

    @Test
    fun `duplicate timestamps keep file order`() {
        val r = LrcParser.parse("[00:10.00]lead line\n[00:10.00]backing line")
        assertEquals(listOf("lead line", "backing line"), r.lines.map { it.words })
        assertTrue(r.lines.all { it.timestampMs == 10_000L })
    }
}
