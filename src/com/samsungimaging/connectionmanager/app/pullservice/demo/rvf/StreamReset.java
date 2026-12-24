package com.samsungimaging.connectionmanager.app.pullservice.demo.rvf;

import android.util.Log;
import com.samsungimaging.asphodel.multimedia.FFmpegJNI;

/**
 * Starts every viewfinder session from a clean state.
 *
 * The original app keeps the state of the video player in static fields. When a
 * session ends badly they survive it, and the next one waits forever for a stream
 * that it never opens.
 */
public final class StreamReset {

    private StreamReset() {
    }

    /** In LiveShutter.onCreate(), right after FFmpegJNI.construct(). */
    public static void begin(LiveShutter a) {
        boolean running = FFmpegJNI.m_ffmpegMainThread != null;
        Log.i(Journal.TAG, "session start, leftovers: codec_init=" + LiveShutter.codec_init + " player=" + running
                + " response=" + FFmpegJNI.mConnectResponse + " timeout=" + LiveShutter.connectionTimeout);
        if (running) {
            // waits 3 seconds at most
            FFmpegJNI.request(FFmpegJNI.Command.VIDEO_STREAMING_QUIT, FFmpegJNI.ARG_VIDEO_STREAMING_QUIT);
            Log.w(Journal.TAG, "old player stopped: " + (FFmpegJNI.m_ffmpegMainThread == null));
        }
        LiveShutter.codec_init = false;
        LiveShutter.connectionTimeout = 0;
        FFmpegJNI.mConnectResponse = false;
        FFmpegJNI.m_frameCount = 0;
    }
}
