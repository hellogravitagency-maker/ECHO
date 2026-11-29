package com.spotify.clone.core.cast

import android.content.Context
import android.os.Bundle
import com.spotify.clone.core.model.Track

/**
 * Cast configuration & receiver metadata provider for Echo.
 * Supplies the Google Cast Default Media Receiver application ID, stream options,
 * and rich media metadata bundles for Cast receivers without requiring Play Services
 * at compile time.
 */
object EchoCastOptionsProvider {

    /** Google Cast Default Media Receiver App ID. */
    const val DEFAULT_RECEIVER_APP_ID = "CC1AD845"

    data class CastOptions(
        val receiverApplicationId: String = DEFAULT_RECEIVER_APP_ID,
        val stopReceiverApplicationWhenEndingSession: Boolean = true,
        val resumeSavedSession: Boolean = true,
        val enableReconnectionService: Boolean = true,
        val streamBufferSizeBytes: Int = 64 * 1024,
        val notificationEnabled: Boolean = true
    )

    fun getCastOptions(context: Context): CastOptions {
        return CastOptions(
            receiverApplicationId = DEFAULT_RECEIVER_APP_ID,
            stopReceiverApplicationWhenEndingSession = true,
            resumeSavedSession = true,
            enableReconnectionService = true
        )
    }

    fun buildTrackMetadataBundle(track: Track, streamUrl: String): Bundle {
        return Bundle().apply {
            putString("mediaId", track.id)
            putString("title", track.title)
            putString("artist", track.artistName)
            putString("album", track.albumName)
            putString("artworkUrl", track.coverArtUrl)
            putString("streamUrl", streamUrl)
            putLong("durationMs", track.durationMs)
            putString("contentType", resolveContentType(track.mediaUri))
        }
    }

    fun resolveContentType(uri: String): String {
        val lower = uri.lowercase()
        return when {
            lower.endsWith(".flac") -> "audio/flac"
            lower.endsWith(".m4a") || lower.endsWith(".mp4") -> "audio/mp4"
            lower.endsWith(".aac") -> "audio/aac"
            lower.endsWith(".ogg") || lower.endsWith(".opus") -> "audio/ogg"
            lower.endsWith(".wav") -> "audio/wav"
            else -> "audio/mpeg"
        }
    }
}
