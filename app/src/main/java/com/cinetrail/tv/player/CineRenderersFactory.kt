package com.cinetrail.tv.player

import android.content.Context
import android.os.Handler
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * ExoPlayer renderers for addon streams: hardware/platform codecs stay first, while the bundled
 * FFmpeg audio decoder handles AC-3, E-AC-3, DTS and similar tracks common in MKV torrent files.
 */
class CineRenderersFactory(context: Context) : DefaultRenderersFactory(context) {

    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
        setEnableDecoderFallback(true)
        setEnableAudioFloatOutput(true)
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>
    ) {
        if (extensionRendererMode == EXTENSION_RENDERER_MODE_PREFER) {
            addFfmpegAudioRenderer(out, eventHandler, eventListener, audioSink)
        }
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out
        )
        if (extensionRendererMode == EXTENSION_RENDERER_MODE_ON) {
            addFfmpegAudioRenderer(out, eventHandler, eventListener, audioSink)
        }
    }

    private fun addFfmpegAudioRenderer(
        out: ArrayList<Renderer>,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        audioSink: AudioSink
    ) {
        runCatching {
            if (FfmpegLibrary.isAvailable()) {
                out.add(FfmpegAudioRenderer(eventHandler, eventListener, audioSink))
            }
        }
    }
}
