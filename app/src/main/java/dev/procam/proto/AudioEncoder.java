package dev.procam.proto;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** 48 kHz stereo AAC-LC at 256 kbps, matching Motion Cam Pro's audio track. */
final class AudioEncoder implements Runnable {
    private static final String TAG = "PROCAM";
    private static final int RATE = 48000;
    private static final int CHANNELS = 2;
    /** Pre-encoder trim in dB. -24 .. +12, applied before the safety limiter. */
    private static volatile float gainDb = 0f;

    static void setGainDb(float db) {
        gainDb = Math.max(-24f, Math.min(12f, db));
    }

    static float gainDb() {
        return gainDb;
    }

    private final Muxer muxer;
    private final Context context;
    private final String audioSource;
    // Recording time base (CLOCK_BOOTTIME ns) shared with the video track, so the stabilizer's
    // frame delay cannot shift audio against picture.
    private final long baseNs;
    private volatile boolean running = true;
    private final Thread thread = new Thread(this, "audio");
    /** Peak level of the latest buffer, dBFS (-90 = silence / not running). */
    volatile float levelDb = -90;

    AudioEncoder(Muxer muxer, long baseNs, Context context, String audioSource) {
        this.muxer = muxer;
        this.baseNs = baseNs;
        this.context = context;
        this.audioSource = AudioRouting.normalize(audioSource);
    }

    void start() {
        thread.start();
    }

    void stop() {
        running = false;
        try {
            thread.join(3000);
        } catch (InterruptedException ignored) {
        }
    }

    @SuppressLint("MissingPermission")
    private AudioRecord openRecord() {
        int minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        int buf = Math.max(minBuf, 4096) * 4;
        int source = AudioRouting.recordSource(audioSource);
        try {
            return new AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT, buf);
        } catch (Exception e) {
            // A voice-communication source is not available on every HAL; keep recording with
            // the same CAMCORDER source the app used before audio routing existed.
            Log.w(TAG, "audio source " + source + " unavailable: " + e);
            return new AudioRecord(MediaRecorder.AudioSource.CAMCORDER, RATE,
                    AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT, buf);
        }
    }

    /** Trim before encoding, with a soft knee just under full scale so loud transients do not clip. */
    private static void applyGainAndLimiter(ByteBuffer b, int n) {
        float gain = (float) Math.pow(10, gainDb / 20.0);
        b.order(ByteOrder.LITTLE_ENDIAN);
        for (int k = 0; k + 1 < n; k += 2) {
            float s = b.getShort(k) / 32768f * gain;
            float a = Math.abs(s);
            if (a > 0.95f) {
                a = 0.95f + 0.05f * (float) Math.tanh((a - 0.95f) / 0.05f);
                s = Math.copySign(a, s);
            }
            int out = Math.round(s * 32767f);
            if (out > 32767) out = 32767;
            if (out < -32768) out = -32768;
            b.putShort(k, (short) out);
        }
    }

    @SuppressLint("MissingPermission")
    @Override
    public void run() {
        AudioRecord rec = null;
        AudioRouting.Watcher routing = null;
        MediaCodec codec = null;
        try {
            rec = openRecord();
            // Applies the preferred input and keeps it current while accessories come and go.
            routing = AudioRouting.watch(context, rec, audioSource);
            MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, CHANNELS);
            f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            f.setInteger(MediaFormat.KEY_BIT_RATE, 256000);
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8192);
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            rec.startRecording();
            long startUs = (android.os.SystemClock.elapsedRealtimeNanos() - baseNs) / 1000;
            long frames = 0;
            boolean eosSent = false;
            int readFailures = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                if (!eosSent) {
                    int in = codec.dequeueInputBuffer(10_000);
                    if (in >= 0) {
                        ByteBuffer b = codec.getInputBuffer(in);
                        long pts = startUs + frames * 1_000_000L / RATE;
                        if (!running) {
                            codec.queueInputBuffer(in, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            eosSent = true;
                        } else {
                            int n;
                            try {
                                n = rec.read(b, Math.min(b.capacity(), 4096));
                            } catch (RuntimeException e) {
                                // The preferred Bluetooth/USB mic vanished mid-clip. Keep the
                                // encoder alive; AudioRouting falls back to the default input.
                                if (readFailures++ < 3) Log.w(TAG, "audio read: " + e);
                                n = 0;
                            }
                            if (n > 0) {
                                applyGainAndLimiter(b, n);
                                // peak level for the viewfinder meter (dBFS, both channels)
                                int peak = 1;
                                for (int k = 0; k + 1 < n; k += 2) {
                                    int v = Math.abs((short) ((b.get(k) & 255) | (b.get(k + 1) << 8)));
                                    if (v > peak) peak = v;
                                }
                                levelDb = (float) (20 * Math.log10(peak / 32768.0));
                                codec.queueInputBuffer(in, 0, n, pts, 0);
                                frames += n / (2 * CHANNELS);
                            } else {
                                codec.queueInputBuffer(in, 0, 0, pts, 0);
                            }
                        }
                    }
                }
                int out = codec.dequeueOutputBuffer(info, eosSent ? 10_000 : 0);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    muxer.addTrack(false, codec.getOutputFormat());
                } else if (out >= 0) {
                    muxer.write(false, codec.getOutputBuffer(out), info);
                    codec.releaseOutputBuffer(out, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "audio capture", e);
        } finally {
            if (rec != null) {
                try {
                    rec.stop();
                } catch (Exception ignored) {
                }
            }
            if (routing != null) routing.close();
            if (rec != null) {
                try {
                    rec.release();
                } catch (Exception ignored) {
                }
            }
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Exception ignored) {
                }
                try {
                    codec.release();
                } catch (Exception ignored) {
                }
            }
            muxer.end(false);
        }
    }
}
