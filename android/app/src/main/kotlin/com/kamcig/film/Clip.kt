package com.kamcig.film

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A photo as a short video in which the filter in front of the lens moves once and arrives where it began, so that it can run in a loop. */
object Clip {
    const val FRAMES = 120
    const val RATE = 24            // pictures per second, as in the cinema; every one gets fresh grain

    /** The look at the moment [t], 0 to 1. Plastic is tilted to and fro, which makes the colours flow; the other filters make half a turn, after which they are the same again. */
    fun at(look: Look, t: Float): Look { val a = 2 * PI * t
        return if (look.filter.plastic) look.copy(body = look.body * (1 + .3f * sin(a).toFloat()), moveX = look.moveX + .08f * sin(a).toFloat(), moveY = look.moveY + .08f * (1 - cos(a).toFloat())) else look.copy(turn = look.turn + 180 * t) }

    /** Writes an MP4 file. Uses the phone's own video encoder, which works beside the graphics chip. */
    suspend fun write(engine: Engine, photo: File, look: Look, meter: Float?, to: FileDescriptor, progress: (Float) -> Unit) {
        val muxer = MediaMuxer(to, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); var codec: MediaCodec? = null; var track = -1; val info = MediaCodec.BufferInfo(); var running = false
        fun drain(c: MediaCodec, end: Boolean) { while (true) { val i = c.dequeueOutputBuffer(info, if (end) 500_000 else 0)
            when { i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(c.outputFormat); muxer.start(); running = true }
                i >= 0 -> { if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { if (!running) throw IOException("the video encoder gave no format"); muxer.writeSampleData(track, c.getOutputBuffer(i)!!, info) }; c.releaseOutputBuffer(i, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return }
                i == MediaCodec.INFO_TRY_AGAIN_LATER -> if (end) throw IOException("the video encoder stopped") else return } } }
        try {
            engine.film(photo, FRAMES, { at(look, it / FRAMES.toFloat()) }, meter) { h, i, k ->
                val w = i.width / 2 and 15.inv(); val n = i.height / 2 and 15.inv()
                val c = codec ?: MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also { c -> codec = c; muxer.setOrientationHint(i.turn)
                    c.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, n).apply { setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible); setInteger(MediaFormat.KEY_BIT_RATE, 45_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, RATE); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                        setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709); setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED); setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); c.start() }
                var slot = -1; for (wait in 0 until 200) { drain(c, false); slot = c.dequeueInputBuffer(10_000); if (slot >= 0) break }; if (slot < 0) throw IOException("the video encoder is stuck")
                val image = c.getInputImage(slot) ?: throw IOException("the video encoder takes no pictures"); val p = image.planes
                Native.video(h, p[0].buffer, p[1].buffer, p[2].buffer, p[0].rowStride, p[1].rowStride, p[1].pixelStride, w, n); c.queueInputBuffer(slot, 0, w * n * 3 / 2, k * 1_000_000L / RATE, 0); drain(c, false); progress((k + 1f) / FRAMES)
            }
            val c = codec ?: return; var slot = -1; for (wait in 0 until 200) { drain(c, false); slot = c.dequeueInputBuffer(10_000); if (slot >= 0) break }; if (slot < 0) throw IOException("the video encoder is stuck"); c.queueInputBuffer(slot, 0, 0, FRAMES * 1_000_000L / RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM); drain(c, true)
        } finally { runCatching { codec?.stop() }; codec?.release(); runCatching { if (running) muxer.stop() }; muxer.release() }
    }
}
