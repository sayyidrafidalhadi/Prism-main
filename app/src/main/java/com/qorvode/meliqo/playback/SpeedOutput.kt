package com.qorvode.meliqo.playback

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util

/**
 * #510: which audio outputs can play a speed or pitch other than 1×. Media3's DefaultAudioSink changes speed and pitch
 * in its audio processors (Sonic, after Meliqo's own). It sends float PCM (lossless mode: a hi-res file, or a decoder
 * that hands over float samples when asked for them) past every processor, and it can't stretch offloaded or tunneled
 * sound either: there it takes a new speed, then puts it back to 1× by itself. Meliqo used to put the picked speed back
 * each time, and the two went back and forth for as long as Meliqo ran (Motorola g04: the song stopped and no other
 * would play until a force stop).
 */
@UnstableApi
object SpeedOutput {
    /** Whether an output track with this [encoding] (C.ENCODING_*) plays the player's speed and pitch. */
    fun plays(encoding: Int, offload: Boolean, tunneling: Boolean): Boolean =
        !offload && !tunneling && Util.isEncodingLinearPcm(encoding) && encoding != C.ENCODING_PCM_FLOAT
}
