package dev.procam.proto;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceHolder;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Small drop-in replacement for the subset of {@link android.widget.VideoView} used by the
 * gallery player. A {@link MediaPlayer} decodes into a {@link SurfaceTexture} (external OES
 * texture); OpenGL ES draws it full-screen and optionally applies a 33x33x33 Apple Log to
 * Rec.709 3D LUT loaded from {@code assets/apple_log_to_rec709.cube}.
 *
 * <p>The view is safe to configure before the GL surface exists: the URI is stored and prepared
 * once the renderer is ready. {@link #stopPlayback()} releases the player, the external texture
 * and the LUT texture, and may be called repeatedly.</p>
 *
 * <p>Playback methods are marshalled to the main looper like VideoView. The LUT is parsed once
 * per process on a shared background executor; its upload happens on the GL thread. The LUT is
 * parsed lazily on the first surface creation or the first {@link #setLutEnabled(boolean)} call.</p>
 */
public class LutVideoView extends GLSurfaceView {

    private static final String TAG = "PROCAM";

    private static final String LUT_ASSET = "apple_log_to_rec709.cube";

    /**
     * sampler3D and GL_TEXTURE_3D do not exist in a GLES 2.0 context, so a real ES 3.x context is
     * required. The app manifest already requires GLES 3.1. Everything except the 3D texture
     * calls uses the GLES20 API.
     */
    private static final int EGL_CONTEXT_CLIENT_VERSION = 3;

    private static final String VERTEX_SHADER =
            "#version 300 es\n"
            + "uniform mat4 uTexMatrix;\n"
            + "uniform vec2 uDisplayScale;\n"
            + "uniform vec2 uDisplayOffset;\n"
            + "in vec2 aPosition;\n"
            + "in vec2 aTexCoord;\n"
            + "out vec2 vTexCoord;\n"
            + "void main() {\n"
            + "    gl_Position = vec4(aPosition * uDisplayScale + uDisplayOffset, 0.0, 1.0);\n"
            + "    vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;\n"
            + "}\n";

    private static final String FRAGMENT_SHADER =
            "#version 300 es\n"
            + "#extension GL_OES_EGL_image_external_essl3 : require\n"
            + "precision mediump float;\n"
            + "uniform samplerExternalOES uVideoTexture;\n"
            + "uniform mediump sampler3D uLutTexture;\n"
            + "uniform int uLutEnabled;\n"
            + "uniform float uLutSize;\n"
            + "uniform vec3 uLutDomainMin;\n"
            + "uniform vec3 uLutDomainMax;\n"
            + "in vec2 vTexCoord;\n"
            + "out vec4 fragColor;\n"
            + "void main() {\n"
            + "    vec3 color = texture(uVideoTexture, vTexCoord).rgb;\n"
            + "    if (uLutEnabled != 0) {\n"
            + "        vec3 span = max(uLutDomainMax - uLutDomainMin, vec3(1.0e-6));\n"
            + "        vec3 normalized = clamp((color - uLutDomainMin) / span, 0.0, 1.0);\n"
            + "        vec3 coord = (normalized * (uLutSize - 1.0) + 0.5) / uLutSize;\n"
            + "        color = texture(uLutTexture, coord).rgb;\n"
            + "    }\n"
            + "    fragColor = vec4(color, 1.0);\n"
            + "}\n";

    /** x, y, u, v for a full-screen triangle strip. */
    private static final float[] QUAD = {
            -1.0f, -1.0f, 0.0f, 0.0f,
             1.0f, -1.0f, 1.0f, 0.0f,
            -1.0f,  1.0f, 0.0f, 1.0f,
             1.0f,  1.0f, 1.0f, 1.0f,
    };

    /** The LUT is immutable and small (143 KiB); parse it once for all views. */
    private static final ExecutorService LUT_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "LutVideoView-lut");
        thread.setDaemon(true);
        return thread;
    });
    private static final Object LUT_CACHE_LOCK = new Object();
    private static ParsedLut cachedLut;

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Renderer renderer = new Renderer();

    /** Listeners. Volatile because they can be set from other threads. */
    private volatile MediaPlayer.OnPreparedListener onPreparedListener;
    private volatile MediaPlayer.OnCompletionListener onCompletionListener;
    private volatile MediaPlayer.OnErrorListener onErrorListener;
    private volatile MediaPlayer.OnInfoListener onInfoListener;
    private volatile OnLutAvailabilityListener onLutAvailabilityListener;

    /** Playback state. Main thread; scalars are volatile for safe cross-thread getters. */
    private volatile MediaPlayer player;
    private Surface playbackSurface;
    private volatile Uri videoUri;
    private volatile boolean prepared;
    private volatile boolean wantPlay;
    private volatile boolean atEnd;
    private volatile int pendingSeekMs = -1;
    private volatile boolean seekPending;
    private volatile int seekTargetMs;
    private volatile int lastPositionMs;
    private volatile int lastDurationMs;
    private volatile int videoWidth;
    private volatile int videoHeight;
    private volatile boolean prepareFailed;

    /** LUT state. */
    private final Object lutLock = new Object();
    private boolean lutLoadStarted;
    private volatile ByteBuffer lutData;
    private volatile int lutDataSize;
    private volatile float[] lutDomainMin = {0.0f, 0.0f, 0.0f};
    private volatile float[] lutDomainMax = {1.0f, 1.0f, 1.0f};
    private volatile boolean lutEnabled;
    private volatile boolean lutAvailabilityKnown;
    private volatile boolean lutAvailable;
    private volatile boolean attached;
    private volatile boolean surfaceAlive;

    public LutVideoView(Context context) {
        super(context);
        appContext = applicationContext(context);
        init();
    }

    public LutVideoView(Context context, AttributeSet attrs) {
        super(context, attrs);
        appContext = applicationContext(context);
        init();
    }

    private static Context applicationContext(Context context) {
        Context application = context.getApplicationContext();
        return application != null ? application : context;
    }

    private void init() {
        setEGLContextClientVersion(EGL_CONTEXT_CLIENT_VERSION);
        setEGLConfigChooser(8, 8, 8, 0, 0, 0);
        setPreserveEGLContextOnPause(true);
        setFocusable(true);
        setRenderer(renderer);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    // ------------------------------------------------------------------------ public API

    /**
     * Sets the video to play. May be called before the GL surface exists. Any current playback is
     * released and the new video is prepared asynchronously when both the renderer and its
     * external texture are ready.
     */
    public void setVideoURI(Uri uri) {
        onMain(() -> {
            try {
                releasePlayer(true);
                prepareFailed = false;
                videoUri = uri;
                prepared = false;
                wantPlay = false;
                atEnd = false;
                pendingSeekMs = -1;
                seekPending = false;
                lastPositionMs = 0;
                lastDurationMs = 0;
                videoWidth = 0;
                videoHeight = 0;
                queueEvent(renderer::clearVideoAspect);
                if (uri == null) return;
                if (renderer.videoTextureReady) {
                    preparePlayerIfReady();
                } else {
                    queueEvent(renderer::ensureVideoTexture);
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "setVideoURI: " + e);
            }
        });
    }

    /**
     * Enables or disables the LUT. Default is disabled, so the view behaves like a plain
     * VideoView until the caller opts in. The setting is remembered if the LUT is still loading.
     */
    public void setLutEnabled(boolean enabled) {
        lutEnabled = enabled;
        if (enabled) {
            maybeStartLutLoad();
            if (lutData != null) queueEvent(renderer::maybeUploadLut);
        }
        requestRender();
    }

    public boolean isLutEnabled() {
        return lutEnabled;
    }

    /**
     * Applies a gallery-style preview transform without touching the SurfaceView itself: the video
     * is drawn by the GL renderer, so scaling happens in the shader and the external OES texture
     * (and the Apple Log LUT) keep working exactly as at 1x.
     *
     * @param zoom  display scale, clamped to 1x..5x
     * @param panX  horizontal pan in view pixels (positive moves the picture right)
     * @param panY  vertical pan in view pixels (positive moves the picture down)
     */
    public void setDisplayTransform(float zoom, float panX, float panY) {
        renderer.setDisplayTransform(zoom, panX, panY);
        requestRender();
    }

    /** Restores the 1x, centered presentation (used when the player closes). */
    public void resetDisplayTransform() {
        renderer.setDisplayTransform(1f, 0f, 0f);
        requestRender();
    }

    /** Starts or resumes playback. The intent is remembered if preparation is in flight. */
    public void start() {
        onMain(() -> {
            try {
                wantPlay = true;
                if (player != null && prepared) {
                    startPlayerLocked();
                } else if (videoUri != null) {
                    preparePlayerIfReady();
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "start: " + e);
            }
        });
    }

    public void pause() {
        onMain(() -> {
            try {
                wantPlay = false;
                MediaPlayer mp = player;
                if (mp != null && prepared) {
                    try {
                        if (mp.isPlaying()) mp.pause();
                    } catch (IllegalStateException e) {
                        Log.w(TAG, "pause: " + e);
                    }
                    lastPositionMs = safePosition(mp, lastPositionMs);
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "pause: " + e);
            }
        });
    }

    /**
     * Releases the player, the Surface and the GL textures. The view can be reused with another
     * {@link #setVideoURI(Uri)} call. Safe to call twice.
     */
    public void stopPlayback() {
        onMain(() -> {
            try {
                releasePlayer(true);
                videoUri = null;
                prepared = false;
                wantPlay = false;
                atEnd = false;
                pendingSeekMs = -1;
                seekPending = false;
                lastPositionMs = 0;
                lastDurationMs = 0;
                videoWidth = 0;
                videoHeight = 0;
                prepareFailed = false;
                renderer.invalidateVideoTexture();
                queueEvent(renderer::releasePlaybackTextures);
                queueEvent(renderer::clearVideoAspect);
            } catch (RuntimeException e) {
                Log.w(TAG, "stopPlayback: " + e);
            }
        });
    }

    public void seekTo(int ms) {
        final int target = Math.max(0, ms);
        onMain(() -> {
            try {
                lastPositionMs = target;
                atEnd = false;
                MediaPlayer mp = player;
                if (mp != null && prepared) {
                    seekPending = true;
                    seekTargetMs = target;
                    try {
                        mp.seekTo(target, MediaPlayer.SEEK_CLOSEST);
                    } catch (IllegalStateException e) {
                        seekPending = false;
                        Log.w(TAG, "seekTo: " + e);
                    }
                } else {
                    pendingSeekMs = target;
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "seekTo: " + e);
            }
        });
    }

    public int getCurrentPosition() {
        try {
            MediaPlayer mp = player;
            if (mp != null && prepared) {
                if (seekPending) return seekTargetMs;
                int position = mp.getCurrentPosition();
                if (position >= 0) {
                    lastPositionMs = position;
                    return position;
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "getCurrentPosition: " + e);
        }
        return Math.max(0, lastPositionMs);
    }

    public int getDuration() {
        try {
            MediaPlayer mp = player;
            if (mp != null && prepared) {
                int duration = mp.getDuration();
                if (duration > 0) lastDurationMs = duration;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "getDuration: " + e);
        }
        return Math.max(0, lastDurationMs);
    }

    public boolean isPlaying() {
        MediaPlayer mp = player;
        if (mp == null || !prepared) return false;
        try {
            return mp.isPlaying();
        } catch (RuntimeException e) {
            return false;
        }
    }

    public int getVideoWidth() {
        return Math.max(0, videoWidth);
    }

    public int getVideoHeight() {
        return Math.max(0, videoHeight);
    }

    public void setOnPreparedListener(MediaPlayer.OnPreparedListener listener) {
        onPreparedListener = listener;
    }

    public void setOnCompletionListener(MediaPlayer.OnCompletionListener listener) {
        onCompletionListener = listener;
    }

    public void setOnErrorListener(MediaPlayer.OnErrorListener listener) {
        onErrorListener = listener;
    }

    public void setOnInfoListener(MediaPlayer.OnInfoListener listener) {
        onInfoListener = listener;
    }

    /**
     * Registers a listener for LUT availability. If availability is already known, the listener
     * is called back on the main thread immediately after registration.
     */
    public void setOnLutAvailabilityListener(OnLutAvailabilityListener listener) {
        onLutAvailabilityListener = listener;
        if (listener != null && lutAvailabilityKnown) {
            final boolean available = lutAvailable;
            mainHandler.post(() -> {
                if (onLutAvailabilityListener != listener) return;
                try {
                    listener.onLutAvailability(available);
                } catch (RuntimeException e) {
                    Log.w(TAG, "onLutAvailability: " + e);
                }
            });
        }
    }

    /** True once the LUT shader/asset is known to be usable. */
    public boolean isLutAvailable() {
        return lutAvailabilityKnown && lutAvailable;
    }

    /** Optional callback so a UI can hide or disable its LUT toggle if the shader/asset fails. */
    public interface OnLutAvailabilityListener {
        void onLutAvailability(boolean available);
    }

    // ------------------------------------------------------------------------ surface lifecycle

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceAlive = true;
        super.surfaceCreated(holder);
        if (videoUri != null) queueEvent(renderer::ensureVideoTexture);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceAlive = false;
        try {
            if (videoUri != null) {
                boolean resume = wantPlay;
                releasePlayer(true);
                wantPlay = resume;
                pendingSeekMs = Math.max(0, lastPositionMs);
            } else {
                releasePlayer(false);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "surfaceDestroyed: " + e);
        }
        super.surfaceDestroyed(holder);
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        try {
            if (videoUri != null) {
                boolean resume = wantPlay;
                releasePlayer(true);
                wantPlay = resume;
                pendingSeekMs = Math.max(0, lastPositionMs);
            } else {
                releasePlayer(false);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "detach: " + e);
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
    }

    // ------------------------------------------------------------------------ playback

    private void preparePlayerIfReady() {
        if (!attached || !surfaceAlive) return;
        if (videoUri == null || player != null || prepared || prepareFailed) return;
        SurfaceTexture texture = renderer.surfaceTexture;
        if (!renderer.videoTextureReady || texture == null) return;

        try {
            MediaPlayer mp = new MediaPlayer();
            player = mp;
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build());
            mp.setOnPreparedListener(this::handlePrepared);
            mp.setOnCompletionListener(this::handleCompletion);
            mp.setOnErrorListener(this::handleError);
            mp.setOnInfoListener(this::handleInfo);
            mp.setOnSeekCompleteListener(this::handleSeekComplete);

            Surface surface = new Surface(texture);
            playbackSurface = surface;
            mp.setSurface(surface);
            mp.setDataSource(appContext, videoUri);
            mp.prepareAsync();
        } catch (Exception e) {
            Log.w(TAG, "prepare: " + e);
            prepareFailed = true;
            releasePlayer(false);
            dispatchError(null, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0);
        }
    }

    private void startPlayerLocked() {
        MediaPlayer mp = player;
        if (mp == null || !prepared) return;
        try {
            if (atEnd) {
                // MediaPlayer can restart from PlaybackCompleted, but seeking to zero first keeps
                // the first frame and getCurrentPosition consistent with the requester's intent.
                atEnd = false;
                lastPositionMs = 0;
                seekPending = true;
                seekTargetMs = 0;
                try {
                    mp.seekTo(0, MediaPlayer.SEEK_CLOSEST);
                } catch (IllegalStateException e) {
                    seekPending = false;
                }
            }
            mp.start();
        } catch (IllegalStateException e) {
            Log.w(TAG, "start: " + e);
            wantPlay = false;
        }
    }

    private void handlePrepared(MediaPlayer mp) {
        if (mp != player) return;
        try {
            prepared = true;
            prepareFailed = false;
            atEnd = false;
            int width = mp.getVideoWidth();
            int height = mp.getVideoHeight();
            videoWidth = width;
            videoHeight = height;
            int duration = mp.getDuration();
            lastDurationMs = Math.max(0, duration);
            if (width > 0 && height > 0) {
                final float aspect = (float) width / (float) height;
                queueEvent(() -> renderer.setVideoAspect(aspect));
            }
            if (pendingSeekMs >= 0) {
                int target = pendingSeekMs;
                pendingSeekMs = -1;
                lastPositionMs = target;
                seekPending = true;
                seekTargetMs = target;
                try {
                    mp.seekTo(target, MediaPlayer.SEEK_CLOSEST);
                } catch (IllegalStateException e) {
                    seekPending = false;
                    Log.w(TAG, "prepared seek: " + e);
                }
            }
            if (wantPlay) startPlayerLocked();
        } catch (RuntimeException e) {
            Log.w(TAG, "onPrepared: " + e);
        }
        requestRender();

        MediaPlayer.OnPreparedListener listener = onPreparedListener;
        if (listener != null) {
            try {
                listener.onPrepared(mp);
            } catch (RuntimeException e) {
                Log.w(TAG, "onPrepared listener: " + e);
            }
        }
    }

    private void handleCompletion(MediaPlayer mp) {
        if (mp != player) return;
        atEnd = true;
        wantPlay = false;
        seekPending = false;
        if (lastDurationMs <= 0) lastDurationMs = Math.max(0, safeDuration(mp));
        lastPositionMs = lastDurationMs;
        requestRender();

        MediaPlayer.OnCompletionListener listener = onCompletionListener;
        if (listener != null) {
            try {
                listener.onCompletion(mp);
            } catch (RuntimeException e) {
                Log.w(TAG, "onCompletion listener: " + e);
            }
        }
    }

    private boolean handleError(MediaPlayer mp, int what, int extra) {
        if (mp != player) return false;
        Log.e(TAG, "MediaPlayer error what=" + what + " extra=" + extra);
        wantPlay = false;
        seekPending = false;
        return dispatchError(mp, what, extra);
    }

    private boolean handleInfo(MediaPlayer mp, int what, int extra) {
        if (mp != player) return false;
        if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
            requestRender();
        }
        MediaPlayer.OnInfoListener listener = onInfoListener;
        if (listener != null) {
            try {
                return listener.onInfo(mp, what, extra);
            } catch (RuntimeException e) {
                Log.w(TAG, "onInfo listener: " + e);
            }
        }
        return false;
    }

    private void handleSeekComplete(MediaPlayer mp) {
        if (mp != player) return;
        seekPending = false;
        lastPositionMs = safePosition(mp, seekTargetMs);
        if (lastDurationMs > 0 && lastPositionMs >= lastDurationMs) atEnd = true;
        requestRender();
    }

    /** Forwards the error and, unless the listener handled it, stops playback. */
    private boolean dispatchError(MediaPlayer mp, int what, int extra) {
        boolean handled = false;
        MediaPlayer.OnErrorListener listener = onErrorListener;
        if (listener != null) {
            try {
                handled = listener.onError(mp, what, extra);
            } catch (RuntimeException e) {
                Log.w(TAG, "onError listener: " + e);
                handled = false;
            }
        }
        if (!handled) stopPlayback();
        return handled;
    }

    /** Releases the player and Surface. Safe when called repeatedly or when nothing is playing. */
    private void releasePlayer(boolean rememberPosition) {
        MediaPlayer mp = player;
        player = null;
        if (mp != null) {
            if (rememberPosition) {
                lastPositionMs = safePosition(mp, lastPositionMs);
            }
            try {
                mp.setOnPreparedListener(null);
                mp.setOnCompletionListener(null);
                mp.setOnErrorListener(null);
                mp.setOnInfoListener(null);
                mp.setOnSeekCompleteListener(null);
            } catch (RuntimeException ignored) {
            }
            try {
                mp.setSurface(null);
            } catch (RuntimeException ignored) {
            }
            try {
                mp.reset();
            } catch (RuntimeException ignored) {
            }
            try {
                mp.release();
            } catch (RuntimeException ignored) {
            }
        }
        Surface surface = playbackSurface;
        playbackSurface = null;
        if (surface != null) {
            try {
                surface.release();
            } catch (RuntimeException ignored) {
            }
        }
        prepared = false;
        seekPending = false;
    }

    private int safePosition(MediaPlayer mp, int fallback) {
        try {
            int position = mp.getCurrentPosition();
            return position >= 0 ? position : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private int safeDuration(MediaPlayer mp) {
        try {
            return mp.getDuration();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private void onMain(Runnable runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
        } else {
            mainHandler.post(runnable);
        }
    }

    // ------------------------------------------------------------------------ LUT loading

    private void maybeStartLutLoad() {
        synchronized (lutLock) {
            if (lutLoadStarted) return;
            lutLoadStarted = true;
        }
        try {
            LUT_EXECUTOR.execute(this::loadLutFromAssets);
        } catch (RuntimeException e) {
            Log.w(TAG, "LUT executor: " + e);
            mainHandler.post(() -> notifyLutAvailability(false));
        }
    }

    private void loadLutFromAssets() {
        ParsedLut parsed;
        synchronized (LUT_CACHE_LOCK) {
            parsed = cachedLut;
            if (parsed == null) {
                try (InputStream in = appContext.getAssets().open(LUT_ASSET)) {
                    parsed = parseCube(in);
                    cachedLut = parsed;
                } catch (Throwable t) {
                    Log.e(TAG, "LUT load failed: " + t);
                    mainHandler.post(() -> notifyLutAvailability(false));
                    return;
                }
            }
        }
        lutData = parsed.pixels;
        lutDataSize = parsed.size;
        lutDomainMin = parsed.domainMin;
        lutDomainMax = parsed.domainMax;
        queueEvent(renderer::maybeUploadLut);
    }

    /**
     * Parses an Iridas/Resolve .cube 3D LUT. .cube data is ordered with red varying fastest,
     * which is exactly the x-fastest layout of a GL_TEXTURE_3D (x then y then z), so the parsed
     * stream maps R to x, G to y and B to z with no reordering.
     */
    private static ParsedLut parseCube(InputStream input) throws Exception {
        int size = 0;
        int count = 0;
        double minR = 0.0, minG = 0.0, minB = 0.0;
        double maxR = 1.0, maxG = 1.0, maxB = 1.0;
        byte[] rgba = null;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8), 64 * 1024)) {
            String line;
            boolean first = true;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (first) {
                    first = false;
                    if (line.startsWith("\uFEFF")) line = line.substring(1);
                }
                if (line.isEmpty() || line.startsWith("#")) continue;

                if (line.startsWith("LUT_1D_SIZE")) {
                    throw new IllegalArgumentException("1D LUT is not supported");
                }
                if (line.startsWith("LUT_3D_SIZE")) {
                    String[] parts = line.split("\\s+");
                    if (parts.length < 2) throw new IllegalArgumentException("bad LUT_3D_SIZE");
                    size = Integer.parseInt(parts[1]);
                    if (size < 2 || size > 64) {
                        throw new IllegalArgumentException("unsupported LUT size " + size);
                    }
                    rgba = new byte[size * size * size * 4];
                    continue;
                }
                if (line.startsWith("DOMAIN_MIN")) {
                    double[] v = parseTriple(line);
                    minR = v[0];
                    minG = v[1];
                    minB = v[2];
                    continue;
                }
                if (line.startsWith("DOMAIN_MAX")) {
                    double[] v = parseTriple(line);
                    maxR = v[0];
                    maxG = v[1];
                    maxB = v[2];
                    continue;
                }
                if (line.startsWith("LUT_3D_INPUT_RANGE")) {
                    double[] v = parsePair(line);
                    minR = minG = minB = v[0];
                    maxR = maxG = maxB = v[1];
                    continue;
                }
                if (line.startsWith("TITLE")) continue;

                char firstChar = line.charAt(0);
                if (!(firstChar == '-' || firstChar == '+' || firstChar == '.'
                        || (firstChar >= '0' && firstChar <= '9'))) {
                    continue; // Unknown metadata; .cube readers ignore it.
                }
                if (rgba == null) {
                    throw new IllegalArgumentException("LUT data before LUT_3D_SIZE");
                }
                String[] parts = line.split("\\s+");
                if (parts.length < 3) throw new IllegalArgumentException("bad tuple: " + line);
                int index = count * 4;
                if (index + 3 >= rgba.length) {
                    throw new IllegalArgumentException("too many LUT entries");
                }
                double r = Float.parseFloat(parts[0]);
                double g = Float.parseFloat(parts[1]);
                double b = Float.parseFloat(parts[2]);
                rgba[index] = toByte(r);
                rgba[index + 1] = toByte(g);
                rgba[index + 2] = toByte(b);
                rgba[index + 3] = (byte) 0xFF;
                count++;
            }
        }

        if (size < 2) throw new IllegalArgumentException("missing LUT_3D_SIZE");
        int expected = size * size * size;
        if (rgba == null || count != expected || rgba.length != expected * 4) {
            throw new IllegalArgumentException("expected " + expected + " entries, got " + count);
        }
        ByteBuffer pixels = ByteBuffer.allocateDirect(rgba.length);
        pixels.order(ByteOrder.nativeOrder());
        pixels.put(rgba);
        pixels.flip();
        return new ParsedLut(size, pixels,
                new float[]{(float) minR, (float) minG, (float) minB},
                new float[]{(float) maxR, (float) maxG, (float) maxB});
    }

    private static byte toByte(double value) {
        double v = value < 0.0 ? 0.0 : (value > 1.0 ? 1.0 : value);
        return (byte) Math.round(v * 255.0);
    }

    private static double[] parseTriple(String line) {
        String[] parts = line.split("\\s+");
        if (parts.length < 4) throw new IllegalArgumentException("bad " + line);
        return new double[]{
                Double.parseDouble(parts[1]),
                Double.parseDouble(parts[2]),
                Double.parseDouble(parts[3]),
        };
    }

    private static double[] parsePair(String line) {
        String[] parts = line.split("\\s+");
        if (parts.length < 3) throw new IllegalArgumentException("bad " + line);
        return new double[]{
                Double.parseDouble(parts[1]),
                Double.parseDouble(parts[2]),
        };
    }

    private void notifyLutAvailability(boolean available) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(() -> notifyLutAvailability(available));
            return;
        }
        if (lutAvailabilityKnown && lutAvailable == available) return;
        lutAvailabilityKnown = true;
        lutAvailable = available;
        OnLutAvailabilityListener listener = onLutAvailabilityListener;
        if (listener != null) {
            try {
                listener.onLutAvailability(available);
            } catch (RuntimeException e) {
                Log.w(TAG, "onLutAvailability listener: " + e);
            }
        }
    }

    /** Called on the main thread when a GL context (re)created its external texture. */
    private void onGlVideoTextureReady(boolean replacedTexture) {
        if (replacedTexture && player != null) {
            boolean resume = wantPlay;
            releasePlayer(true);
            wantPlay = resume;
            pendingSeekMs = Math.max(0, lastPositionMs);
            prepareFailed = false;
        }
        if (videoUri != null) preparePlayerIfReady();
    }

    private static final class ParsedLut {
        final int size;
        final ByteBuffer pixels;
        final float[] domainMin;
        final float[] domainMax;

        ParsedLut(int size, ByteBuffer pixels, float[] domainMin, float[] domainMax) {
            this.size = size;
            this.pixels = pixels;
            this.domainMin = domainMin;
            this.domainMax = domainMax;
        }
    }

    // ------------------------------------------------------------------------ renderer

    private final class Renderer implements GLSurfaceView.Renderer,
            SurfaceTexture.OnFrameAvailableListener {

        private int program;
        private int vboId;
        private int oesTextureId;
        private int lutTextureId;

        private int aPosition;
        private int aTexCoord;
        private int uTexMatrix;
        private int uVideoTexture;
        private int uLutTexture;
        private int uLutEnabled;
        private int uLutSize;
        private int uLutDomainMin;
        private int uLutDomainMax;
        private int uDisplayScale;
        private int uDisplayOffset;

        private volatile SurfaceTexture surfaceTexture;
        private volatile boolean videoTextureReady;
        private volatile boolean frameAvailable;
        private boolean hasFrame;
        private boolean frameErrorLogged;

        private int viewWidth;
        private int viewHeight;
        private float videoAspect;

        /** Preview zoom state, written on the UI thread and read on the GL thread. */
        private volatile float displayZoom = 1.0f;
        private volatile float displayPanX;
        private volatile float displayPanY;

        private final float[] texMatrix = new float[16];
        private final float[] identity = new float[16];

        Renderer() {
            identity[0] = 1.0f;
            identity[5] = 1.0f;
            identity[10] = 1.0f;
            identity[15] = 1.0f;
        }

        @Override
        public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            SurfaceTexture old = surfaceTexture;
            surfaceTexture = null;
            videoTextureReady = false;
            frameAvailable = false;
            hasFrame = false;
            program = 0;
            vboId = 0;
            oesTextureId = 0;
            lutTextureId = 0;
            videoAspect = 0.0f;
            System.arraycopy(identity, 0, texMatrix, 0, identity.length);
            if (old != null) {
                try {
                    old.setOnFrameAvailableListener(null);
                    old.release();
                } catch (RuntimeException e) {
                    Log.w(TAG, "release old SurfaceTexture: " + e);
                }
            }

            program = buildProgram();
            if (program == 0) {
                mainHandler.post(() -> notifyLutAvailability(false));
                return;
            }

            aPosition = GLES20.glGetAttribLocation(program, "aPosition");
            aTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord");
            uTexMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix");
            uVideoTexture = GLES20.glGetUniformLocation(program, "uVideoTexture");
            uLutTexture = GLES20.glGetUniformLocation(program, "uLutTexture");
            uLutEnabled = GLES20.glGetUniformLocation(program, "uLutEnabled");
            uLutSize = GLES20.glGetUniformLocation(program, "uLutSize");
            uLutDomainMin = GLES20.glGetUniformLocation(program, "uLutDomainMin");
            uLutDomainMax = GLES20.glGetUniformLocation(program, "uLutDomainMax");
            uDisplayScale = GLES20.glGetUniformLocation(program, "uDisplayScale");
            uDisplayOffset = GLES20.glGetUniformLocation(program, "uDisplayOffset");
            if (aPosition < 0 || aTexCoord < 0 || uTexMatrix < 0
                    || uDisplayScale < 0 || uDisplayOffset < 0) {
                Log.e(TAG, "shader location lookup failed");
                GLES20.glDeleteProgram(program);
                program = 0;
                mainHandler.post(() -> notifyLutAvailability(false));
                return;
            }

            createQuadBuffer();
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
            GLES20.glDisable(GLES20.GL_BLEND);
            GLES20.glDisable(GLES20.GL_CULL_FACE);

            createVideoTexture();
            maybeStartLutLoad();
            maybeUploadLut();

            final boolean replaced = old != null;
            mainHandler.post(() -> onGlVideoTextureReady(replaced));
        }

        @Override
        public void onSurfaceChanged(GL10 gl, int width, int height) {
            viewWidth = Math.max(1, width);
            viewHeight = Math.max(1, height);
            GLES20.glViewport(0, 0, viewWidth, viewHeight);
            requestRender();
        }

        @Override
        public void onDrawFrame(GL10 gl) {
            int width = Math.max(1, viewWidth);
            int height = Math.max(1, viewHeight);
            GLES20.glViewport(0, 0, width, height);
            GLES20.glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

            if (program == 0 || !videoTextureReady) return;
            SurfaceTexture texture = surfaceTexture;
            if (texture == null) return;

            if (frameAvailable) {
                frameAvailable = false;
                try {
                    texture.updateTexImage();
                    texture.getTransformMatrix(texMatrix);
                    hasFrame = true;
                } catch (RuntimeException e) {
                    if (!frameErrorLogged) {
                        frameErrorLogged = true;
                        Log.w(TAG, "updateTexImage: " + e);
                    }
                }
            }
            if (!hasFrame) return;

            float aspect = videoAspect;
            float halfWidth = 1.0f;
            float halfHeight = 1.0f;
            if (aspect > 0.01f) {
                float viewAspect = (float) width / (float) height;
                if (viewAspect > aspect) {
                    halfWidth = aspect / viewAspect;
                } else {
                    halfHeight = viewAspect / aspect;
                }
            }
            float zoom = Math.max(1.0f, Math.min(5.0f, displayZoom));
            float scaleX = Math.max(0.0001f, halfWidth * zoom);
            float scaleY = Math.max(0.0001f, halfHeight * zoom);
            float offsetX = displayPanX / (width * 0.5f);
            float offsetY = -displayPanY / (height * 0.5f);

            GLES20.glUseProgram(program);
            GLES20.glUniform2f(uDisplayScale, scaleX, scaleY);
            GLES20.glUniform2f(uDisplayOffset, offsetX, offsetY);
            GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0);
            GLES20.glUniform1i(uLutEnabled, (lutEnabled && lutTextureId != 0) ? 1 : 0);
            GLES20.glUniform1f(uLutSize, Math.max(2, lutDataSize));
            float[] domainMin = lutDomainMin;
            float[] domainMax = lutDomainMax;
            GLES20.glUniform3f(uLutDomainMin, domainMin[0], domainMin[1], domainMin[2]);
            GLES20.glUniform3f(uLutDomainMax, domainMax[0], domainMax[1], domainMax[2]);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId);
            GLES20.glUniform1i(uVideoTexture, 0);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES30.GL_TEXTURE_3D, lutTextureId);
            GLES20.glUniform1i(uLutTexture, 1);

            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId);
            GLES20.glEnableVertexAttribArray(aPosition);
            GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false,
                    4 * 4, 0);
            GLES20.glEnableVertexAttribArray(aTexCoord);
            GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false,
                    4 * 4, 2 * 4);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(aPosition);
            GLES20.glDisableVertexAttribArray(aTexCoord);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        }

        @Override
        public void onFrameAvailable(SurfaceTexture texture) {
            frameAvailable = true;
            requestRender();
        }

        void setVideoAspect(float aspect) {
            if (aspect > 0.01f) {
                videoAspect = aspect;
                requestRender();
            }
        }

        void setDisplayTransform(float zoom, float panX, float panY) {
            displayZoom = Math.max(1.0f, Math.min(5.0f, zoom));
            displayPanX = panX;
            displayPanY = panY;
        }

        void clearVideoAspect() {
            videoAspect = 0.0f;
            requestRender();
        }

        /** Marks the external texture unusable immediately, before the GL cleanup runs. */
        void invalidateVideoTexture() {
            videoTextureReady = false;
        }

        /**
         * Runs on the GL thread. Creates the external texture after a stop or a surface loss and
         * asks the UI thread to attach a fresh MediaPlayer once it exists.
         */
        void ensureVideoTexture() {
            if (program == 0) return;
            if (!videoTextureReady) createVideoTexture();
            if (videoTextureReady) {
                maybeUploadLut();
                mainHandler.post(() -> onGlVideoTextureReady(false));
            }
        }

        /** Runs on the GL thread; deletes both video and LUT textures. */
        void releasePlaybackTextures() {
            releaseVideoTexture();
            if (lutTextureId != 0) {
                int[] textures = {lutTextureId};
                GLES20.glDeleteTextures(1, textures, 0);
                lutTextureId = 0;
            }
            hasFrame = false;
        }

        private void createQuadBuffer() {
            int[] buffers = new int[1];
            GLES20.glGenBuffers(1, buffers, 0);
            vboId = buffers[0];
            if (vboId == 0) {
                Log.e(TAG, "glGenBuffers failed");
                return;
            }
            ByteBuffer bytes = ByteBuffer.allocateDirect(QUAD.length * 4);
            bytes.order(ByteOrder.nativeOrder());
            FloatBuffer quad = bytes.asFloatBuffer();
            quad.put(QUAD);
            quad.position(0);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, QUAD.length * 4, quad,
                    GLES20.GL_STATIC_DRAW);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        }

        private void createVideoTexture() {
            releaseVideoTexture();
            int[] textures = new int[1];
            GLES20.glGenTextures(1, textures, 0);
            if (textures[0] == 0) {
                Log.e(TAG, "glGenTextures (external) failed");
                return;
            }
            oesTextureId = textures[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0);

            try {
                SurfaceTexture texture = new SurfaceTexture(oesTextureId);
                texture.setOnFrameAvailableListener(this);
                surfaceTexture = texture;
                videoTextureReady = true;
                frameAvailable = false;
                hasFrame = false;
                frameErrorLogged = false;
                System.arraycopy(identity, 0, texMatrix, 0, identity.length);
            } catch (RuntimeException e) {
                Log.e(TAG, "SurfaceTexture: " + e);
                releaseVideoTexture();
            }
        }

        private void releaseVideoTexture() {
            videoTextureReady = false;
            SurfaceTexture texture = surfaceTexture;
            surfaceTexture = null;
            if (texture != null) {
                try {
                    texture.setOnFrameAvailableListener(null);
                    texture.release();
                } catch (RuntimeException e) {
                    Log.w(TAG, "release SurfaceTexture: " + e);
                }
            }
            if (oesTextureId != 0) {
                int[] textures = {oesTextureId};
                GLES20.glDeleteTextures(1, textures, 0);
                oesTextureId = 0;
            }
            frameAvailable = false;
            hasFrame = false;
        }

        private void maybeUploadLut() {
            if (program == 0 || lutTextureId != 0) return;
            ByteBuffer source = lutData;
            int size = lutDataSize;
            if (source == null || size < 2) return;

            drainGlErrors();
            int[] textures = new int[1];
            GLES30.glGenTextures(1, textures, 0);
            if (textures[0] == 0) {
                Log.e(TAG, "glGenTextures (LUT) failed");
                mainHandler.post(() -> notifyLutAvailability(false));
                return;
            }
            int texture = textures[0];
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, texture);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D,
                    GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D,
                    GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D,
                    GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D,
                    GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D,
                    GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE);
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);

            // Duplicate the cached buffer so concurrent views cannot race on its position.
            ByteBuffer data = source.duplicate();
            data.position(0);
            GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA8,
                    size, size, size, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, data);
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
            int error = GLES20.glGetError();
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0);

            if (error != GLES20.GL_NO_ERROR) {
                Log.e(TAG, "LUT upload failed: 0x" + Integer.toHexString(error));
                int[] stale = {texture};
                GLES20.glDeleteTextures(1, stale, 0);
                mainHandler.post(() -> notifyLutAvailability(false));
                return;
            }

            lutTextureId = texture;
            mainHandler.post(() -> notifyLutAvailability(true));
            requestRender();
        }

        private void drainGlErrors() {
            // Clear stale errors so the upload check below is meaningful.
            while (GLES20.glGetError() != GLES20.GL_NO_ERROR) {
                // The driver eventually returns NO_ERROR.
            }
        }

        private int buildProgram() {
            int vertex = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER);
            if (vertex == 0) return 0;
            int fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
            if (fragment == 0) {
                GLES20.glDeleteShader(vertex);
                return 0;
            }
            int result = GLES20.glCreateProgram();
            if (result == 0) {
                GLES20.glDeleteShader(vertex);
                GLES20.glDeleteShader(fragment);
                return 0;
            }
            GLES20.glAttachShader(result, vertex);
            GLES20.glAttachShader(result, fragment);
            GLES20.glLinkProgram(result);
            int[] linked = new int[1];
            GLES20.glGetProgramiv(result, GLES20.GL_LINK_STATUS, linked, 0);
            GLES20.glDeleteShader(vertex);
            GLES20.glDeleteShader(fragment);
            if (linked[0] == 0) {
                Log.e(TAG, "program link: " + GLES20.glGetProgramInfoLog(result));
                GLES20.glDeleteProgram(result);
                return 0;
            }
            return result;
        }

        private int compileShader(int type, String source) {
            int shader = GLES20.glCreateShader(type);
            if (shader == 0) return 0;
            GLES20.glShaderSource(shader, source);
            GLES20.glCompileShader(shader);
            int[] compiled = new int[1];
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
            if (compiled[0] == 0) {
                Log.e(TAG, "shader compile: " + GLES20.glGetShaderInfoLog(shader));
                GLES20.glDeleteShader(shader);
                return 0;
            }
            return shader;
        }
    }
}
