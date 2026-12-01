package com.spotify.clone

import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.ListeningTracker
import com.spotify.clone.core.signals.EndReason
import com.spotify.clone.core.signals.PlayEvent
import com.spotify.clone.core.signals.PlaySource
import com.spotify.clone.core.telemetry.TelemetryPayloadBuilder
import com.spotify.clone.core.telemetry.TelemetryPlayRecord
import com.spotify.clone.core.telemetry.TelemetryUserSnapshot
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EchoTelemetryUnitTest {

    @Test
    fun normalizeEndpoint_allowsHttpsAndLocalDev_rejectsRemoteHttp() {
        assertEquals(
            "https://echo-admin-telemetry.example.workers.dev",
            TelemetryPayloadBuilder.normalizeEndpoint("https://echo-admin-telemetry.example.workers.dev/")
        )
        assertEquals(
            "http://10.0.2.2:8787",
            TelemetryPayloadBuilder.normalizeEndpoint("http://10.0.2.2:8787/")
        )
        assertNull(TelemetryPayloadBuilder.normalizeEndpoint("http://insecure.example.com"))
        assertNull(TelemetryPayloadBuilder.normalizeEndpoint("   "))
    }

    @Test
    fun payloadBuilder_serializesBatchAndHeartbeat() {
        val user = TelemetryUserSnapshot(
            installId = "inst-123",
            displayName = "Aarav",
            avatarId = "prism_aurora",
            deviceModel = "Google Pixel 8",
            osVersion = "15",
            appVersion = "2.6.5",
            appBuild = 17
        )
        val event = PlayEvent(
            trackKey = "kesariya|arijit singh",
            artistKey = "arijit singh",
            startedAt = 1_700_000_000_000L,
            listenedMs = 240_000L,
            durationMs = 260_000L,
            endReason = EndReason.COMPLETED,
            trackId = "tr-1",
            albumKey = "Brahmastra",
            genre = "Bollywood",
            language = "Hindi",
            source = PlaySource.USER,
            wasShuffled = false,
            sessionId = "s-1",
            trackTitle = "Kesariya",
            artistName = "Arijit Singh"
        )
        val record = TelemetryPlayRecord.fromPlayEvent(event, eventUid = "uid-1")
        assertEquals("COMPLETE", record.outcome)
        assertEquals("Kesariya", record.trackTitle)

        val roundTrip = TelemetryPlayRecord.fromJsonLine(record.toJson().toString())
        assertNotNull(roundTrip)
        assertEquals(record, roundTrip)

        val batch = JSONObject(TelemetryPayloadBuilder.eventsBatchBody(user, listOf(record)))
        assertEquals("inst-123", batch.getString("installId"))
        assertEquals("Aarav", batch.getJSONObject("user").getString("displayName"))
        assertEquals(1, batch.getJSONArray("events").length())
        assertEquals("COMPLETE", batch.getJSONArray("events").getJSONObject(0).getString("outcome"))

        val hb = JSONObject(
            TelemetryPayloadBuilder.heartbeatBody(user, isPlaying = true, trackTitle = "Kesariya", trackArtist = "Arijit Singh")
        )
        assertTrue(hb.getBoolean("isPlaying"))
        assertEquals("Kesariya", hb.getString("currentTrackTitle"))
    }

    @Test
    fun listeningTracker_populatesTrackTitleAndArtistName() {
        var captured: PlayEvent? = null
        var clock = 1_000L
        val tracker = ListeningTracker(
            nowMs = { clock },
            onPlay = { captured = it },
            onOutcome = {}
        )
        val track = Track(
            id = "t-1",
            title = "Midnight City",
            artistName = "M83",
            albumName = "Hurry Up",
            coverArtUrl = "",
            durationMs = 240_000L,
            mediaUri = "",
            genre = "Electronic"
        )
        tracker.start(track, PlaySource.USER, queuePosition = 0, shuffled = false, playing = true)
        clock += 220_000L
        tracker.end(EndReason.COMPLETED)

        assertNotNull(captured)
        assertEquals("Midnight City", captured?.trackTitle)
        assertEquals("M83", captured?.artistName)
        assertEquals(220_000L, captured?.listenedMs)
    }
}
