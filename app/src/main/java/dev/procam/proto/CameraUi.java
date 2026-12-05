package dev.procam.proto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The viewfinder. In landscape it keeps a narrow control rail on each side and fits the
 * picture between them; in portrait the side rails become one compact control row plus a row
 * of toggles above the readout bar. The top-left cluster carries record time, format and look;
 * the top-right pill always carries the wall clock and battery. Below the picture, shutter,
 * ISO, white balance, exposure bias and remaining time stay visible while the chrome is awake.
 * Focus / exposure, AE/AF lock, grid, histogram, level and the zoom slider are drawn over the
 * picture. The chrome fades after inactivity and a tap wakes it; the record button, elapsed
 * time and clock / battery chip remain in the minimal state. Motion uses springs
 * ({@link Spring}); the layout follows the camera cut-out.
 */
final class CameraUi extends View implements Choreographer.FrameCallback {
    interface Callbacks {
        void onShutter();

        void onGallery();

        void onSettings();

        void onLiveView(boolean on);

        void onLock(boolean on);

        void onStabilization(boolean on);

        void onNoiseReduction(boolean on);

        void onToneMapping(boolean on);

        void onLookToggle();

        void onResolutionCycle();

        void onFpsCycle();

        /** nx, ny: 0..1 of the picture; lock = long press (AE/AF lock) */
        void onFocus(float nx, float ny, boolean lock);

        void onExposureBias(float ev);

        /** Optional: the in-UI minimal-mode toggle was used, so the choice can be persisted. */
        default void onMinimalMode(boolean on) {
        }

        /** A lens (camera id) was chosen from the lens picker. */
        void onLens(String id);

        /** Zoom ratio of the logical camera (0.6, 1, 3.9, ...), from a chip or a pinch. */
        void onZoom(float ratio);

        /** The bars' sizes: the picture is drawn in the space they leave. */
        void onPadding(int left, int right, int bottom);
    }

    private static final int YELLOW = 0xFFFFD60A, RED = 0xFFFF3B30, WHITE = 0xFFFFFFFF,
            GREY = 0xFF98989F, TILE = 0xFF1C1C1E, TILE_ON = 0xFF2C2C2E, BAR = 0xFF000000;

    private final Callbacks cb;
    private final float dp;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint value = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Matrix thumbMatrix = new Matrix();
    private final Path path = new Path();

    // chrome (all side / bottom controls) auto-hides; the clock and battery stay
    private static final long AUTO_HIDE_MS = 4000;
    private final Spring chrome = new Spring(0.34, 1, 1);
    private final DateFormat clockFormat;
    private String clockText = "";
    private boolean minimalMode, pressedFromHidden;
    private final RectF statusBounds = new RectF();
    private final RectF statusToggleBounds = new RectF();
    // top-left cluster: format, frame rate, look; the record chip is persistent
    private final RectF recBounds = new RectF();
    private final RectF resBounds = new RectF();
    private final RectF fpsBounds = new RectF();
    private final RectF lookBounds = new RectF();

    // state
    private boolean recording, live, locked, stab = true, nr = true, tone = true, grid, histOn = true, audioOn = true;
    private String look = "Rec.709", res = "4K";
    private int fps = 24, outW = 3840, outH = 2160;
    private long recStart;
    private Bitmap thumb;
    private int insetL, insetR, insetT, insetB;
    private Engine.Readout readout;
    private int storageMin = -1, battery = -1;
    private boolean charging;

    // animation
    private final Spring shutterMorph = new Spring(0.35, 0.8, 0);
    private final Spring shutterPress = new Spring(0.25, 0.6, 1);
    private final Spring[] press = new Spring[12];
    private final Spring[] glow = new Spring[5];          // toggle on/off cross-fade
    private final Spring focusScale = new Spring(0.32, 0.72, 1);
    private final Spring focusAlpha = new Spring(0.3, 1, 0);
    private final Spring timerRed = new Spring(0.3, 1, 0);
    private final Spring thumbPop = new Spring(0.4, 0.65, 1);
    private final Spring sunOffset = new Spring(0.18, 1, 0);
    private final Spring audioLevel = new Spring(0.12, 1, 0);
    private final Spring hudAlpha = new Spring(0.3, 1, 0);
    private final Spring lensMenuA = new Spring(0.3, 0.82, 0);
    private java.util.List<DeviceSetup.Lens> lenses = new java.util.ArrayList<>();
    private String lensId;
    private boolean lensMenu;
    // zoom slider
    private float[] zoomPresets = {1f};
    private String[] zoomLabels = {"1×"};
    private float zoom = 1f, zoomMin = 0.6f, zoomMax = 10f;
    private float pinchStartZoom, pinchStartDist;
    private boolean pinching, zoomDragging;
    private float zoomTrackL, zoomTrackR, zoomTrackY;
    private int zoomNearPreset = -1;
    private long zoomSentAt;
    private final Spring zoomSlide = new Spring(0.32, 0.86, 0.34);
    private final Spring zoomThumb = new Spring(0.22, 0.7, 1);
    private final Spring cover = new Spring(0.32, 1, 1);          // loading cover over the picture
    private final Spring levelAlpha = new Spring(0.3, 1, 0);
    private String hudText, switchLabel;
    private float levelDeg = Float.NaN;
    private final Runnable hideHud = () -> { hudAlpha.to(0); kick(); };
    private long lastFrameNs;
    private boolean animating;

    // focus
    private float focusPx = -1, focusPy = -1;
    private float bias;
    private long focusShownAt;

    // touch
    private int pressed = -1;
    private float downX, downY, biasAtDown;
    private boolean dragBias, longFired;
    private final Runnable longPress = () -> {
        if (pressed != CameraUi.PICTURE) return;
        longFired = true;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        focusTap(downX, downY, true);
    };

    /** Fades the chrome out when nothing has happened for a while. Fingers / lens menu pause it. */
    private final Runnable autoHide = new Runnable() {
        @Override
        public void run() {
            if (pressed != -1 || zoomDragging || pinching || dragBias || cover.target > 0.5) {
                postDelayed(this, 1200);
                return;
            }
            if (lensMenu) setLensMenu(false);
            chrome.to(0);
            kick();
        }
    };

    /** Wall clock in the persistent status overlay; wakes at the next minute boundary. */
    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            invalidate();
            long now = System.currentTimeMillis();
            postDelayed(this, 60000 - now % 60000 + 100);
        }
    };

    private static final int T_LIVE = 0, T_LOCK = 1, T_STAB = 2, T_NR = 3, T_TONE = 4,
            B_SHUTTER = 5, B_GALLERY = 6, B_SETTINGS = 7, B_LOOK = 8, B_RES = 9, B_FPS = 10, B_LENS = 11,
            B_MINIMAL = 12,
            ZOOM_CHIP = 300, ZOOM_SLIDER = 400, MENU_ROW = 200, PICTURE = 100;
    private static final String[] TILE_LABELS = {"LIVE", "AE/AF", "STAB", "NR", "TONE"};

    CameraUi(Context c, Callbacks cb) {
        super(c);
        this.cb = cb;
        dp = c.getResources().getDisplayMetrics().density;
        clockFormat = android.text.format.DateFormat.getTimeFormat(c);
        updateClock();
        for (int i = 0; i < press.length; i++) press[i] = new Spring(0.28, 0.55, 1);
        for (int i = 0; i < glow.length; i++) glow[i] = new Spring(0.3, 1, 0);
        value.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        value.setTextAlign(Paint.Align.CENTER);
        value.setFontFeatureSettings("tnum");
        value.setColor(WHITE);
        label.setTypeface(Typeface.create(Typeface.DEFAULT, 500, false));
        label.setTextAlign(Paint.Align.CENTER);
        label.setLetterSpacing(0.06f);
        label.setColor(GREY);
        chrome.snap(1);
        setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(android.view.WindowInsets.Type.displayCutout()
                    | android.view.WindowInsets.Type.navigationBars());
            insetL = s.left;
            insetR = s.right;
            insetT = s.top;
            insetB = s.bottom;
            reportPadding();
            invalidate();
            return ins;
        });
        syncGlow(true);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateClock();
        removeCallbacks(clockTick);
        postDelayed(clockTick, 60000 - System.currentTimeMillis() % 60000 + 100);
        if (minimalMode) {
            removeCallbacks(autoHide);
            chrome.snap(0);
            kick();
        } else {
            showControls();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(autoHide);
        removeCallbacks(clockTick);
        removeCallbacks(hideHud);
        removeCallbacks(longPress);
        super.onDetachedFromWindow();
    }

    // ------------------------------------------------------------------ state from the app

    void setRecording(boolean r) {
        recording = r;
        if (r) recStart = SystemClock.elapsedRealtime();
        shutterMorph.to(r ? 1 : 0);
        timerRed.to(r ? 1 : 0);
        showControls();
    }

    void setLive(boolean on) { live = on; syncGlow(false); }
    void setStab(boolean on) { stab = on; syncGlow(false); }
    void setNr(boolean on) { nr = on; syncGlow(false); }
    void setTone(boolean on) { tone = on; syncGlow(false); }
    void setGrid(boolean on) { grid = on; invalidate(); }
    void setHistogram(boolean on) { histOn = on; invalidate(); }
    void setAudioMeter(boolean on) { audioOn = on; invalidate(); }
    void setLook(String l) { look = l; invalidate(); }

    void setLenses(java.util.List<DeviceSetup.Lens> list, String current) {
        lenses = list;
        lensId = current;
        invalidate();
    }

    void setZoomPresets(float[] presets, String[] labels, float current, float min, float max) {
        if (presets != null && presets.length > 0) {
            zoomPresets = presets;
            zoomLabels = labels != null && labels.length == presets.length ? labels : null;
        }
        zoomMin = Math.max(0.1f, min);
        zoomMax = Math.max(zoomMin + 0.01f, max);
        zoom = Math.max(zoomMin, Math.min(zoomMax, current));
        zoomSlide.snap(zoomPos(zoom));
        invalidate();
    }

    void setZoom(float current) {
        zoom = Math.max(zoomMin, Math.min(zoomMax, current));
        zoomSlide.snap(zoomPos(zoom));
        invalidate();
    }

    private float zoomPos(float ratio) {
        if (zoomMax <= zoomMin) return 0;
        return (float) (Math.log(ratio / zoomMin) / Math.log(zoomMax / zoomMin));
    }

    private float posZoom(float t) {
        t = Math.max(0, Math.min(1, t));
        return (float) (zoomMin * Math.pow(zoomMax / zoomMin, t));
    }

    private DeviceSetup.Lens currentLens() {
        for (DeviceSetup.Lens l : lenses) if (l.id.equals(lensId)) return l;
        return null;
    }

    void setFormat(String res, int fps, int outW, int outH) {
        this.res = res;
        this.fps = fps;
        this.outW = outW;
        this.outH = outH;
        invalidate();
    }

    void setLocked(boolean on) {
        locked = on;
        syncGlow(false);
        if (on && focusPx >= 0) {
            focusShownAt = SystemClock.elapsedRealtime();
            focusAlpha.to(1);
            focusScale.velocity = -3;
        }
        kick();
    }

    void setThumbnail(Bitmap b) {
        thumb = b;
        thumbPop.snap(0.55);
        thumbPop.to(1);
        kick();
    }

    void setReadout(Engine.Readout r) {
        readout = r;
        audioLevel.to(Math.max(0, Math.min(1, (r.audioDb + 60) / 60)));
        kick();
    }

    void setDeviceStatus(int storageMinutes, int batteryPct, boolean charging) {
        storageMin = storageMinutes;
        battery = batteryPct;
        this.charging = charging;
        invalidate();
    }

    /** A short status message under the readout row ("Noise Reduction Off"), fading out. */
    void showHud(String text) {
        hudText = text;
        hudAlpha.to(1);
        removeCallbacks(hideHud);
        postDelayed(hideHud, 1400);
        showControls();
    }

    /** Loading cover over the picture while the camera (re)starts; null lifts it. */
    void setSwitching(String label) {
        if (label != null) switchLabel = label;
        cover.to(label != null ? 1 : 0);
        if (label == null) {
            if (minimalMode) {
                removeCallbacks(autoHide);
                chrome.to(0);
                kick();
            } else {
                showControls();
            }
        } else {
            kick();
        }
    }

    boolean isSwitching() {
        return cover.target > 0.5;
    }

    /**
     * Minimal mode: when the chrome is idle only the record button, the lens / zoom
     * indicator, the clock and the battery remain. Revive the full chrome with a tap.
     * Wire this to a persisted setting from the app if the choice should survive a restart.
     */
    void setMinimalMode(boolean on) {
        if (minimalMode == on) return;
        minimalMode = on;
        if (on) {
            removeCallbacks(autoHide);
            chrome.to(0);
        } else {
            showControls();
        }
        kick();
    }

    boolean isMinimalMode() {
        return minimalMode;
    }

    /** Horizon tilt on screen (degrees, NaN = unknown); shown with the grid like a phone level. */
    void setLevel(float deg) {
        levelDeg = deg;
        if (grid) invalidate();
    }

    void hideFocus() {
        focusAlpha.to(0);
        bias = 0;
        sunOffset.to(0);
        kick();
    }

    private void syncGlow(boolean snap) {
        boolean[] on = {live, locked, stab, nr, tone};
        for (int i = 0; i < glow.length; i++) {
            if (snap) glow[i].snap(on[i] ? 1 : 0); else glow[i].to(on[i] ? 1 : 0);
        }
        kick();
    }

    /** Shows the chrome and restarts the inactivity timer. */
    private void showControls() {
        chrome.to(1);
        removeCallbacks(autoHide);
        postDelayed(autoHide, AUTO_HIDE_MS);
        kick();
    }

    private boolean chromeHidden() {
        return chrome.f() < 0.25f;
    }

    private void updateClock() {
        clockText = clockFormat.format(new Date());
    }

    // ------------------------------------------------------------------ layout

    private static final float PORTRAIT_PANEL_DP = 184;

    private boolean portrait() { return getHeight() > getWidth(); }

    private float leftBar() { return insetL + (portrait() ? 0 : 84 * dp); }
    private float rightBar() { return insetR + (portrait() ? 0 : 112 * dp); }
    private float leftX() { return insetL + 42 * dp; }
    private float rightX() { return getWidth() - insetR - 56 * dp; }
    private float midY() { return getHeight() / 2f; }
    private float settingsY() { return portrait() ? portraitMainY() : insetT + 46 * dp; }
    private float lookY() { return portrait() ? portraitMainY() : midY() + 74 * dp; }
    private float galleryY() { return portrait() ? portraitMainY() : getHeight() - insetB - 46 * dp; }
    /** Lens button: between the settings button and the shutter. */
    private float lensY() { return portrait() ? portraitMainY() : (settingsY() + 26 * dp + midY() - 44 * dp) / 2; }

    /** Portrait: one compact row of controls above the readout bar. */
    private float portraitMainY() { return getHeight() - insetB - 80 * dp; }
    private float portraitToggleY() { return getHeight() - insetB - 160 * dp; }
    private float portraitToggleSpacing() {
        float room = getWidth() - insetL - insetR - 42 * dp;
        return Math.max(38 * dp, Math.min(52 * dp, room / 4f));
    }

    private float shutterX() { return portrait() ? getWidth() / 2f : rightX(); }
    private float shutterY() { return portrait() ? portraitMainY() : midY(); }
    /** A larger, thumb-friendly record button in both orientations. */
    private float shutterRing() { return 40 * dp; }
    private float galleryX() { return portrait() ? insetL + 30 * dp : rightX(); }
    private float settingsX() { return portrait() ? getWidth() - insetR - 30 * dp : rightX(); }
    private float lookX() { return portrait() ? insetL + 88 * dp : rightX(); }
    private float lensButtonX() { return portrait() ? getWidth() - insetR - 86 * dp : rightX(); }
    private float tileHalf() { return (portrait() ? 21 : 27) * dp; }
    private float tileIcon() { return (portrait() ? 19 : 23) * dp; }

    /** Lens picker rows: beside the right bar in landscape, above the main row in portrait. */
    private RectF menuRow(int k) {
        float rowH = 44 * dp;
        if (portrait()) {
            float w = Math.min(232 * dp, getWidth() - insetL - insetR - 24 * dp);
            float right = getWidth() - insetR - 12 * dp;
            float bottom = portraitMainY() - 44 * dp;
            float top = Math.max(insetT + 12 * dp, bottom - rowH * lenses.size());
            return new RectF(right - w, top + rowH * k, right, top + rowH * (k + 1));
        }
        float w = 176 * dp, right = getWidth() - rightBar() - 10 * dp;
        float top = lensY() - 22 * dp;
        top = Math.min(top, getHeight() - insetB - 12 * dp - rowH * lenses.size());
        return new RectF(right - w, top + rowH * k, right, top + rowH * (k + 1));
    }

    /** Toggle tiles: a column on the left in landscape, one horizontal row in portrait. */
    private float tileY(int i) {
        if (portrait()) return portraitToggleY();
        float top = insetT + 34 * dp, bottom = getHeight() - insetB - 34 * dp;
        float gap = Math.min(66 * dp, (bottom - top) / 4f);
        return midY() + (i - 2) * gap;
    }

    private float tileX(int i) {
        if (!portrait()) return leftX();
        return getWidth() / 2f + (i - 2) * portraitToggleSpacing();
    }

    /** Status bar along the bottom, below the picture. */
    private float bottomBar() {
        return insetB + (portrait() ? PORTRAIT_PANEL_DP * dp : 42 * dp);
    }

    private void reportPadding() {
        cb.onPadding(Math.round(leftBar()), Math.round(rightBar()), Math.round(bottomBar()));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        reportPadding();
        if (minimalMode) {
            removeCallbacks(autoHide);
            chrome.to(0);
            kick();
        } else {
            showControls();
        }
    }

    /** The picture rectangle: exactly the engine's preview viewport. */
    private RectF picture() {
        int[] v = Engine.fitViewport(getWidth(), getHeight(), Math.round(leftBar()), Math.round(rightBar()),
                Math.round(bottomBar()), outW, outH);
        // GL's origin is bottom-left; flip to view coordinates
        return new RectF(v[0], getHeight() - v[1] - v[3], v[0] + v[2], getHeight() - v[1]);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        RectF pic = picture();
        // the bars: solid black, the picture never runs under them
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(BAR);
        c.drawRect(0, 0, pic.left, getHeight(), p);
        c.drawRect(pic.right, 0, getWidth(), getHeight(), p);
        c.drawRect(pic.left, 0, pic.right, pic.top, p);
        c.drawRect(pic.left, pic.bottom, pic.right, getHeight(), p);

        float ca = Math.max(0, Math.min(1, chrome.f()));
        if (grid && ca > 0.003f) {
            if (ca > 0.997f) {
                drawGrid(c, pic);
                drawLevel(c, pic);
            } else {
                int layer = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (255 * ca));
                drawGrid(c, pic);
                drawLevel(c, pic);
                c.restoreToCount(layer);
            }
        }
        drawCover(c, pic);
        roundCorners(c, pic);
        drawFocus(c, pic);
        if (ca > 0.003f) {
            if (ca > 0.997f) {
                drawChrome(c, pic);
            } else {
                int layer = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (255 * ca));
                drawChrome(c, pic);
                c.restoreToCount(layer);
            }
        }
        drawMinimal(c, pic);
        drawRecordingChip(c);
        drawStatus(c);
        if (recording) postInvalidateDelayed(250);
    }

    /** Everything that auto-hides: readouts, toggles, side / bottom controls, overlays. */
    private void drawChrome(Canvas c, RectF pic) {
        if (histOn && readout != null) drawHistogram(c, pic);
        drawReadoutBar(c, pic);
        drawTiles(c);
        drawRight(c);
        drawZoomSlider(c, pic);
        drawLensMenu(c);
        drawStatusCluster(c);
        drawHud(c);
    }

    /** Persistent top-corner clock + battery, and the small minimal-mode toggle when awake. */
    private void drawStatus(Canvas c) {
        RectF r = statusRect();
        statusBounds.set(r);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x66000000);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, 0.6f * dp));
        p.setColor(0x26FFFFFF);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p);

        float cy = r.centerY(), x = r.left + 9 * dp;
        value.setTextSize(11.5f * dp);
        value.setTextAlign(Paint.Align.LEFT);
        value.setColor(WHITE);
        c.drawText(clockText, x, cy + 4 * dp, value);
        x += value.measureText(clockText) + 9 * dp;

        boolean low = battery >= 0 && battery <= 15 && !charging;
        if (charging) {
            Icons.stroke(p, 9 * dp, 0xFF30D158);
            drawBolt(c, p, x + 3 * dp, cy, 9 * dp);
            x += 8 * dp;
        }
        Icons.stroke(p, 15 * dp, charging ? 0xFF30D158 : low ? 0xFFFF6961 : 0xB3FFFFFF);
        Icons.battery(c, p, x + 8 * dp, cy, 15 * dp, Math.max(0, battery) / 100f, low);
        x += 18 * dp;
        String pct = battery < 0 ? "—" : battery + "%";
        value.setTextSize(11.5f * dp);
        value.setColor(low ? 0xFFFF6961 : charging ? 0xFF6EE7A0 : WHITE);
        c.drawText(pct, x, cy + 4 * dp, value);
        value.setTextAlign(Paint.Align.CENTER);
        value.setColor(WHITE);

        // compact minimal-mode toggle, only while the chrome is awake and when it fits
        float t = 26 * dp;
        statusToggleBounds.set(r.left - 6 * dp - t, r.top, r.left - 6 * dp, r.bottom);
        float ta = Math.max(0, Math.min(1, (chrome.f() - 0.15f) / 0.35f));
        if (ta <= 0.01f || !statusToggleVisible()) return;
        p.setStyle(Paint.Style.FILL);
        p.setColor(minimalMode ? YELLOW : 0x66000000);
        p.setAlpha((int) (255 * ta));
        c.drawRoundRect(statusToggleBounds, t / 2, t / 2, p);
        p.setAlpha(255);
        Icons.stroke(p, 14 * dp, minimalMode ? 0xFF000000 : WHITE);
        drawMinimalIcon(c, p, statusToggleBounds.centerX(), statusToggleBounds.centerY(), 14 * dp);
        p.setAlpha(255);
    }

    /**
     * While the chrome is idle only the record button remains here; the elapsed time and the
     * clock / battery chip are drawn separately so they survive the fade too.
     */
    private void drawMinimal(Canvas c, RectF pic) {
        float a = 1 - Math.min(1, chrome.f());
        if (a < 0.01f) return;
        int layer = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (255 * a));

        // record / stop button, at the same place as the full chrome so it never jumps
        float x = shutterX(), y = shutterY(), ring = shutterRing();
        float ps = shutterPress.f();
        c.save();
        c.scale(ps, ps, x, y);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3.5f * dp);
        p.setColor(WHITE);
        c.drawCircle(x, y, ring, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(RED);
        float m = shutterMorph.f(), inner = ring - 6 * dp;
        float half = lerp(inner, (portrait() ? 11 : 14) * dp, m);
        float radius = lerp(inner, (portrait() ? 4 : 5) * dp, m);
        rf.set(x - half, y - half, x + half, y + half);
        c.drawRoundRect(rf, radius, radius, p);
        c.restore();
        c.restoreToCount(layer);
    }

    private float statusTop() {
        return portrait() ? insetT + 10 * dp
                : Math.max(insetT + 10 * dp, picture().top + 10 * dp);
    }

    private float statusLeftEdge() {
        return portrait() ? insetL + 12 * dp : picture().left + 12 * dp;
    }

    private RectF statusRect() {
        value.setTextSize(11.5f * dp);
        String pct = battery < 0 ? "—" : battery + "%";
        float w = 18 * dp + value.measureText(clockText) + 9 * dp
                + (charging ? 8 * dp : 0) + 18 * dp + value.measureText(pct);
        float right = portrait() ? getWidth() - insetR - 12 * dp : picture().right - 12 * dp;
        float top = statusTop();
        right = Math.min(right, getWidth() - insetR - 8 * dp);
        float left = Math.max(insetL + 32 * dp, right - w);
        return new RectF(left, top, left + w, top + 26 * dp);
    }

    /**
     * Top-left status cluster: record time, format, frame rate and look. Laid out from one
     * source so drawing and hit-testing cannot drift apart; the look chip drops to a second
     * row on narrow screens instead of colliding with the clock.
     */
    private void layoutStatusChips() {
        float x = statusLeftEdge(), y = statusTop(), h = 26 * dp;
        if (recording) {
            recBounds.set(x, y, x + 80 * dp, y + h);
            x += 83 * dp;
        } else {
            recBounds.setEmpty();
        }
        resBounds.set(x, y, x + 46 * dp, y + h);
        x += 49 * dp;
        fpsBounds.set(x, y, x + 32 * dp, y + h);
        x += 35 * dp;
        lookBounds.set(x, y, x + 56 * dp, y + h);
        if (lookBounds.right > statusRect().left - 4 * dp) {
            lookBounds.offsetTo(statusLeftEdge(), y + 32 * dp);
        }
    }

    private float statusClusterRight() {
        return Math.max(resBounds.right, Math.max(fpsBounds.right, lookBounds.right));
    }

    private boolean statusToggleVisible() {
        layoutStatusChips();
        return getWidth() >= 350 * dp && statusToggleBounds.left > statusClusterRight() + 3 * dp;
    }

    /** Elapsed recording time: part of the status cluster, but never hidden. */
    private void drawRecordingChip(Canvas c) {
        if (!recording) return;
        layoutStatusChips();
        RectF r = recBounds;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x8C000000);
        c.drawRoundRect(r, 8 * dp, 8 * dp, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f * dp);
        p.setColor(0x33FFFFFF);
        c.drawRoundRect(r, 8 * dp, 8 * dp, p);

        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFF3B30);
        if ((SystemClock.elapsedRealtime() / 500) % 2 != 0) p.setAlpha(110);
        c.drawCircle(r.left + 12 * dp, r.centerY(), 4 * dp, p);
        p.setAlpha(255);

        long secs = (SystemClock.elapsedRealtime() - recStart) / 1000;
        String t = String.format(Locale.US, "%02d:%02d:%02d", secs / 3600, (secs / 60) % 60, secs % 60);
        value.setTextSize(11.5f * dp);
        value.setTextAlign(Paint.Align.LEFT);
        value.setColor(WHITE);
        c.drawText(t, r.left + 22 * dp, r.centerY() + 4 * dp, value);
        value.setTextAlign(Paint.Align.CENTER);
    }

    /** Top-left format / look cluster; it fades out with the rest of the chrome. */
    private void drawStatusCluster(Canvas c) {
        layoutStatusChips();
        statusChip(c, resBounds, B_RES, res, false, 11.5f);
        statusChip(c, fpsBounds, B_FPS, String.valueOf(fps), false, 11.5f);
        boolean log = !look.equals("Rec.709");
        String lt = log ? look.toUpperCase(Locale.US) : "709";
        statusChip(c, lookBounds, B_LOOK, lt, log, 10f);
    }

    private void statusChip(Canvas c, RectF r, int id, String text, boolean accent, float sizeDp) {
        if (r.isEmpty()) return;
        float s = press[id].f();
        c.save();
        c.scale(s, s, r.centerX(), r.centerY());
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(accent ? YELLOW : 0x8C000000);
        c.drawRoundRect(r, 8 * dp, 8 * dp, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f * dp);
        p.setColor(0x33FFFFFF);
        c.drawRoundRect(r, 8 * dp, 8 * dp, p);
        value.setTextAlign(Paint.Align.CENTER);
        value.setTextSize(sizeDp * dp);
        value.setColor(accent ? 0xFF000000 : WHITE);
        float tw = value.measureText(text);
        if (tw > r.width() - 8 * dp) value.setTextSize(sizeDp * dp * (r.width() - 8 * dp) / tw);
        c.drawText(text, r.centerX(), r.centerY() + 4 * dp, value);
        value.setColor(WHITE);
        c.restore();
    }

    private void drawHud(Canvas c) {
        float a = Math.max(0, Math.min(1, hudAlpha.f()));
        if (a < 0.01f || hudText == null) return;
        value.setTextSize(13.5f * dp);
        float tw = Math.min(getWidth() - insetL - insetR - 24 * dp, value.measureText(hudText) + 26 * dp);
        float cx = (insetL + getWidth() - insetR) / 2f;
        float cy = getHeight() - bottomBar() - 22 * dp;
        RectF pill = new RectF(cx - tw / 2, cy - 15 * dp, cx + tw / 2, cy + 15 * dp);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xB3000000);
        p.setAlpha((int) (255 * a));
        c.drawRoundRect(pill, 15 * dp, 15 * dp, p);
        p.setAlpha(255);
        value.setTextAlign(Paint.Align.CENTER);
        value.setColor(WHITE);
        value.setAlpha((int) (255 * a));
        c.drawText(hudText, pill.centerX(), pill.centerY() + 5 * dp, value);
        value.setAlpha(255);
    }

    /** Four corner brackets: the "reduce to the picture" affordance. */
    private void drawMinimalIcon(Canvas c, Paint p, float x, float y, float s) {
        float h = s * 0.34f, arm = s * 0.2f;
        Paint.Style st = p.getStyle();
        p.setStyle(Paint.Style.STROKE);
        c.drawLine(x - h, y - h, x - h + arm, y - h, p);
        c.drawLine(x - h, y - h, x - h, y - h + arm, p);
        c.drawLine(x + h, y - h, x + h - arm, y - h, p);
        c.drawLine(x + h, y - h, x + h, y - h + arm, p);
        c.drawLine(x - h, y + h, x - h + arm, y + h, p);
        c.drawLine(x - h, y + h, x - h, y + h - arm, p);
        c.drawLine(x + h, y + h, x + h - arm, y + h, p);
        c.drawLine(x + h, y + h, x + h, y + h - arm, p);
        p.setStyle(st);
    }

    /** A small charging bolt (SF Symbols bolt.fill). */
    private void drawBolt(Canvas c, Paint p, float x, float y, float s) {
        path.reset();
        path.moveTo(x + s * 0.08f, y - s * 0.46f);
        path.lineTo(x - s * 0.30f, y + s * 0.04f);
        path.lineTo(x - s * 0.02f, y + s * 0.04f);
        path.lineTo(x - s * 0.12f, y + s * 0.46f);
        path.lineTo(x + s * 0.30f, y - s * 0.08f);
        path.lineTo(x + s * 0.02f, y - s * 0.08f);
        path.close();
        Paint.Style st = p.getStyle();
        p.setStyle(Paint.Style.FILL);
        c.drawPath(path, p);
        p.setStyle(st);
    }

    /** Rounded picture corners (masked with the bar colour). */
    private void roundCorners(Canvas c, RectF pic) {
        float r = 18 * dp;
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addRect(pic, Path.Direction.CW);
        path.addRoundRect(pic, r, r, Path.Direction.CW);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(BAR);
        c.drawPath(path, p);
        path.setFillType(Path.FillType.WINDING);
    }

    /** Loading: the picture dims to black with an iOS-style activity indicator and the format. */
    private void drawCover(Canvas c, RectF pic) {
        float a = Math.max(0, Math.min(1, cover.f()));
        if (a < 0.01f) return;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF0B0B0C);
        p.setAlpha((int) (255 * a));
        c.drawRect(pic, p);
        p.setAlpha(255);
        float cx = pic.centerX(), cy = pic.centerY() - 10 * dp;
        long t = SystemClock.uptimeMillis();
        int spokes = 12, lead = (int) ((t / 80) % spokes);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(3 * dp);
        for (int k = 0; k < spokes; k++) {
            double ang = Math.PI * 2 * k / spokes - Math.PI / 2;
            int age = (lead - k + spokes) % spokes;
            p.setColor(WHITE);
            p.setAlpha((int) (a * 255 * Math.max(0.15, 1 - age / (double) spokes)));
            float r0 = 9 * dp, r1 = 16 * dp;
            c.drawLine(cx + (float) Math.cos(ang) * r0, cy + (float) Math.sin(ang) * r0,
                    cx + (float) Math.cos(ang) * r1, cy + (float) Math.sin(ang) * r1, p);
        }
        p.setAlpha(255);
        if (switchLabel != null) {
            value.setTextSize(14 * dp);
            value.setAlpha((int) (255 * a));
            c.drawText(switchLabel, cx, cy + 40 * dp, value);
            value.setAlpha(255);
        }
        if (a > 0.01f) postInvalidateOnAnimation();
    }

    /** Level: side marks fixed, the centre bar follows the horizon; yellow when level. */
    private void drawLevel(Canvas c, RectF pic) {
        if (Float.isNaN(levelDeg) || Math.abs(levelDeg) > 30) return;
        boolean level = Math.abs(levelDeg) < 1f;
        float cx = pic.centerX(), cy = pic.centerY();
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(1.6f * dp);
        p.setColor(level ? YELLOW : 0xCCFFFFFF);
        if (!level) {
            c.drawLine(cx - 70 * dp, cy, cx - 50 * dp, cy, p);
            c.drawLine(cx + 50 * dp, cy, cx + 70 * dp, cy, p);
        }
        c.save();
        c.rotate(level ? 0 : levelDeg, cx, cy);
        c.drawLine(cx - (level ? 70 : 42) * dp, cy, cx + (level ? 70 : 42) * dp, cy, p);
        c.restore();
    }

    private void drawGrid(Canvas c, RectF r) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, 0.6f * dp));
        p.setColor(0x55FFFFFF);
        for (int i = 1; i <= 2; i++) {
            float x = r.left + r.width() * i / 3, y = r.top + r.height() * i / 3;
            c.drawLine(x, r.top, x, r.bottom, p);
            c.drawLine(r.left, y, r.right, y, p);
        }
    }

    private void drawTiles(Canvas c) {
        float s = tileIcon(), half = tileHalf();
        boolean[] on = {live, locked, stab, nr, tone};
        for (int i = 0; i < 5; i++) {
            float x = tileX(i), y = tileY(i), sc = press[i].f(), g = glow[i].f();
            boolean disabled = i == T_STAB && recording;
            int tile = SettingsSheet.blend(TILE, TILE_ON, g);
            c.save();
            c.scale(sc, sc, x, y);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(tile);
            rf.set(x - half, y - half, x + half, y + half);
            c.drawRoundRect(rf, half * 0.52f, half * 0.52f, p);
            int col = disabled ? 0x66FFFFFF : SettingsSheet.blend(WHITE, YELLOW, g);
            Icons.stroke(p, s, col);
            switch (i) {
                case T_LIVE: Icons.eye(c, p, x, y, s, on[i], tile); break;
                case T_LOCK: Icons.lock(c, p, x, y, s, on[i], tile); break;
                case T_STAB: Icons.gyroscope(c, p, x, y, s, on[i]); break;
                case T_NR: Icons.sparkles(c, p, x, y, s, on[i]); break;
                default: Icons.tone(c, p, x, y, s, on[i]); break;
            }
            c.restore();
        }
    }

    private void drawRight(Canvas c) {
        boolean por = portrait();
        // settings
        float sx = settingsX(), sy = settingsY(), sc = press[B_SETTINGS].f();
        float settingsR = (por ? 20 : 22) * dp, gearS = (por ? 22 : 25) * dp;
        c.save();
        c.scale(sc, sc, sx, sy);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(TILE);
        c.drawCircle(sx, sy, settingsR, p);
        Icons.stroke(p, gearS, recording ? 0x66FFFFFF : WHITE);
        Icons.gear(c, p, sx, sy, gearS);
        c.restore();

        // right-side lens / focal label (tap opens the lens picker when there is a choice)
        DeviceSetup.Lens cl = currentLens();
        float lx = lensButtonX(), ly2 = lensY(), ls2 = press[B_LENS].f();
        float lw2 = (por ? 64 : 96) * dp, lh2 = 19 * dp;
        c.save();
        c.scale(ls2, ls2, lx, ly2);
        rf.set(lx - lw2 / 2, ly2 - lh2, lx + lw2 / 2, ly2 + lh2);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(lensMenu ? TILE_ON : TILE);
        c.drawRoundRect(rf, 10 * dp, 10 * dp, p);
        String name = cl == null ? "LENS"
                : cl.front ? "FRONT"
                : cl.name == null || cl.name.isEmpty() ? "LENS" : cl.name.toUpperCase(Locale.US);
        String focal = (cl == null ? "—" : cl.label()) + "  " + formatZoom(zoom);
        label.setTextSize(8f * dp);
        label.setColor(recording ? 0x66FFFFFF : GREY);
        c.drawText(name, lx, ly2 - 4 * dp, label);
        value.setTextSize((por ? 10.5f : 11.5f) * dp);
        value.setColor(lensMenu ? YELLOW : WHITE);
        value.setAlpha(recording ? 150 : 255);
        c.drawText(focal, lx, ly2 + 8 * dp, value);
        value.setColor(WHITE);
        value.setAlpha(255);
        label.setColor(GREY);
        c.restore();

        // shutter: white ring, red disc that morphs to a rounded square while recording
        float x = shutterX(), y = shutterY(), ps = shutterPress.f(), ring = shutterRing();
        c.save();
        c.scale(ps, ps, x, y);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3.5f * dp);
        p.setColor(WHITE);
        c.drawCircle(x, y, ring, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(RED);
        float m = shutterMorph.f(), inner = ring - 6 * dp;
        float half = lerp(inner, (por ? 11 : 14) * dp, m);
        float radius = lerp(inner, (por ? 4 : 5) * dp, m);
        rf.set(x - half, y - half, x + half, y + half);
        c.drawRoundRect(rf, radius, radius, p);
        c.restore();

        // look pill (tap: Rec.709 <-> log); an icon-sized label in portrait
        boolean isLog = !look.equals("Rec.709");
        value.setTextSize((por ? 11 : 12.5f) * dp);
        String lt = por ? (isLog ? "LOG" : "709") : look.toUpperCase(Locale.US);
        float ly = lookY(), ls = press[B_LOOK].f();
        float lw = Math.min((por ? 54 : 100) * dp,
                Math.max((por ? 44 : 64) * dp, value.measureText(lt) + 22 * dp));
        float lx2 = lookX();
        c.save();
        c.scale(ls, ls, lx2, ly);
        rf.set(lx2 - lw / 2, ly - (por ? 13 : 14) * dp, lx2 + lw / 2, ly + (por ? 13 : 14) * dp);
        p.setColor(isLog ? YELLOW : TILE);
        c.drawRoundRect(rf, por ? 13 * dp : 14 * dp, por ? 13 * dp : 14 * dp, p);
        value.setColor(isLog ? 0xFF000000 : WHITE);
        value.setAlpha(recording ? 150 : 255);
        c.drawText(lt, lx2, ly + 4.5f * dp, value);
        value.setColor(WHITE);
        value.setAlpha(255);
        c.restore();

        // gallery thumbnail
        float gx = galleryX(), gy = galleryY(), g = (por ? 19 : 23) * dp * press[B_GALLERY].f() * thumbPop.f();
        rf.set(gx - g, gy - g, gx + g, gy + g);
        float corner = (por ? 8 : 10) * dp;
        if (thumb != null) {
            BitmapShader sh = new BitmapShader(thumb, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float s = Math.max(rf.width() / thumb.getWidth(), rf.height() / thumb.getHeight());
            thumbMatrix.reset();
            thumbMatrix.setScale(s, s);
            thumbMatrix.postTranslate(rf.centerX() - thumb.getWidth() * s / 2, rf.centerY() - thumb.getHeight() * s / 2);
            sh.setLocalMatrix(thumbMatrix);
            p.setShader(sh);
            c.drawRoundRect(rf, corner, corner, p);
            p.setShader(null);
        } else {
            p.setColor(TILE);
            c.drawRoundRect(rf, corner, corner, p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f * dp);
        p.setColor(0x4DFFFFFF);
        c.drawRoundRect(rf, corner, corner, p);
    }

    // ---------------------------------------------------------------- status bar
    // The manual readouts live in the black bar below the picture (between the side bars).
    // Five fixed slots keep shutter, ISO, WB and exposure visible in both orientations; the
    // timer moved to the top-left cluster, the battery to the persistent clock chip.

    private static final int R_SHUTTER = 0, R_ISO = 1, R_WB = 2, R_EV = 3, R_MIN = 4, R_METER = 5;

    private float rowY() {
        return getHeight() - insetB - 21 * dp;
    }

    /** Slot rectangles for the readouts; the audio meter only exists while recording. */
    private RectF[] rowLayout() {
        float x0 = leftBar() + 8 * dp, x1 = getWidth() - rightBar() - 8 * dp;
        float y = rowY(), h = 32 * dp;
        boolean meter = recording && audioOn;
        float meterW = meter ? 26 * dp : 0;
        float gap = 4 * dp;
        float slot = (x1 - x0 - meterW - gap * (meter ? 5 : 4)) / 5f;
        slot = Math.min(slot, 78 * dp);
        float total = slot * 5 + meterW + gap * (meter ? 5 : 4);
        float start = (x0 + x1 - total) / 2;
        RectF[] r = new RectF[6];
        for (int k = 0; k < 5; k++) {
            float left = start + k * (slot + gap);
            r[k] = new RectF(left, y - h / 2, left + slot, y + h / 2);
        }
        if (meter) {
            float left = start + 5 * (slot + gap);
            r[R_METER] = new RectF(left, y - h / 2, left + meterW, y + h / 2);
        }
        return r;
    }

    private void drawReadoutBar(Canvas c, RectF pic) {
        Engine.Readout r = readout;
        String shutter = "—", angle = "SHUTTER", iso = "—", wb = "—", ev = "0.0";
        if (r != null && r.exposureNs > 0) {
            double sec = r.exposureNs / 1e9;
            shutter = sec >= 0.25 ? String.format(Locale.US, "%.1f\"", sec) : "1/" + Math.round(1 / sec);
            angle = Math.round(r.shutterAngle) + "°";
            iso = String.valueOf(r.iso);
            wb = r.cctK > 0 ? String.valueOf(r.cctK) : "—";
            ev = Math.abs(r.evBias) < 0.05f ? "0.0" : String.format(Locale.US, "%+.1f", r.evBias);
        }
        RectF[] lay = rowLayout();
        readout(c, lay[R_SHUTTER], shutter, angle, 0);
        readout(c, lay[R_ISO], iso, "ISO", 0);
        readout(c, lay[R_WB], wb, "KELVIN", 0);
        readout(c, lay[R_EV], ev, locked ? "AE LOCK" : "EV",
                locked || Math.abs(bias) >= 0.05f ? YELLOW : 0);
        String m = storageMin < 0 ? "—" : storageMin >= 600 ? "10h+" : String.valueOf(storageMin);
        readout(c, lay[R_MIN], m, "LEFT", storageMin >= 0 && storageMin < 5 ? RED : 0);
        if (lay[R_METER] != null) drawAudioMeter(c, lay[R_METER]);
    }

    private void drawAudioMeter(Canvas c, RectF r) {
        float lv = Math.max(0, Math.min(1, audioLevel.f()));
        float bw = 2.6f * dp, gap = 2f * dp;
        float total = bw * 5 + gap * 4;
        float x0 = r.centerX() - total / 2, base = r.centerY() + 11 * dp;
        for (int k = 0; k < 5; k++) {
            float f0 = k / 5f;
            float bh = 5 * dp + k * 2.2f * dp;
            float bx = x0 + k * (bw + gap);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(f0 < lv ? (k == 4 ? RED : k == 3 ? YELLOW : 0xFF30D158) : 0x55FFFFFF);
            rf.set(bx, base - bh, bx + bw, base);
            c.drawRoundRect(rf, 1.2f * dp, 1.2f * dp, p);
        }
    }

    private void readout(Canvas c, RectF r, String v, String l, int accent) {
        value.setTextSize(13 * dp);
        value.setColor(accent == RED ? 0xFFFF6961 : accent != 0 ? accent : WHITE);
        c.drawText(v, r.centerX(), r.centerY() - 1 * dp, value);
        value.setColor(WHITE);
        label.setTextSize(8.5f * dp);
        label.setColor(accent == YELLOW ? YELLOW : GREY);
        c.drawText(l, r.centerX(), r.centerY() + 12 * dp, label);
        label.setColor(GREY);
    }

    private void drawHistogram(Canvas c, RectF pic) {
        int[] h = readout.histogram;
        float w = 92 * dp, hh = 34 * dp, x0 = pic.left + 14 * dp, y1 = pic.bottom - 14 * dp;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x59000000);
        rf.set(x0, y1 - hh, x0 + w, y1);
        c.drawRoundRect(rf, 8 * dp, 8 * dp, p);
        int max = 1;
        for (int k = 1; k < h.length - 1; k++) max = Math.max(max, h[k]);
        path.reset();
        float bw = (w - 8 * dp) / h.length;
        path.moveTo(x0 + 4 * dp, y1 - 4 * dp);
        for (int k = 0; k < h.length; k++) {
            float v = Math.min(1f, (float) Math.sqrt(h[k] / (double) max));
            path.lineTo(x0 + 4 * dp + bw * (k + 0.5f), y1 - 4 * dp - v * (hh - 8 * dp));
        }
        path.lineTo(x0 + w - 4 * dp, y1 - 4 * dp);
        path.close();
        p.setColor(0xB3FFFFFF);
        c.drawPath(path, p);
        // clipping warning: a red edge when many pixels sit in the top bin
        if (h[h.length - 1] > max * 0.5f) {
            p.setColor(RED);
            rf.set(x0 + w - 6 * dp, y1 - hh + 4 * dp, x0 + w - 3 * dp, y1 - 4 * dp);
            c.drawRoundRect(rf, 1.5f * dp, 1.5f * dp, p);
        }
    }

    private void drawFocus(Canvas c, RectF pic) {
        float a = focusAlpha.f();
        if (a < 0.01f || focusPx < 0) return;
        // iPhone timing: bright, dimmed after 2 s, gone after 5 s (a locked box stays, dimmed)
        long shown = SystemClock.elapsedRealtime() - focusShownAt;
        if (!dragBias) {
            double want = shown < 2000 ? 1 : locked ? 0.75 : shown < 5000 ? 0.5 : 0;
            if (Math.abs(focusAlpha.target - want) > 0.01) {
                focusAlpha.to(want);
                kick();
            }
        }
        float s = focusScale.f(), half = 38 * dp * s;
        int alpha = (int) (255 * Math.min(1, a));
        c.save();
        c.clipRect(pic);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f * dp);
        p.setColor(YELLOW);
        p.setAlpha(alpha);
        rf.set(focusPx - half, focusPy - half, focusPx + half, focusPy + half);
        c.drawRect(rf, p);
        float tick = 6 * dp;
        c.drawLine(focusPx, rf.top, focusPx, rf.top + tick, p);
        c.drawLine(focusPx, rf.bottom, focusPx, rf.bottom - tick, p);
        c.drawLine(rf.left, focusPy, rf.left + tick, focusPy, p);
        c.drawLine(rf.right, focusPy, rf.right - tick, focusPy, p);
        float sx = rf.right + 20 * dp, sy = focusPy + sunOffset.f();
        if (sx > pic.right - 16 * dp) sx = rf.left - 20 * dp;   // keep the sun inside the picture
        if (dragBias) {
            c.drawLine(sx, focusPy - 90 * dp, sx, sy - 13 * dp, p);
            c.drawLine(sx, sy + 13 * dp, sx, focusPy + 90 * dp, p);
        }
        Icons.stroke(p, 22 * dp, YELLOW);
        p.setAlpha(alpha);
        Icons.sun(c, p, sx, sy, 22 * dp);
        p.setAlpha(255);
        c.restore();
    }

    /** Zoom bar, moved below the status chips when the picture is too narrow for both. */
    private RectF zoomBarRect(RectF pic) {
        float w = Math.min(pic.width() - 40 * dp, 320 * dp);
        w = Math.max(80 * dp, Math.min(w, pic.width()));
        float h = 46 * dp, top = pic.top + 12 * dp;
        RectF sr = statusRect();
        layoutStatusChips();
        float clusterBottom = Math.max(resBounds.bottom, Math.max(fpsBounds.bottom, lookBounds.bottom));
        if (top < sr.bottom + 4 * dp && pic.centerX() + w / 2 > sr.left - 34 * dp) {
            top = sr.bottom + 6 * dp;
        }
        if (top < clusterBottom + 6 * dp && pic.centerX() + w / 2 > statusLeftEdge() - 6 * dp) {
            top = clusterBottom + 6 * dp;
        }
        return new RectF(pic.centerX() - w / 2, top, pic.centerX() + w / 2, top + h);
    }

    /** Zoom slider: drag the track, tap a lens stop, or pinch anywhere on the picture. */
    private void drawZoomSlider(Canvas c, RectF pic) {
        if (zoomPresets.length < 2 || isSwitching()) return;
        RectF bar = zoomBarRect(pic);
        float h = bar.height();
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xCC161618);
        c.drawRoundRect(bar, h / 2, h / 2, p);
        zoomTrackL = bar.left + 22 * dp;
        zoomTrackR = bar.right - 22 * dp;
        zoomTrackY = bar.top + 18 * dp;

        float t = Math.max(0, Math.min(1, zoomSlide.f()));
        float thumbX = zoomTrackL + (zoomTrackR - zoomTrackL) * t;
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(3 * dp);
        p.setColor(0x40FFFFFF);
        c.drawLine(zoomTrackL, zoomTrackY, zoomTrackR, zoomTrackY, p);
        p.setColor(YELLOW);
        c.drawLine(zoomTrackL, zoomTrackY, thumbX, zoomTrackY, p);

        value.setTextAlign(Paint.Align.CENTER);
        for (int k = 0; k < zoomPresets.length; k++) {
            float px = zoomTrackL + (zoomTrackR - zoomTrackL) * zoomPos(zoomPresets[k]);
            boolean on = Math.abs(zoom - zoomPresets[k]) < 0.06f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(on ? YELLOW : 0x99FFFFFF);
            c.drawCircle(px, zoomTrackY, (on ? 2.6f : 2f) * dp, p);
            value.setTextSize(10 * dp);
            value.setColor(on ? YELLOW : 0xB3FFFFFF);
            String label = zoomLabels != null ? zoomLabels[k] : "1×";
            c.drawText(label, px, bar.top + 38 * dp, value);
        }

        float tr = 8.5f * dp * Math.max(0.7f, zoomThumb.f());
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(thumbX, zoomTrackY, tr + 1.5f * dp, p);
        p.setColor(YELLOW);
        c.drawCircle(thumbX, zoomTrackY, tr, p);

        boolean exact = false;
        for (float z : zoomPresets) if (Math.abs(zoom - z) < 0.06f) exact = true;
        if (zoomDragging || !exact) {
            String text = formatZoom(posZoom(zoomSlide.f()));
            value.setTextSize(13 * dp);
            float tw = value.measureText(text) + 20 * dp;
            float tx = Math.max(bar.left + tw / 2, Math.min(bar.right - tw / 2, thumbX));
            float by = bar.bottom + 4 * dp;
            RectF bubble = new RectF(tx - tw / 2, by, tx + tw / 2, by + 24 * dp);
            p.setColor(0xF2FFD60A);
            c.drawRoundRect(bubble, bubble.height() / 2, bubble.height() / 2, p);
            value.setColor(0xFF000000);
            c.drawText(text, bubble.centerX(), bubble.centerY() + 4.5f * dp, value);
        }
        value.setColor(WHITE);
    }

    private static String formatZoom(float z) {
        if (z >= 9.95f) return "10×";
        return (Math.round(z * 10) / 10f) + "×";
    }

    private int zoomHit(float x, float y, RectF pic) {
        if (zoomPresets.length < 2 || isSwitching()) return -1;
        RectF bar = zoomBarRect(pic);
        if (!bar.contains(x, y)) return -1;
        // the stop labels at the bottom take a tap; anywhere else is the track
        if (y > bar.top + 26 * dp) {
            float tl = bar.left + 22 * dp, tr = bar.right - 22 * dp;
            for (int k = 0; k < zoomPresets.length; k++) {
                float px = tl + (tr - tl) * zoomPos(zoomPresets[k]);
                if (Math.abs(x - px) < 26 * dp) return ZOOM_CHIP + k;
            }
        }
        return ZOOM_SLIDER;
    }

    private void zoomFromX(float x) {
        float t = (x - zoomTrackL) / (zoomTrackR - zoomTrackL);
        float z = posZoom(t);
        zoom = z;
        zoomSlide.snap(zoomPos(z));
        int near = nearestPreset(z);
        if (near != zoomNearPreset) {
            zoomNearPreset = near;
            if (near >= 0) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (now - zoomSentAt > 45) {
            zoomSentAt = now;
            cb.onZoom(z);
        }
        invalidate();
    }

    private int nearestPreset(float z) {
        int best = -1;
        float bd = 1f;
        float p = zoomPos(z);
        for (int k = 0; k < zoomPresets.length; k++) {
            float d = Math.abs(p - zoomPos(zoomPresets[k]));
            if (d < bd) { bd = d; best = k; }
        }
        return bd < 0.06f ? best : -1;
    }

    private void snapZoom() {
        int k = nearestPreset(zoom);
        float target = k >= 0 ? zoomPresets[k] : zoom;
        zoomSlide.to(zoomPos(target));
        zoomNearPreset = k;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        kick();
    }

    /** The lens picker: one row per lens - name, 35 mm equivalent, real focal length. */
    private void drawLensMenu(Canvas c) {
        float a = Math.max(0, Math.min(1, lensMenuA.f()));
        if (a < 0.01f || lenses.isEmpty()) return;
        RectF first = menuRow(0), last = menuRow(lenses.size() - 1);
        RectF box = new RectF(first.left, first.top, first.right, last.bottom);
        c.save();
        float s = 0.92f + 0.08f * a;
        c.scale(s, s, box.right, (box.top + box.bottom) / 2);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xF21C1C1E);
        p.setAlpha((int) (242 * a));
        c.drawRoundRect(box, 14 * dp, 14 * dp, p);
        for (int k = 0; k < lenses.size(); k++) {
            DeviceSetup.Lens l = lenses.get(k);
            RectF r = menuRow(k);
            boolean cur = l.id.equals(lensId);
            if (k > 0) {
                p.setColor(0xFF3A3A3C);
                p.setAlpha((int) (255 * a));
                c.drawRect(r.left + 14 * dp, r.top, r.right, r.top + Math.max(1, 0.6f * dp), p);
            }
            value.setTextAlign(Paint.Align.LEFT);
            value.setTextSize(14 * dp);
            value.setColor(cur ? YELLOW : WHITE);
            value.setAlpha((int) (255 * a));
            c.drawText(l.name, r.left + 16 * dp, r.centerY() - 1 * dp, value);
            label.setTextAlign(Paint.Align.LEFT);
            label.setTextSize(10 * dp);
            label.setColor(GREY);
            label.setAlpha((int) (255 * a));
            c.drawText(l.label() + "  ·  " + String.format(Locale.US, "%.2f mm", l.focalMm), r.left + 16 * dp, r.centerY() + 12 * dp, label);
            value.setTextAlign(Paint.Align.CENTER);
            label.setTextAlign(Paint.Align.CENTER);
            label.setAlpha(255);
            if (cur) {
                Icons.stroke(p, 18 * dp, YELLOW);
                p.setAlpha((int) (255 * a));
                Icons.check(c, p, r.right - 22 * dp, r.centerY(), 16 * dp);
            }
        }
        value.setColor(WHITE);
        value.setAlpha(255);
        label.setColor(GREY);
        p.setAlpha(255);
        c.restore();
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    // ------------------------------------------------------------------ touch

    private float minimalShutterX() {
        return shutterX();
    }

    private float minimalShutterY() {
        return shutterY();
    }

    private RectF minimalLensBounds() {
        // The minimal layout currently shows only the record button; keep the lens picker
        // reachable through the full chrome instead of inventing an invisible hit target.
        return new RectF();
    }

    private int hit(float x, float y) {
        if (chromeHidden()) {
            // Minimal state: only the record button is live; everything else wakes the chrome.
            if (near(x, y, shutterX(), shutterY(), shutterRing() + 10 * dp)) return B_SHUTTER;
            return -2;
        }
        if (lensMenu) {
            for (int k = 0; k < lenses.size(); k++) if (menuRow(k).contains(x, y)) return MENU_ROW + k;
            return -3;   // any other tap closes the menu
        }
        if (statusToggleVisible() && statusToggleBounds.contains(x, y)) return B_MINIMAL;
        if (statusBounds.contains(x, y)) return -4;   // clock / battery do not focus the picture
        layoutStatusChips();
        if (resBounds.contains(x, y)) return B_RES;
        if (fpsBounds.contains(x, y)) return B_FPS;
        if (lookBounds.contains(x, y)) return B_LOOK;
        if (recBounds.contains(x, y)) return -4;      // elapsed time is not a focus target

        boolean por = portrait();
        if (lenses.size() > 1
                && Math.abs(x - lensButtonX()) < (por ? 34 : 52) * dp
                && Math.abs(y - lensY()) < (por ? 22 : 20) * dp) return B_LENS;
        float tr = (por ? 23 : 32) * dp;
        for (int i = 0; i < 5; i++) {
            if (near(x, y, tileX(i), tileY(i), tr)) return i;
        }
        if (near(x, y, shutterX(), shutterY(), shutterRing() + 8 * dp)) return B_SHUTTER;
        if (near(x, y, galleryX(), galleryY(), (por ? 28 : 32) * dp)) return B_GALLERY;
        if (near(x, y, settingsX(), settingsY(), (por ? 28 : 32) * dp)) return B_SETTINGS;
        if (Math.abs(x - lookX()) < (por ? 30 : 50) * dp
                && Math.abs(y - lookY()) < 22 * dp) return B_LOOK;
        RectF pic = picture();
        int z = zoomHit(x, y, pic);
        if (z >= 0) return z;
        if (pic.contains(x, y)) return PICTURE;
        return -1;
    }

    private static boolean near(float x, float y, float cx, float cy, float r) {
        return (x - cx) * (x - cx) + (y - cy) * (y - cy) < r * r;
    }

    private static float spacing(MotionEvent e) {
        if (e.getPointerCount() < 2) return 0;
        float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
        return (float) Math.hypot(dx, dy);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX(), y = ev.getY();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = x;
                downY = y;
                longFired = false;
                dragBias = false;
                pinching = false;
                boolean hidden = chromeHidden();
                pressedFromHidden = hidden;
                pressed = hit(x, y);
                if (hidden) {
                    zoomDragging = false;
                    if (pressed == B_SHUTTER) shutterPress.to(0.9);
                    else if (pressed >= 0 && pressed < press.length) press[pressed].to(0.88);
                    if (pressed == -2 || pressed == -1) pressed = -1;
                    showControls();
                    kick();
                    return true;
                }
                zoomDragging = pressed == ZOOM_SLIDER;
                if (zoomDragging) {
                    zoomThumb.snap(1.5);
                    zoomFromX(x);
                }
                if (pressed == B_SHUTTER) shutterPress.to(0.9);
                else if (pressed >= 0 && pressed < press.length) press[pressed].to(0.88);
                if (pressed == PICTURE) {
                    biasAtDown = bias;
                    postDelayed(longPress, 500);
                }
                showControls();
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (ev.getPointerCount() == 2 && (pressed == PICTURE || pressed == ZOOM_CHIP
                        || pressed == ZOOM_SLIDER
                        || (pressed >= ZOOM_CHIP && pressed < ZOOM_CHIP + zoomPresets.length))) {
                    pinching = true;
                    zoomDragging = false;
                    zoomThumb.to(1);
                    pinchStartDist = spacing(ev);
                    pinchStartZoom = zoom;
                    removeCallbacks(longPress);
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                if (pinching) {
                    pinching = false;
                    pressed = -1;
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (pinching && ev.getPointerCount() >= 2) {
                    float d = spacing(ev);
                    if (pinchStartDist > 1 && d > 1 && zoomPresets.length > 0) {
                        float lo = zoomMin, hi = zoomMax;
                        float z = Math.max(lo, Math.min(hi, pinchStartZoom * d / pinchStartDist));
                        if (Math.abs(z - zoom) > 0.01f) {
                            zoom = z;
                            zoomSlide.snap(zoomPos(z));
                            cb.onZoom(z);
                            invalidate();
                        }
                    }
                    return true;
                }
                if (zoomDragging) {
                    zoomFromX(x);
                    return true;
                }
                if (pressed == PICTURE && focusPx >= 0 && focusAlpha.f() > 0.05f
                        && Math.abs(y - downY) > 10 * dp && Math.abs(y - downY) > Math.abs(x - downX)) {
                    removeCallbacks(longPress);
                    dragBias = true;
                    bias = Math.max(-2f, Math.min(2f, biasAtDown - (y - downY) / (45 * dp)));
                    sunOffset.snap(-bias * 40 * dp);
                    focusAlpha.to(1);
                    focusShownAt = SystemClock.elapsedRealtime();
                    cb.onExposureBias(bias);
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                removeCallbacks(longPress);
                int b = pressed;
                pressed = -1;
                boolean fromHidden = pressedFromHidden;
                pressedFromHidden = false;
                shutterPress.to(1);
                for (Spring s : press) s.to(1);
                kick();
                if (ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    zoomDragging = false;
                    zoomThumb.to(1);
                    showControls();
                    return true;
                }
                if (zoomDragging) {
                    zoomDragging = false;
                    zoomThumb.to(1);
                    snapZoom();
                    showControls();
                    return true;
                }
                showControls();
                if (fromHidden) {
                    // The first tap only wakes the chrome, except for the minimal essentials.
                    if (b == B_SHUTTER && near(x, y, minimalShutterX(), minimalShutterY(), 44 * dp)) {
                        click(B_SHUTTER);
                    } else if (b == B_LENS && lenses.size() > 1
                            && minimalLensBounds().contains(x, y)) {
                        click(B_LENS);
                    }
                    return true;
                }
                if (b == PICTURE) {
                    if (!dragBias && !longFired) focusTap(x, y, false);
                    dragBias = false;
                } else if (b == -3) {
                    setLensMenu(false);
                } else if (b >= ZOOM_CHIP) {
                    if (hit(x, y) == b) click(b);
                } else if (b >= MENU_ROW && hit(x, y) == b) {
                    DeviceSetup.Lens l = lenses.get(b - MENU_ROW);
                    setLensMenu(false);
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    if (!l.id.equals(lensId)) cb.onLens(l.id);
                } else if (b >= 0 && hit(x, y) == b) {
                    click(b);
                }
                return true;
            }
            default:
                return true;
        }
    }

    private void focusTap(float x, float y, boolean lock) {
        RectF pic = picture();
        if (!pic.contains(x, y) || isSwitching()) return;
        focusPx = x;
        focusPy = y;
        bias = 0;
        sunOffset.snap(0);
        focusScale.snap(1.45);
        focusScale.to(1);
        focusAlpha.snap(1);
        focusShownAt = SystemClock.elapsedRealtime();
        if (!lock && locked) setLocked(false);
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        cb.onFocus((x - pic.left) / pic.width(), (y - pic.top) / pic.height(), lock);
        kick();
    }

    private void click(int b) {
        if (isSwitching() && b != B_GALLERY && b != B_MINIMAL) return;   // camera restarting
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (b == B_MINIMAL) {
            setMinimalMode(!minimalMode);
            cb.onMinimalMode(minimalMode);
            return;
        }
        showControls();
        if (b >= ZOOM_CHIP) {
            int k = b - ZOOM_CHIP;
            if (k >= 0 && k < zoomPresets.length) {
                zoomNearPreset = k;
                zoomSlide.to(zoomPos(zoomPresets[k]));
                zoomThumb.snap(1.35);
                zoomThumb.to(1);
                kick();
            }
            return;
        }
        switch (b) {
            case B_SHUTTER: cb.onShutter(); break;
            case B_GALLERY: cb.onGallery(); break;
            case B_SETTINGS: if (!recording) cb.onSettings(); break;
            case T_LIVE: live = !live; syncGlow(false); cb.onLiveView(live); break;
            case T_LOCK:
                if (!locked && focusPx < 0) {
                    RectF pic = picture();
                    focusTap(pic.centerX(), pic.centerY(), true);
                } else {
                    cb.onLock(!locked);
                }
                break;
            case T_STAB: if (!recording) { stab = !stab; syncGlow(false); cb.onStabilization(stab); } break;
            case T_NR: nr = !nr; syncGlow(false); cb.onNoiseReduction(nr); break;
            case T_TONE: tone = !tone; syncGlow(false); cb.onToneMapping(tone); break;
            case B_LOOK: if (!recording) cb.onLookToggle(); break;
            case B_RES: if (!recording) cb.onResolutionCycle(); break;
            case B_FPS: if (!recording) cb.onFpsCycle(); break;
            case B_LENS: if (!recording && lenses.size() > 1) setLensMenu(!lensMenu); break;
            default: break;
        }
        invalidate();
    }

    private void setLensMenu(boolean open) {
        lensMenu = open;
        lensMenuA.to(open ? 1 : 0);
        if (open) showControls();
        kick();
    }

    // ------------------------------------------------------------------ animation loop

    private void kick() {
        if (!animating) {
            animating = true;
            lastFrameNs = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }
        invalidate();
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        double dt = lastFrameNs == 0 ? 1 / 60.0 : (frameTimeNanos - lastFrameNs) / 1e9;
        lastFrameNs = frameTimeNanos;
        boolean moving = false;
        for (Spring s : press) moving |= s.step(dt);
        for (Spring s : glow) moving |= s.step(dt);
        moving |= shutterMorph.step(dt);
        moving |= shutterPress.step(dt);
        moving |= focusScale.step(dt);
        moving |= focusAlpha.step(dt);
        moving |= timerRed.step(dt);
        moving |= thumbPop.step(dt);
        moving |= sunOffset.step(dt);
        moving |= audioLevel.step(dt);
        moving |= hudAlpha.step(dt);
        moving |= lensMenuA.step(dt);
        moving |= cover.step(dt);
        moving |= levelAlpha.step(dt);
        moving |= chrome.step(dt);
        boolean zoomMoving = zoomSlide.step(dt);
        moving |= zoomMoving;
        moving |= zoomThumb.step(dt);
        if (!zoomDragging && Math.abs(posZoom(zoomSlide.f()) - zoom) > 0.004f) {
            long now = SystemClock.uptimeMillis();
            if (!zoomMoving || now - zoomSentAt > 55) {
                zoomSentAt = now;
                zoom = posZoom(zoomSlide.f());
                cb.onZoom(zoom);
            }
        }
        invalidate();
        boolean focusTimer = focusAlpha.value > 0.01 && SystemClock.elapsedRealtime() - focusShownAt < 5600;
        if (moving || focusTimer) {
            Choreographer.getInstance().postFrameCallback(this);
        } else {
            animating = false;
        }
    }
}
