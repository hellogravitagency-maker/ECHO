package com.spotify.clone

import com.spotify.clone.core.lyrics.InMemoryLyricsKeyValueStore
import com.spotify.clone.core.lyrics.LrcParser
import com.spotify.clone.core.lyrics.LyricsConfidence
import com.spotify.clone.core.lyrics.LyricsDiskCache
import com.spotify.clone.core.lyrics.LyricsDoc
import com.spotify.clone.core.lyrics.LyricsOffsetStore
import com.spotify.clone.core.model.LyricLine
import com.spotify.clone.core.model.LyricsSyncType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class LyricsCacheUnitTest {

    private fun tempDir() = Files.createTempDirectory("echo-lyrics-test").toFile().also { it.deleteOnExit() }

    private fun plainDoc(key: String) = LyricsDoc.build(
        key, "Test", LyricsSyncType.UNSYNCED, LyricsConfidence.UNSYNCED,
        listOf(LyricLine(-1L, "line one"), LyricLine(-1L, "line two"))
    )

    @Test
    fun `disk cache round trips a rich synced document`() {
        val parsed = LrcParser.parse("[00:10.00]<00:10.00>la <00:10.50>la<00:11.00>\n[00:15.00]line two\n[00:19.00]")
        val doc = LyricsDoc.build("key-a", "Test", LyricsSyncType.SYLLABLE_SYNCED, LyricsConfidence.EXACT, parsed.lines)
        val cache = LyricsDiskCache(tempDir())
        cache.write("key-a", doc)
        val back = cache.read("key-a")
        assertNotNull(back)
        assertEquals(doc.size, back!!.size)
        assertEquals(doc.syncType, back.syncType)
        assertEquals(doc.confidence, back.confidence)
        assertEquals(doc.provider, back.provider)
        assertEquals(doc.startMs.toList(), back.startMs.toList())
        assertEquals(doc.endMs.toList(), back.endMs.toList())
        assertEquals(doc.text.toList(), back.text.toList())
        assertEquals(doc.words[0], back.words[0])
        assertNull(cache.read("missing"))
    }

    @Test
    fun `negative entries expire after the ttl and a positive write clears them`() {
        var now = 1_000L
        val cache = LyricsDiskCache(tempDir(), negativeTtlMs = 24L * 3_600_000L, nowMs = { now })
        assertFalse(cache.isNegative("k"))
        cache.writeNegative("k")
        assertTrue(cache.isNegative("k"))
        now += 23L * 3_600_000L
        assertTrue(cache.isNegative("k"))
        now += 2L * 3_600_000L
        assertFalse(cache.isNegative("k"))

        cache.writeNegative("k2")
        cache.write("k2", plainDoc("k2"))
        assertFalse(cache.isNegative("k2"))
        assertEquals(LyricsSyncType.UNSYNCED, cache.read("k2")!!.syncType)
    }

    @Test
    fun `disk cache trims to its entry limit`() {
        val dir = tempDir()
        val cache = LyricsDiskCache(dir, maxEntries = 3)
        repeat(6) { cache.write("key$it", plainDoc("x")) }
        assertTrue((dir.listFiles()?.size ?: 0) <= 3)
    }

    @Test
    fun `per track offsets override the global default and clamp`() {
        val store = LyricsOffsetStore(InMemoryLyricsKeyValueStore())
        assertEquals(250L, store.offsetFor("t1", globalDefaultMs = 250L))
        store.setOffset("t1", -400L)
        assertEquals(-400L, store.offsetFor("t1", globalDefaultMs = 250L))
        assertEquals(250L, store.offsetFor("t2", globalDefaultMs = 250L))
        store.setOffset("t1", 99_000L)
        assertEquals(10_000L, store.offsetFor("t1"))
        store.clearOffset("t1")
        assertFalse(store.hasOffset("t1"))
        store.setOffset("t3", 5L)
        store.clearAll()
        assertFalse(store.hasOffset("t3"))
    }
}
