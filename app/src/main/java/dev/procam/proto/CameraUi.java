package dev.procam.proto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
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

        // Optional on-camera quick-rail controls. Default no-ops keep existing hosts source
        // compatible; implement the ones the app can actually apply.
        /** Manual ISO from the camera quick rail. */
        default void onManualIso(float iso) {
        }

        /** Manual exposure master switch from the quick panel. */
        default void onManualExposure(boolean on) {
        }

        /** White balance back to AWB from the quick panel. */
        default void onWhiteBalanceAuto(boolean auto) {
        }

        /** Manual shutter time in nanoseconds from the camera quick rail. */
        default void onManualShutterNs(long ns) {
        }

        /** Manual white-balance colour temperature in kelvin. */
        default void onManualKelvin(int kelvin) {
        }

        /** Manual white-balance tint, -100 (green) .. +100 (magenta). */
        default void onManualTint(int tint) {
        }

        /** Continuous manual focus in dioptres; manual=false returns to AF. */
        default void onManualFocus(float diopters, boolean manual) {
        }

        /** The viewfinder's shutter readout switched between angle and speed. */
        default void onShutterAngleView(boolean angle) {
        }

        /** Focus peaking was toggled from the camera quick controls. */
        default void onPeaking(boolean on) {
        }

        default void onToggleAeLock() {
        }

        default void onToggleAfLock() {
        }
    }

    private static final int YELLOW = 0xFFF6C200, RED = 0xFFFF3B30, WHITE = 0xFFFFFFFF,
            GREY = 0xFF98989F, TILE = 0xFF1C1C1E, TILE_ON = 0xFF2C2C2E, BAR = 0xFF000000;
    // Functional mini-menu gradients: ISO dark -> light, WB cold -> neutral -> warm,
    // EV negative -> neutral -> positive, shutter / focus neutral.
    private static final int[] GRAD_ISO = {0xFF151517, 0xFF5A5A5F, 0xFFF2F2F7};
    private static final int[] GRAD_WB = {0xFF2F6BFF, 0xFFBFD3FF, 0xFFF4F4F2, 0xFFFFD5A1, 0xFFFF8A2A};
    private static final int[] GRAD_EV = {0xFF4A6CFF, 0xFF2C2C2E, 0xFFF6C200};
    private static final int[] GRAD_SHUTTER = {0xFF3A3A3C, 0xFF8E8E93, 0xFFE5E5EA};
    private static final int[] GRAD_FOCUS = {0xFF4A4A4C, 0xFFB0B0B5, 0xFFF2F2F7};

    private Callbacks cb;
    private final float dp;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint value = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final RectF picRect = new RectF();
    private final RectF statusR = new RectF();
    private int picForW = -1, picForH = -1, picForL, picForR, picForB, picForOutW, picForOutH;
    private final Matrix thumbMatrix = new Matrix();
    private final Path path = new Path();

    // chrome (all side / bottom controls) auto-hides; the clock and battery stay
    private static final long AUTO_HIDE_MS = 4000;
    private final Spring chrome = new Spring(0.34, 1, 1);
    private final SimpleDateFormat clockFormat;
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
    private boolean recording, locked, stab = true, nr = true, tone = true, grid, histOn = true, audioOn = true;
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
    private final Spring audioL = new Spring(0.12, 1, 0);
    private final Spring audioR = new Spring(0.12, 1, 0);
    private final Spring hudAlpha = new Spring(0.3, 1, 0);
    private final Spring lensMenuA = new Spring(0.3, 0.82, 0);
    private java.util.List<DeviceSetup.Lens> lenses = new java.util.ArrayList<>();
    private String lensId;
    private boolean lensMenu;
    private boolean zoomOpen;   // rail is collapsed until the focal chip is tapped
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

    /** Virtual controls so TalkBack can reach the drawn camera UI. */
    private final AccessibilityNodeProvider a11yProvider = new AccessibilityNodeProvider() {
        @Override
        public AccessibilityNodeInfo createAccessibilityNodeInfo(int virtualViewId) {
            if (virtualViewId == HOST_VIEW_ID) {
                AccessibilityNodeInfo host = AccessibilityNodeInfo.obtain(CameraUi.this);
                host.setSource(CameraUi.this);
                host.setPackageName(getContext().getPackageName());
                host.setClassName("dev.procam.proto.CameraUi");
                host.setContentDescription("Camera controls");
                host.setEnabled(true);
                host.setFocusable(true);
                host.setVisibleToUser(true);
                host.setBoundsInParent(new Rect(0, 0,
                        Math.max(1, getWidth()), Math.max(1, getHeight())));
                int[] loc = new int[2];
                getLocationOnScreen(loc);
                host.setBoundsInScreen(new Rect(loc[0], loc[1],
                        loc[0] + Math.max(1, getWidth()), loc[1] + Math.max(1, getHeight())));
                for (int i = 0; i < a11yCount(); i++) {
                    int id = a11yIdAt(i);
                    if (a11yBounds(id) != null) host.addChild(CameraUi.this, id);
                }
                return host;
            }
            return a11yNode(virtualViewId);
        }

        @Override
        public List<AccessibilityNodeInfo> findAccessibilityNodeInfosByText(String text, int virtualViewId) {
            List<AccessibilityNodeInfo> out = new ArrayList<>();
            if (text == null) return out;
            String query = text.toLowerCase(Locale.US);
            for (int i = 0; i < a11yCount(); i++) {
                AccessibilityNodeInfo n = a11yNode(a11yIdAt(i));
                if (n == null || n.getContentDescription() == null) continue;
                if (n.getContentDescription().toString().toLowerCase(Locale.US).contains(query)) {
                    out.add(n);
                }
            }
            return out;
        }

        @Override
        public boolean performAction(int virtualViewId, int action, Bundle arguments) {
            if (action != AccessibilityNodeInfo.ACTION_CLICK) return false;
            int b = a11yAction(virtualViewId);
            if (b == Integer.MIN_VALUE) return false;
            click(b);
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED);
            return true;
        }

        @Override
        public AccessibilityNodeInfo findFocus(int focus) {
            return null;
        }
    };

    // Quick rail: the manual readouts in the bottom bar are direct controls. Values are
    // dragged horizontally; AE / AF / stab are one-tap toggles.
    private static final int Q_ISO = 0, Q_SHUTTER = 1, Q_WB = 2, Q_EV = 3, Q_FOCUS = 4,
            QUICK_COUNT = 5;
    private static final int QUICK_BASE = 500;
    private final RectF[] quickSlots = new RectF[QUICK_COUNT + 1];   // + audio meter
    private final RectF zoomBar = new RectF();
    private boolean aeLocked, afLocked;
    private float manualIso = 400f, quickStartValue;
    private long manualShutterNs = 20_833_333L, quickStartNs;
    private int manualKelvin = 5600, quickStartKelvin, quickStartTint;
    private int manualTint;
    private float manualFocusD;
    private boolean manualIsoOn, manualShutterOn, manualWbOn, manualFocusOn, manualExposureOn, shutterAngleUnit;
    private String focusText = "AF";
    private float isoMin = 50f, isoMax = 12800f;
    private long shutterMinNs = 1_000L, shutterMaxNs = 1_000_000_000L;
    private float minFocusDiopters;
    private boolean manualSensorCap, manualFocusCap, manualWbCap;
    private boolean peakingOn, zebraOn, clippingOn;
    private int zebraIre = 95, clippingIre = 100;
    private int peakingStyle;
    private int peakingSensitivity = 1;
    private int sideMask = 31;   // SIDE_LOCK | SIDE_STAB | SIDE_NR | SIDE_PEAK | SIDE_TONE
    private Engine.PreviewAnalysis previewAnalysis;
    private android.graphics.Bitmap monitorBitmap;
    private int[] monitorPixels;
    private int monitorW, monitorH, monitorVersion = -1;
    private int quickDrag = -1;
    private boolean quickDragging;
    private float quickDragSpan;
    private int quickStep = Integer.MIN_VALUE;
    private long quickSentAt, quickHapticAt;
    private static final int PANEL_NONE = -1;
    private static final int PANEL_MODE = 801, PANEL_TRACK = 802, PANEL_BODY = 803;
    private int proPanel = PANEL_NONE;
    private boolean proDragging, proPanelTouch;
    private final RectF proPanelRect = new RectF();
    private final RectF proTrackRect = new RectF();
    private final RectF proModeRect = new RectF();
    private final Paint gradientPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix gradientMatrix = new Matrix();
    private Shader proGradient;
    private int proGradientFor = PANEL_NONE;
    private float proGradientWidth;
    private float proDownX, proDownY, proStartValue;
    private long proStartNs;
    private int proStartKelvin, proStartTint;
    private String proMinText = "", proMaxText = "";
    private String isoText = "—", shutterText = "—", shutterSub = "SHUTTER", wbText = "—",
            evText = "0.0", batteryText = "—", zoomText = "1.0×";
    private int zoomTextTenth = -1, evTextTenth = Integer.MIN_VALUE;
    private boolean pendingZoom;
    private float pendingZoomRatio;
    private final Runnable commitPendingZoom = () -> {
        if (!pendingZoom) return;
        pendingZoom = false;
        if (!isSwitching()) cb.onZoom(pendingZoomRatio);
    };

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
            // While a take is running the operator needs the readouts, histogram and audio
            // meter more than a clean view. Keep the chrome awake for the whole recording.
            if (recording || pressed != -1 || zoomDragging || quickDragging || pinching || dragBias
                    || proPanel != PANEL_NONE || cover.target > 0.5) {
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

    private static final int T_LOCK = 0, T_STAB = 1, T_NR = 2, T_PEAK = 3, T_TONE = 4,
            TILE_COUNT = 5,
            B_SHUTTER = 5, B_GALLERY = 6, B_SETTINGS = 7, B_LOOK = 8, B_RES = 9, B_FPS = 10, B_LENS = 11,
            B_MINIMAL = 12,
            ZOOM_CHIP = 300, ZOOM_SLIDER = 400, MENU_ROW = 200, PICTURE = 100;
    // Virtual accessibility ids. Real controls are drawn, so TalkBack needs a small
    // virtual tree instead of the single opaque Canvas view.
    private static final int A11Y_RECORD = 1, A11Y_GALLERY = 2, A11Y_SETTINGS = 3,
            A11Y_LENS = 4, A11Y_LOOK = 5, A11Y_MINIMAL = 6, A11Y_TILE_BASE = 10;

    CameraUi(Context c, Callbacks cb) {
        super(c);
        this.cb = cb;
        dp = c.getResources().getDisplayMetrics().density;
        clockFormat = new SimpleDateFormat("HH:mm", Locale.US);
        updateClock();
        for (int i = 0; i < press.length; i++) press[i] = new Spring(0.28, 0.55, 1);
        for (int i = 0; i < glow.length; i++) glow[i] = new Spring(0.3, 1, 0);
        for (int i = 0; i < quickSlots.length; i++) quickSlots[i] = new RectF();
        value.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        value.setTextAlign(Paint.Align.CENTER);
        value.setFontFeatureSettings("tnum");
        value.setColor(WHITE);
        label.setTypeface(Typeface.create(Typeface.DEFAULT, 500, false));
        label.setTextAlign(Paint.Align.CENTER);
        label.setLetterSpacing(0.06f);
        label.setColor(GREY);
        chrome.snap(1);
        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription("Camera controls");
        setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override
            public AccessibilityNodeProvider getAccessibilityNodeProvider(View host) {
                return a11yProvider;
            }

            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(CameraUi.class.getName());
                info.setContentDescription("Camera controls");
            }
        });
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
        updateQuickCache();
        updateZoomText();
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

    void setStab(boolean on) { stab = on; syncGlow(false); }
    void setNr(boolean on) { nr = on; syncGlow(false); }
    void setTone(boolean on) { tone = on; }
    void setPeaking(boolean on) { peakingOn = on; syncGlow(false); }
    void setPeakingLook(int style, int sensitivity) {
        peakingStyle = Math.max(0, Math.min(2, style));
        peakingSensitivity = Math.max(0, Math.min(2, sensitivity));
        rebuildMonitorBitmap();
        invalidate();
    }
    void setSideButtons(int mask) {
        sideMask = mask == 0 ? 31 : mask & 31;
        invalidate();
    }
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
            String[] resolved = new String[presets.length];
            for (int k = 0; k < presets.length; k++) {
                resolved[k] = labels != null && labels.length == presets.length && labels[k] != null
                        ? labels[k] : formatZoom(presets[k]);
            }
            zoomLabels = resolved;
        }
        zoomMin = Math.max(0.1f, min);
        zoomMax = Math.max(zoomMin + 0.01f, max);
        zoom = Math.max(zoomMin, Math.min(zoomMax, current));
        zoomSlide.snap(zoomPos(zoom));
        zoomNearPreset = nearestPreset(zoom);
        updateZoomText();
        invalidate();
    }

    void setZoom(float current) {
        zoom = Math.max(zoomMin, Math.min(zoomMax, current));
        zoomSlide.snap(zoomPos(zoom));
        zoomNearPreset = nearestPreset(zoom);
        updateZoomText();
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

    /** Current zoom, cached so the draw pass never builds a string. */
    private void updateZoomText() {
        int tenth = Math.round(zoom * 10);
        if (tenth == zoomTextTenth) return;
        zoomTextTenth = tenth;
        zoomText = formatZoom(tenth / 10f);
    }

    private static String shutterSpeed(long ns) {
        if (ns <= 0) return "—";
        double sec = ns / 1e9;
        if (sec >= 0.25) return String.format(Locale.US, "%.1f\"", sec);
        return "1/" + Math.round(1 / sec);
    }

    private static String formatBias(float ev) {
        return Math.abs(ev) < 0.05f ? "0.0" : String.format(Locale.US, "%+.1f", ev);
    }

    /** Dioptres -> a readable distance: infinity, centimetres below 1 m, metres above. */
    private static String focusDistance(float diopters) {
        if (diopters <= 0.05f) return "∞";
        float m = 1f / diopters;
        if (m < 1f) return Math.round(m * 100f) + "cm";
        return String.format(Locale.US, "%.1fm", m);
    }

    /** Manual values + live readout, formatted outside the draw pass. */
    private void updateQuickCache() {
        Engine.Readout r = readout;
        int iso = manualExposureOn && manualIsoOn ? Math.round(manualIso)
                : r != null && r.iso > 0 ? r.iso : Math.round(manualIso);
        isoText = iso > 0 ? String.valueOf(iso) : "—";

        long ns = manualExposureOn && manualShutterOn ? manualShutterNs
                : r != null && r.exposureNs > 0 ? r.exposureNs : manualShutterNs;
        int fpsNow = r != null && r.fps > 0 ? r.fps : fps;
        int angle = (int) Math.round(ns * 360.0 * fpsNow / 1e9);
        if (shutterAngleUnit) {
            shutterText = angle + "°";
            shutterSub = shutterSpeed(ns);
        } else {
            shutterText = shutterSpeed(ns);
            shutterSub = angle + "°";
        }

        int kelvin = manualWbOn ? manualKelvin
                : r != null && r.cctK > 0 ? r.cctK : manualKelvin;
        wbText = kelvin > 0 ? kelvin + "K" : "—";

        focusText = manualFocusOn ? focusDistance(manualFocusD)
                : r != null && r.focusDiopters > 0.02f ? "AF " + focusDistance(r.focusDiopters) : "AF";

        int evTenth = Math.round(bias * 10);
        if (evTenth != evTextTenth) {
            evTextTenth = evTenth;
            evText = formatBias(bias);
        }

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
        updateQuickCache();
        invalidate();
    }

    void setLocked(boolean on) {
        locked = on;
        aeLocked = on;
        afLocked = on;
        syncGlow(false);
        updateQuickCache();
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
        if (r != null) {
            // Follow the applied sensor values (they may be clamped by the device range)
            // unless the finger is currently on that control.
            boolean dragIso = (quickDragging && quickDrag == Q_ISO) || (proDragging && proPanel == Q_ISO);
            boolean dragShutter = (quickDragging && quickDrag == Q_SHUTTER)
                    || (proDragging && proPanel == Q_SHUTTER);
            boolean dragWb = (quickDragging && quickDrag == Q_WB) || (proDragging && proPanel == Q_WB);
            boolean dragEv = (quickDragging && quickDrag == Q_EV) || (proDragging && proPanel == Q_EV);
            if (r.iso > 0 && !dragIso && !(manualExposureOn && manualIsoOn)) manualIso = r.iso;
            if (r.exposureNs > 0 && !dragShutter
                    && !(manualExposureOn && manualShutterOn)) manualShutterNs = r.exposureNs;
            if (r.cctK > 0 && !manualWbOn && !dragWb) manualKelvin = r.cctK;
            if (!dragEv && !dragBias) bias = r.evBias;
            audioLevel.to(Math.max(0, Math.min(1, (r.audioDb + 60) / 60)));
            audioL.to(Math.max(0, Math.min(1, (r.audioDbL + 60) / 60)));
            audioR.to(Math.max(0, Math.min(1, (r.audioDbR + 60) / 60)));
        }
        updateQuickCache();
        kick();
    }

    void setDeviceStatus(int storageMinutes, int batteryPct, boolean charging) {
        storageMin = storageMinutes;
        battery = batteryPct;
        this.charging = charging;
        batteryText = battery < 0 ? "—" : battery + "%";
        updateQuickCache();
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
        if (label != null) {
            // Never let a stuck camera provider keep the viewfinder cover (and all camera
            // controls) up forever. The cover is UI only, not a pipeline lock.
            postDelayed(() -> {
                if (cover.target > 0.5) setSwitching(null);
            }, 5000);
        }
        if (label == null) {
            if (minimalMode) {
                removeCallbacks(autoHide);
                chrome.to(0);
                kick();
            } else {
                showControls();
            }
            // A zoom released during a lens switch is applied once the new camera is live.
            if (pendingZoom) post(commitPendingZoom);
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
            closeProPanel();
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

    /** Capability ranges reported by the open camera. */
    /** Reflect the persisted manual-exposure/focus state without restarting the camera. */
    /** Capability ranges and manual-mode state supplied by the camera, not guessed by the UI. */
    void setManualRanges(int isoLo, int isoHi, long expLo, long expHi, float focusLo,
                         boolean sensor, boolean focus, boolean wb, int fps) {
        isoMin = Math.max(1, isoLo);
        isoMax = Math.max(isoMin, isoHi);
        shutterMinNs = Math.max(1L, expLo);
        shutterMaxNs = Math.max(shutterMinNs, expHi);
        minFocusDiopters = focusLo;
        manualSensorCap = sensor;
        manualFocusCap = focus;
        manualWbCap = wb;
        if (fps > 0) this.fps = fps;
        updateQuickCache();
        invalidate();
    }

    void setManualState(boolean manualExposure, int iso, long shutterNs,
                        boolean isoOn, boolean shutterOn, boolean wbOn,
                        int kelvin, int tint, boolean focusOn, float focusDiopters,
                        boolean peaking) {
        manualExposureOn = manualExposure;
        manualIso = Math.max(isoMin, Math.min(isoMax, iso));
        manualShutterNs = Math.max(shutterMinNs, Math.min(shutterMaxNs, shutterNs));
        manualIsoOn = isoOn && manualExposure;
        manualShutterOn = shutterOn && manualExposure;
        manualWbOn = wbOn;
        manualKelvin = kelvin > 0 ? kelvin : manualKelvin;
        manualTint = Math.max(-100, Math.min(100, tint));
        manualFocusOn = focusOn;
        manualFocusD = Math.max(0f, Math.min(Math.max(0.01f, minFocusDiopters), focusDiopters));
        peakingOn = peaking;
        updateQuickCache();
        invalidate();
    }

    void setShutterUnit(boolean angle) {
        shutterAngleUnit = angle;
        updateQuickCache();
        invalidate();
    }

    void setMonitoring(boolean peaking, boolean zebra, boolean clipping) {
        peakingOn = peaking;
        zebraOn = zebra;
        clippingOn = clipping;
        rebuildMonitorBitmap();
        syncGlow(false);
        invalidate();
    }

    void setMonitoringThresholds(int zebra, int clipping) {
        zebraIre = Math.max(0, Math.min(109, zebra));
        clippingIre = Math.max(0, Math.min(109, clipping));
        rebuildMonitorBitmap();
        invalidate();
    }

    void setPreviewAnalysis(Engine.PreviewAnalysis a) {
        previewAnalysis = a;
        rebuildMonitorBitmap();
        invalidate();
    }

    /**
     * Preview-only monitoring overlay: luma above the clipping/zebra IRE thresholds and the
     * peaking edge field are baked into a small ARGB bitmap and scaled over the picture. The
     * recorded file never sees this; it is UI canvas work only.
     */
    private void rebuildMonitorBitmap() {
        Engine.PreviewAnalysis a = previewAnalysis;
        if (a == null || (!peakingOn && !zebraOn && !clippingOn)) {
            if (monitorBitmap != null) monitorBitmap.eraseColor(0);
            monitorVersion = -1;
            return;
        }
        if (monitorBitmap == null || monitorW != a.width || monitorH != a.height) {
            monitorW = a.width;
            monitorH = a.height;
            monitorBitmap = android.graphics.Bitmap.createBitmap(monitorW, monitorH,
                    android.graphics.Bitmap.Config.ARGB_8888);
            monitorPixels = new int[monitorW * monitorH];
        }
        int clipLuma = ireToLuma(clippingIre);
        int zebraLuma = ireToLuma(zebraIre);
        int peakThreshold = peakingSensitivity == 0 ? 110
                : peakingSensitivity == 2 ? 45 : 70;
        int n = monitorW * monitorH;
        for (int k = 0; k < n; k++) {
            int out = 0;
            int lum = a.luma[k] & 255;
            int i = k % monitorW, j = k / monitorW;
            if (clippingOn && lum >= clipLuma) {
                out = 0xB0FF3B30;   // solid red clipping warning
            } else if (zebraOn && lum >= zebraLuma) {
                out = ((i + j) & 3) < 2 ? 0xB0F6C200 : 0;   // 45-degree-looking yellow zebra
            } else if (peakingOn) {
                int g = a.peaking[k] & 255;
                if (g >= peakThreshold) {
                    // Keep only local maxima: the old field painted whole 2-px blocks, which
                    // looked like a mosaic on a 4K preview. This leaves a single-pixel edge.
                    int l = (i > 0 ? a.peaking[k - 1] : 0) & 255;
                    int r = (i + 1 < monitorW ? a.peaking[k + 1] : 0) & 255;
                    int u = (j > 0 ? a.peaking[k - monitorW] : 0) & 255;
                    int d = (j + 1 < monitorH ? a.peaking[k + monitorW] : 0) & 255;
                    boolean ridge = (g >= l && g > r) || (g >= u && g > d);
                    if (ridge) {
                        if (peakingStyle == 1) {
                            out = g > peakThreshold * 2 ? 0xE000E5FF : 0xD000C8E8;
                        } else if (peakingStyle == 2) {
                            out = g > peakThreshold * 2 ? 0xF0FFD0A0 : 0xE0FF8A1E;
                        } else {
                            out = 0xDCF6C200;
                        }
                    }
                }
            }
            monitorPixels[k] = out;
        }
        monitorBitmap.setPixels(monitorPixels, 0, monitorW, 0, 0, monitorW, monitorH);
        monitorVersion = a.version;
        invalidate();
    }

    private static int ireToLuma(int ire) {
        return Math.max(0, Math.min(255, Math.round(16f + Math.max(0, Math.min(109, ire)) * 219f / 100f)));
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
        updateQuickCache();
        kick();
    }

    private void syncGlow(boolean snap) {
        boolean[] on = {locked, stab, nr, peakingOn, tone};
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
    private float portraitMainY() { return getHeight() - insetB - 84 * dp; }
    private float portraitToggleY() { return getHeight() - insetB - 174 * dp; }

    private float shutterX() { return portrait() ? getWidth() / 2f : rightX(); }
    private float shutterY() { return portrait() ? portraitMainY() : midY(); }
    /** A larger, thumb-friendly record button in both orientations. */
    private float shutterRing() { return 40 * dp; }
    private float galleryX() { return portrait() ? insetL + 30 * dp : rightX(); }
    private float settingsX() { return portrait() ? getWidth() - insetR - 56 * dp : rightX(); }
    private float lookX() { return portrait() ? insetL + 88 * dp : rightX(); }
    private float lensButtonX() { return portrait() ? getWidth() - insetR - 110 * dp : rightX(); }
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

    private boolean tileShown(int type) {
        return (sideMask & (1 << type)) != 0;
    }

    private int tileRank(int type) {
        int rank = 0;
        for (int i = 0; i < type; i++) if (tileShown(i)) rank++;
        return rank;
    }

    private int tileCount() {
        int n = 0;
        for (int i = 0; i < TILE_COUNT; i++) if (tileShown(i)) n++;
        return Math.max(1, n);
    }

    /** Toggle tiles: a centred column on the left in landscape, one row in portrait. */
    private float tileY(int i) {
        int rank = tileRank(i), count = tileCount();
        if (portrait()) return portraitToggleY();
        float top = insetT + 34 * dp, bottom = getHeight() - insetB - 34 * dp;
        float gap = Math.min(66 * dp, (bottom - top) / Math.max(1, count));
        return midY() + (rank - (count - 1) / 2f) * gap;
    }

    private float tileX(int i) {
        if (!portrait()) return leftX();
        int rank = tileRank(i), count = tileCount();
        float gap = Math.min(56 * dp, (getWidth() - insetL - insetR - 24 * dp) / Math.max(1, count));
        return getWidth() / 2f + (rank - (count - 1) / 2f) * gap;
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
        focusPx = focusPy = -1;   // the old tap was in the previous orientation's geometry
        if (minimalMode) {
            removeCallbacks(autoHide);
            chrome.to(0);
            kick();
        } else {
            showControls();
        }
    }

    /**
     * The picture rectangle: exactly the engine's preview viewport. Filled into one reusable
     * rect (only when the inputs change) so draw / hit-testing do not allocate.
     */
    private void updatePictureRect() {
        int l = Math.round(leftBar()), r = Math.round(rightBar()), b = Math.round(bottomBar());
        if (getWidth() == picForW && getHeight() == picForH && l == picForL && r == picForR
                && b == picForB && outW == picForOutW && outH == picForOutH) return;
        boolean portrait = getHeight() > getWidth();
        int vwOut = portrait ? outH : outW;
        int vhOut = portrait ? outW : outH;
        int[] v = Engine.fitViewport(getWidth(), getHeight(), l, r, b, vwOut, vhOut);
        // GL's origin is bottom-left; flip to view coordinates
        picRect.set(v[0], getHeight() - v[1] - v[3], v[0] + v[2], getHeight() - v[1]);
        picForW = getWidth();
        picForH = getHeight();
        picForL = l;
        picForR = r;
        picForB = b;
        picForOutW = outW;
        picForOutH = outH;
    }

    private RectF picture() {
        updatePictureRect();
        return picRect;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        updatePictureRect();
        RectF pic = picRect;
        // the bars: solid black, the picture never runs under them
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(BAR);
        c.drawRect(0, 0, pic.left, getHeight(), p);
        c.drawRect(pic.right, 0, getWidth(), getHeight(), p);
        c.drawRect(pic.left, 0, pic.right, pic.top, p);
        c.drawRect(pic.left, pic.bottom, pic.right, getHeight(), p);

        float ca = Math.max(0, Math.min(1, chrome.f()));
        // Monitoring aids stay on screen after the controls fade: a grid or level that
        // disappears four seconds into a take defeats the reason it was enabled.
        if (grid && !minimalMode) {
            drawGrid(c, pic);
            drawLevel(c, pic);
        }
        drawCover(c, pic);
        roundCorners(c, pic);
        drawMonitorOverlay(c, pic);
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
        // True instruments: they belong to the picture, not to the button chrome.
        if (!minimalMode && cover.target < 0.5f) {
            if (histOn && readout != null) drawHistogram(c, pic);
            drawAudioMeter(c, pic);
        }
        drawZoomSlider(c, pic, ca);
        drawProPanel(c);
        if (ca < 0.997f) {
            // The record button and elapsed time never fade out completely; the copy under
            // the chrome layer and this one cross-fade as the chrome wakes or sleeps.
            int layer = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (255 * (1 - ca)));
            drawRecord(c);
            c.restoreToCount(layer);
        }
        drawMinimalRecordingChip(c);
        drawMinimalLens(c);
        drawStatus(c);
        if (recording) postInvalidateDelayed(250);
    }

    /** Preview-only peaking / zebra / clipping overlay; never part of the recorded frame. */
    private void drawMonitorOverlay(Canvas c, RectF pic) {
        if (monitorBitmap == null || (!peakingOn && !zebraOn && !clippingOn)) return;
        if (previewAnalysis != null && previewAnalysis.version != monitorVersion)
            rebuildMonitorBitmap();
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
        p.setFilterBitmap(true);
        c.drawBitmap(monitorBitmap, null, pic, p);
    }

    /** Everything that auto-hides: readouts, toggles, side / bottom controls. */
    private void drawChrome(Canvas c, RectF pic) {
        drawReadoutBar(c, pic);
        drawTiles(c);
        drawRight(c);
        drawLensMenu(c);
        drawStatusCluster(c);
        drawRecordingChip(c);
        drawRecord(c);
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
        value.setTextSize(11.5f * dp);
        value.setColor(low ? 0xFFFF6961 : charging ? 0xFF6EE7A0 : WHITE);
        c.drawText(batteryText, x, cy + 4 * dp, value);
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
     * The record button survives the chrome fade at the same place as the full shutter, so
     * it never jumps and the camera is always one tap from recording.
     */
    private void drawRecord(Canvas c) {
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
    }

    /** Minimal mode: lens + zoom indicator under the persistent top-left row. */
    private void drawMinimalLens(Canvas c) {
        if (!minimalMode) return;
        float a = 1 - Math.min(1, chrome.f());
        if (a < 0.01f) return;
        int layer = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (255 * a));
        RectF r = minimalLensBounds();
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x66000000);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, 0.6f * dp));
        p.setColor(0x26FFFFFF);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p);
        Icons.stroke(p, 14 * dp, 0xD9FFFFFF);
        c.drawCircle(r.left + 13 * dp, r.centerY(), 5 * dp, p);
        c.drawCircle(r.left + 13 * dp, r.centerY(), 2 * dp, p);
        value.setTextSize(11.5f * dp);
        value.setTextAlign(Paint.Align.LEFT);
        value.setColor(WHITE);
        c.drawText(minimalLensText(), r.left + 24 * dp, r.centerY() + 4 * dp, value);
        value.setTextAlign(Paint.Align.CENTER);
        value.setColor(WHITE);
        c.restoreToCount(layer);
    }

    /** Elapsed time survives the chrome fade too, just under the lens / zoom pill. */
    private void drawMinimalRecordingChip(Canvas c) {
        if (!recording) return;
        float a = 1 - Math.min(1, chrome.f());
        if (a < 0.01f) return;
        int layer = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (255 * a));
        drawRecordingChip(c);
        c.restoreToCount(layer);
    }

    private float statusTop() {
        return portrait() ? insetT + 10 * dp
                : Math.max(insetT + 10 * dp, picRect.top + 10 * dp);
    }

    private float statusLeftEdge() {
        return portrait() ? insetL + 12 * dp : picRect.left + 12 * dp;
    }

    private RectF statusRect() {
        value.setTextSize(11.5f * dp);
        float w = 18 * dp + value.measureText(clockText) + 9 * dp
                + (charging ? 8 * dp : 0) + 18 * dp + value.measureText(batteryText);
        float right = portrait() ? getWidth() - insetR - 12 * dp : picRect.right - 12 * dp;
        float top = statusTop();
        right = Math.min(right, getWidth() - insetR - 8 * dp);
        float left = Math.max(insetL + 32 * dp, right - w);
        statusR.set(left, top, left + w, top + 26 * dp);
        return statusR;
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
        float right = Math.max(resBounds.right, Math.max(fpsBounds.right, lookBounds.right));
        if (!recBounds.isEmpty()) right = Math.max(right, recBounds.right);
        return right;
    }

    private boolean statusToggleVisible() {
        layoutStatusChips();
        return statusToggleBounds.width() > 0
                && statusToggleBounds.left > statusClusterRight() + 3 * dp;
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
        float maxW = getWidth() - insetL - insetR - 24 * dp;
        value.setTextSize(13.5f * dp);
        float textW = value.measureText(hudText);
        if (textW + 26 * dp > maxW) value.setTextSize(13.5f * dp * (maxW - 26 * dp) / textW);
        float tw = Math.min(maxW, value.measureText(hudText) + 26 * dp);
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
        boolean[] on = {locked, stab, nr, peakingOn, tone};
        for (int i = 0; i < TILE_COUNT; i++) {
            if (!tileShown(i)) continue;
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
                case T_LOCK: Icons.lock(c, p, x, y, s, on[i], tile); break;
                case T_STAB: Icons.gyroscope(c, p, x, y, s, on[i]); break;
                case T_NR: Icons.sparkles(c, p, x, y, s, on[i]); break;
                case T_TONE: Icons.sun(c, p, x, y, s); break;
                default: drawPeakingIcon(c, p, x, y, s); break;
            }
            c.restore();
        }
        // Portrait keeps its labels under the tiles. In landscape the rail is compact and the
        // labels made the tiles look cramped, so the icon alone carries the control there.
        if (!portrait()) return;
        for (int i = 0; i < TILE_COUNT; i++) {
            if (!tileShown(i)) continue;
            float x = tileX(i), y = tileY(i), g = glow[i].f();
            boolean disabled = i == T_STAB && recording;
            String tag = i == T_LOCK ? "AE/AF" : i == T_STAB ? "STAB" : i == T_NR ? "NR"
                    : i == T_TONE ? "TONE" : "PEAK";
            label.setTextSize(6.7f * dp);
            label.setTextAlign(Paint.Align.CENTER);
            label.setColor(disabled ? 0x55FFFFFF : SettingsSheet.blend(GREY, YELLOW, g));
            c.drawText(tag, x, y + half + 9 * dp, label);
        }
    }

    /** Focus-peaking tile: a focus bracket with a small in-focus edge mark. */
    private void drawPeakingIcon(Canvas c, Paint p, float x, float y, float s) {
        float q = s * 0.42f, arm = s * 0.22f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * dp);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x - q, y - q, x - q + arm, y - q, p);
        c.drawLine(x - q, y - q, x - q, y - q + arm, p);
        c.drawLine(x + q, y - q, x + q - arm, y - q, p);
        c.drawLine(x + q, y - q, x + q, y - q + arm, p);
        c.drawLine(x - q, y + q, x - q + arm, y + q, p);
        c.drawLine(x - q, y + q, x - q, y + q - arm, p);
        c.drawLine(x + q, y + q, x + q - arm, y + q, p);
        c.drawLine(x + q, y + q, x + q, y + q - arm, p);
        c.drawLine(x - q * 0.35f, y + q * 0.15f, x, y - q * 0.35f, p);
        c.drawLine(x, y - q * 0.35f, x + q * 0.35f, y + q * 0.15f, p);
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
        float lw2 = (por ? 48 : 96) * dp, lh2 = 19 * dp;
        c.save();
        c.scale(ls2, ls2, lx, ly2);
        rf.set(lx - lw2 / 2, ly2 - lh2, lx + lw2 / 2, ly2 + lh2);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(lensMenu ? TILE_ON : TILE);
        c.drawRoundRect(rf, 10 * dp, 10 * dp, p);
        String focal = cl == null ? "—" : cl.front ? "FRONT" : cl.label();
        value.setTextSize((por ? 12 : 13) * dp);
        value.setColor(lensMenu || zoomOpen ? YELLOW : WHITE);
        value.setAlpha(recording ? 150 : 255);
        c.drawText(focal, lx, ly2 + 4.5f * dp, value);
        value.setColor(WHITE);
        value.setAlpha(255);
        c.restore();

        // Quick look toggle. The full profile name lives in the top-left status cluster; this
        // pill stays a short LOG/709 switch in both orientations so the profile is not repeated.
        boolean isLog = !look.equals("Rec.709");
        value.setTextSize((por ? 11 : 12.5f) * dp);
        String lt = isLog ? "LOG" : "709";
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

    // ---------------------------------------------------------------- quick rail
    // The manual readouts in the black bar below the picture are direct controls. Each value
    // cell is dragged horizontally; AE / AF and stabilization are one-tap toggles. Keeping
    // this row outside the picture means it can never cover the subject or the record button.

    private float rowY() {
        return getHeight() - insetB - 21 * dp;
    }

    /** Compact discrete chips, centred above the black bar. */
    private RectF[] rowLayout() {
        float innerL = leftBar(), innerR = getWidth() - rightBar();
        float avail = Math.min(innerR - innerL - 20 * dp, 380 * dp);
        float gap = 6 * dp;
        float slot = (avail - gap * (QUICK_COUNT - 1)) / QUICK_COUNT;
        slot = Math.max(30 * dp, Math.min(54 * dp, slot));
        float total = slot * QUICK_COUNT + gap * (QUICK_COUNT - 1);
        float start = (innerL + innerR - total) / 2;
        float y = rowY(), h = 32 * dp;
        for (int k = 0; k < QUICK_COUNT; k++) {
            float left = start + k * (slot + gap);
            quickSlots[k].set(left, y - h / 2, left + slot, y + h / 2);
        }
        quickSlots[QUICK_COUNT].setEmpty();
        return quickSlots;
    }

    private void drawReadoutBar(Canvas c, RectF pic) {
        RectF[] lay = rowLayout();
        boolean auto = !manualExposureOn;
        drawQuickChip(c, lay[Q_ISO], Q_ISO, isoText, auto ? "ISO A" : "ISO", !auto, auto);
        drawQuickChip(c, lay[Q_SHUTTER], Q_SHUTTER, shutterText, auto ? "SHUT A" : "SHUT", !auto, auto);
        drawQuickChip(c, lay[Q_WB], Q_WB, wbText, manualWbOn ? "WB" : "WB A", manualWbOn, !manualWbOn);
        drawQuickChip(c, lay[Q_EV], Q_EV, evText, "EV",
                aeLocked || Math.abs(bias) >= 0.05f, false);
        drawQuickChip(c, lay[Q_FOCUS], Q_FOCUS, manualFocusOn ? focusText : "AF", "FOCUS",
                manualFocusOn, !manualFocusOn);
    }

    /** One compact glass chip: value, tiny label, orange when active / automatic. */
    private void drawQuickChip(Canvas c, RectF r, int index, String main, String sub,
                               boolean active, boolean auto) {
        boolean selected = proPanel == index;
        boolean down = pressed == QUICK_BASE + index || (quickDragging && quickDrag == index);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(selected ? 0x30F6C200 : down ? 0x2EFFFFFF : 0xA3161618);
        c.drawRoundRect(r, 9 * dp, 9 * dp, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, selected ? 1.1f * dp : 0.6f * dp));
        p.setColor(selected ? 0xB3F6C200 : 0x24FFFFFF);
        c.drawRoundRect(r, 9 * dp, 9 * dp, p);

        value.setTextAlign(Paint.Align.CENTER);
        label.setTextAlign(Paint.Align.CENTER);
        value.setTextSize(10.8f * dp);
        float maxW = Math.max(6 * dp, r.width() - 4 * dp);
        float mw = value.measureText(main);
        if (mw > maxW && mw > 0) value.setTextSize(10.8f * dp * maxW / mw);
        value.setColor(active ? YELLOW : WHITE);
        c.drawText(main, r.centerX(), r.centerY() - 1 * dp, value);

        label.setTextSize(7.1f * dp);
        float lw = label.measureText(sub);
        if (lw > maxW && lw > 0) label.setTextSize(7.1f * dp * maxW / lw);
        label.setColor((active || auto) ? YELLOW : GREY);
        c.drawText(sub, r.centerX(), r.centerY() + 9 * dp, label);
        if (active) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(YELLOW);
            c.drawCircle(r.right - 6 * dp, r.top + 6 * dp, 1.8f * dp, p);
        }
        label.setColor(GREY);
        value.setColor(WHITE);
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

    /** Dual input meter: L/R bars sit beside the histogram, only while recording. */
    private void drawAudioMeter(Canvas c, RectF pic) {
        if (!audioOn || !recording || readout == null) return;
        float w = 54 * dp, hh = 34 * dp;
        float x0 = pic.left + 14 * dp + (histOn ? 100 * dp : 0);
        float y1 = pic.bottom - 14 * dp;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x59000000);
        rf.set(x0, y1 - hh, x0 + w, y1);
        c.drawRoundRect(rf, 8 * dp, 8 * dp, p);
        float barL = x0 + 16 * dp, barR = x0 + w - 6 * dp;
        float top = y1 - hh + 7 * dp, bottom = y1 - 7 * dp;
        float h = bottom - top;
        label.setTextSize(7.2f * dp);
        label.setTextAlign(Paint.Align.CENTER);
        label.setColor(GREY);
        c.drawText("L", barL - 7 * dp, top + h * 0.25f + 2.5f * dp, label);
        c.drawText("R", barL - 7 * dp, top + h * 0.75f + 2.5f * dp, label);
        for (int ch = 0; ch < 2; ch++) {
            float lvl = ch == 0 ? audioL.f() : audioR.f();
            float y = top + ch * h * 0.5f + 1.5f * dp;
            float bh = h * 0.5f - 3 * dp;
            rf.set(barL, y, barR, y + bh);
            p.setColor(0x35FFFFFF);
            c.drawRoundRect(rf, 2 * dp, 2 * dp, p);
            float fill = Math.max(0.02f, Math.min(1f, lvl));
            rf.set(barL, y, barL + (barR - barL) * fill, y + bh);
            int col = lvl > 0.93f ? 0xFFFF453A : lvl > 0.76f ? 0xFFF6C200 : 0xFF34C759;
            p.setColor(col);
            c.drawRoundRect(rf, 2 * dp, 2 * dp, p);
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

    /**
     * Slim vertical zoom rail at the right edge of the picture, Final Cut Camera style. Log
     * travel, small optical-stop ticks and labels, a yellow thumb; no wide black pill. It sits
     * inside the picture, clear of the shutter, settings and lens column in both orientations.
     */
    private RectF zoomBarRect(RectF pic) {
        float x = pic.right - 20 * dp;
        float top = pic.top + (portrait() ? 72 : 82) * dp;
        float bottom = pic.bottom - (portrait() ? 22 : 28) * dp;
        if (bottom - top < 150 * dp) {
            top = pic.top + 38 * dp;
            bottom = pic.bottom - 16 * dp;
        }
        if (bottom - top < 90 * dp) bottom = top + 90 * dp;
        zoomTrackL = x;
        zoomTrackY = top;
        zoomTrackR = bottom;
        zoomBar.set(x - 36 * dp, top - 18 * dp, x + 26 * dp, bottom + 18 * dp);
        return zoomBar;
    }

    private void layoutZoomTrack() {
        // kept for the existing call sites; the rail geometry lives in zoomBarRect()
    }

    /** Persistent rail: stays visible (dimmed) while the chrome sleeps. */
    private void drawZoomSlider(Canvas c, RectF pic, float chromeAlpha) {
        if (!zoomOpen && !zoomDragging && !pinching) return;
        if (zoomPresets.length < 2 || isSwitching() || lensMenu || proPanel != PANEL_NONE) return;
        float a = 0.52f + 0.48f * Math.max(0, Math.min(1, chromeAlpha));
        int layer = -1;
        if (chromeAlpha > 0.02f && a < 0.995f) {
            layer = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (255 * a));
        }
        drawZoomSlider(c, pic);
        if (layer >= 0) c.restoreToCount(layer);
    }

    /** Slim track, yellow fill, optical stop ticks + labels and a small yellow thumb. */
    private void drawZoomSlider(Canvas c, RectF pic) {
        zoomBarRect(pic);
        float x = zoomTrackL, top = zoomTrackY, bottom = zoomTrackR;
        float t = Math.max(0, Math.min(1, zoomSlide.f()));
        float thumbY = bottom - (bottom - top) * t;

        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(1.8f * dp);
        p.setColor(0x3DFFFFFF);
        c.drawLine(x, top, x, bottom, p);
        p.setColor(YELLOW);
        c.drawLine(x, bottom, x, thumbY, p);

        value.setTextAlign(Paint.Align.RIGHT);
        for (int k = 0; k < zoomPresets.length; k++) {
            float py = bottom - (bottom - top) * zoomPos(zoomPresets[k]);
            boolean on = Math.abs(Math.log(zoom / Math.max(0.01f, zoomPresets[k]))) < 0.02f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(on ? 1.6f * dp : 1f * dp);
            p.setColor(on ? YELLOW : 0x99FFFFFF);
            c.drawLine(x - 3 * dp, py, x + (on ? 7 : 5) * dp, py, p);
            String text = zoomLabels != null && k < zoomLabels.length ? zoomLabels[k] : "1×";
            value.setTextSize((on ? 10.5f : 9.5f) * dp);
            value.setColor(on ? YELLOW : 0xCCFFFFFF);
            c.drawText(text, x - 10 * dp, py + 3.5f * dp, value);
        }

        // Yellow capsule thumb, not a big white dot.
        float tw = 3.2f * dp, th = 9f * dp * Math.max(0.85f, zoomThumb.f());
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x66000000);
        rf.set(x - tw - 1.5f * dp, thumbY - th, x + tw + 1.5f * dp, thumbY + th);
        c.drawRoundRect(rf, tw + 1.5f * dp, tw + 1.5f * dp, p);
        p.setColor(YELLOW);
        rf.set(x - tw, thumbY - th, x + tw, thumbY + th);
        c.drawRoundRect(rf, tw, tw, p);
        if (zoomDragging || pinching) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.3f * dp);
            p.setColor(0x99F6C200);
            c.drawCircle(x, thumbY, 13 * dp, p);
        }

        // Current value in a small dark pill above the rail.
        value.setTextAlign(Paint.Align.CENTER);
        value.setTextSize(10.5f * dp);
        float tw2 = value.measureText(zoomText) + 16 * dp;
        float px = Math.max(pic.left + 8 * dp + tw2 / 2,
                Math.min(pic.right - 8 * dp - tw2 / 2, x + tw2 / 2 + 2 * dp));
        float py = top - 28 * dp;
        rf.set(px - tw2 / 2, py - 10 * dp, px + tw2 / 2, py + 10 * dp);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xB3000000);
        c.drawRoundRect(rf, 10 * dp, 10 * dp, p);
        value.setColor(zoomDragging || pinching ? YELLOW : WHITE);
        c.drawText(zoomText, px, py + 4 * dp, value);
        value.setTextAlign(Paint.Align.CENTER);
        value.setColor(WHITE);
    }

    private static String formatZoom(float z) {
        if (z >= 9.95f) return "10×";
        float r = Math.round(z * 10) / 10f;
        return (Math.abs(r - Math.round(r)) < 0.05f ? String.valueOf(Math.round(r)) : String.valueOf(r)) + "×";
    }

    private int zoomHit(float x, float y, RectF pic) {
        if (!zoomOpen && !zoomDragging && !pinching) return -1;
        if (zoomPresets.length < 2 || isSwitching()) return -1;
        RectF bar = zoomBarRect(pic);
        if (!bar.contains(x, y)) return -1;
        // A stop label wins within 18 dp vertically; anywhere else on the rail is the track.
        int best = -1;
        float bd = 18 * dp;
        for (int k = 0; k < zoomPresets.length; k++) {
            float py = zoomTrackR - (zoomTrackR - zoomTrackY) * zoomPos(zoomPresets[k]);
            float d = Math.abs(y - py);
            if (d < bd) { bd = d; best = k; }
        }
        return best >= 0 ? ZOOM_CHIP + best : ZOOM_SLIDER;
    }

    /** The rail is vertical: the pointer's Y maps to log zoom travel. */
    private void zoomFromX(float y, boolean force) {
        float span = Math.max(1, zoomTrackR - zoomTrackY);
        float z = posZoom((zoomTrackR - y) / span);
        if (Math.abs(z - zoom) > 0.0005f) {
            zoom = z;
            zoomSlide.snap(zoomPos(z));
            updateZoomText();
        }
        int near = nearestPreset(z);
        if (near != zoomNearPreset) {
            zoomNearPreset = near;
            if (near >= 0) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        long now = SystemClock.uptimeMillis();
        if (!isSwitching() && (force || now - zoomSentAt > 45)) {
            zoomSentAt = now;
            cb.onZoom(z);
        }
        invalidate();
    }

    /** Log-distance to a lens stop, in ratio space (5% is close enough to snap). */
    private int nearestPreset(float z) {
        int best = -1;
        float bd = 0.05f;
        for (int k = 0; k < zoomPresets.length; k++) {
            if (zoomPresets[k] <= 0) continue;
            float d = Math.abs((float) Math.log(z / zoomPresets[k]));
            if (d < bd) { bd = d; best = k; }
        }
        return best;
    }

    /** Immediate, exact stop selection: one onZoom, plus the matching physical lens. */
    private void selectPreset(int k) {
        if (k < 0 || k >= zoomPresets.length) return;
        float z = zoomPresets[k];
        zoom = z;
        zoomSlide.snap(zoomPos(z));
        zoomNearPreset = k;
        updateZoomText();
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        zoomThumb.snap(1.35);
        zoomThumb.to(1);
        // One path only: onZoom carries the exact stop ratio, and the host resolves it to the
        // matching physical lens. Calling onLens here too would start a second lens switch.
        if (isSwitching()) {
            pendingZoom = true;
            pendingZoomRatio = z;
        } else {
            cb.onZoom(z);
        }
        kick();
    }

    private void finishZoomDrag() {
        zoomDragging = false;
        zoomThumb.to(1);
        int k = nearestPreset(zoom);
        if (k >= 0) {
            selectPreset(k);
        } else {
            zoomSlide.snap(zoomPos(zoom));
            zoomNearPreset = -1;
            if (isSwitching()) {
                pendingZoom = true;
                pendingZoomRatio = zoom;
            } else {
                cb.onZoom(zoom);
            }
            kick();
        }
        showControls();
    }

    private void finishPinch() {
        zoomThumb.to(1);
        int k = nearestPreset(zoom);
        if (k >= 0) {
            selectPreset(k);
        } else {
            zoomSlide.snap(zoomPos(zoom));
            zoomNearPreset = -1;
            if (isSwitching()) {
                pendingZoom = true;
                pendingZoomRatio = zoom;
            } else {
                cb.onZoom(zoom);
            }
            kick();
        }
        showControls();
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

    private String minimalLensText() {
        DeviceSetup.Lens l = currentLens();
        String z = formatZoom(zoom);
        return l == null ? z : (l.front ? "FRONT " : l.label() + " ") + z;
    }

    private RectF minimalLensBounds() {
        value.setTextSize(11.5f * dp);
        float w = 30 * dp + value.measureText(minimalLensText());
        float left = statusLeftEdge();
        float top = statusTop() + (recording ? 32 * dp : 0);
        return new RectF(left, top, left + w, top + 26 * dp);
    }

    // ------------------------------------------------------------------ mini menu
    // One focused slider panel at a time. It floats inside the bottom of the picture so it
    // never covers the centre or the record button. The track is a functional gradient:
    // ISO dark->light, WB cold->white->warm, EV negative->neutral->positive.

    private void openProPanel(int control) {
        if (control < Q_ISO || control > Q_FOCUS) return;
        proPanel = control;
        proDragging = false;
        proPanelTouch = false;
        updatePictureRect();
        rowLayout();
        proPanelBounds();
        ensureProGradient();
        updateProRangeText();
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        showControls();
        kick();
    }

    private void closeProPanel() {
        proPanel = PANEL_NONE;
        proDragging = false;
        proPanelTouch = false;
        invalidate();
    }

    private float proPanelWidth() {
        return Math.max(160 * dp, Math.min(280 * dp, picRect.width() - 24 * dp));
    }

    private RectF proPanelBounds() {
        updatePictureRect();
        rowLayout();
        float w = proPanelWidth();
        float h = 88 * dp;
        float bottom = portrait()
                ? shutterY() - shutterRing() - 14 * dp
                : picRect.bottom - 10 * dp;
        bottom = Math.max(picRect.top + 8 * dp + h,
                Math.min(bottom, getHeight() - insetB - 8 * dp));
        float cx = proPanel >= 0 && proPanel < QUICK_COUNT
                ? quickSlots[proPanel].centerX() : picRect.centerX();
        float left = Math.max(picRect.left + 10 * dp,
                Math.min(picRect.right - 10 * dp - w, cx - w / 2));
        float top = Math.max(picRect.top + 8 * dp, bottom - h);
        proPanelRect.set(left, top, left + w, top + h);
        proModeRect.set(left + w - 14 * dp - 58 * dp, top + 8 * dp,
                left + w - 14 * dp, top + 28 * dp);
        proTrackRect.set(left + 14 * dp, top + 54 * dp, left + w - 14 * dp, top + 62 * dp);
        return proPanelRect;
    }

    private int proPanelHit(float x, float y) {
        proPanelBounds();
        if (!proPanelRect.contains(x, y)) return -1;
        if (proModeRect.contains(x, y)) return PANEL_MODE;
        // The visible track is deliberately thin; the finger is not. Give it a generous
        // vertical target so a drag does not have to land on eight pixels.
        float slop = 16 * dp;
        if (x >= proTrackRect.left - slop && x <= proTrackRect.right + slop
                && y >= proTrackRect.top - slop && y <= proTrackRect.bottom + slop) {
            return PANEL_TRACK;
        }
        return PANEL_BODY;
    }

    private void ensureProGradient() {
        float width = Math.max(1, proTrackRect.width());
        if (proGradientFor == proPanel && Math.abs(width - proGradientWidth) < 0.5f) return;
        int[] colors;
        switch (proPanel) {
            case Q_WB: colors = GRAD_WB; break;
            case Q_EV: colors = GRAD_EV; break;
            case Q_SHUTTER: colors = GRAD_SHUTTER; break;
            case Q_FOCUS: colors = GRAD_FOCUS; break;
            default: colors = GRAD_ISO; break;
        }
        proGradient = new LinearGradient(0, 0, width, 0, colors, null, Shader.TileMode.CLAMP);
        proGradientFor = proPanel;
        proGradientWidth = width;
    }

    private void updateProRangeText() {
        switch (proPanel) {
            case Q_ISO:
                proMinText = String.valueOf((int) isoMin);
                proMaxText = String.valueOf((int) isoMax);
                break;
            case Q_SHUTTER: {
                long hi = Math.max(1L, Math.min(shutterMaxNs, 1_000_000_000L / Math.max(1, fps)));
                proMinText = shutterSpeed(Math.max(1L, shutterMinNs));
                proMaxText = shutterSpeed(hi);
                break;
            }
            case Q_WB:
                proMinText = "2000K";
                proMaxText = "10000K";
                break;
            case Q_EV:
                proMinText = "-2.0";
                proMaxText = "+2.0";
                break;
            default:
                proMinText = "∞";
                proMaxText = minFocusDiopters > 0 ? focusDistance(minFocusDiopters) : "—";
                break;
        }
    }

    private String proTitle() {
        switch (proPanel) {
            case Q_ISO: return "ISO";
            case Q_SHUTTER: return "SHUTTER";
            case Q_WB: return "WHITE BALANCE";
            case Q_EV: return "EV";
            default: return "FOCUS";
        }
    }

    private String proValueText() {
        switch (proPanel) {
            case Q_ISO: return isoText;
            case Q_SHUTTER: return shutterText;
            case Q_WB: return manualWbOn && manualTint != 0
                    ? wbText + "  " + (manualTint > 0 ? "+" : "") + manualTint : wbText;
            case Q_EV: return evText;
            default: return focusText;
        }
    }

    private boolean proAuto() {
        switch (proPanel) {
            case Q_ISO: return !manualExposureOn;
            case Q_SHUTTER: return false;
            case Q_WB: return !manualWbOn;
            case Q_FOCUS: return !manualFocusOn;
            default: return false;
        }
    }

    private String proModeText() {
        switch (proPanel) {
            case Q_SHUTTER: return shutterAngleUnit ? "ANGLE" : "SPEED";
            case Q_ISO:
            case Q_WB: return proAuto() ? "AUTO" : "MANUAL";
            case Q_FOCUS: return manualFocusOn ? "MF" : "AF";
            default: return "RESET";
        }
    }

    private float proFraction() {
        switch (proPanel) {
            case Q_ISO: {
                float lo = Math.max(1f, isoMin), hi = Math.max(lo, isoMax);
                float v = Math.max(lo, Math.min(hi, shownIso()));
                return (float) (Math.log(v / lo) / Math.log(hi / lo));
            }
            case Q_SHUTTER: {
                long lo = Math.max(1L, shutterMinNs);
                long hi = Math.max(lo, Math.min(shutterMaxNs, 1_000_000_000L / Math.max(1, fps)));
                long v = Math.max(lo, Math.min(hi, shownShutterNs()));
                return (float) (Math.log(v / (double) lo) / Math.log(hi / (double) lo));
            }
            case Q_WB:
                return Math.max(0f, Math.min(1f, (shownKelvin() - 2000f) / 8000f));
            case Q_EV:
                return Math.max(0f, Math.min(1f, (bias + 2f) / 4f));
            default: {
                float hi = Math.max(0.01f, minFocusDiopters);
                float v = manualFocusOn ? manualFocusD : shownFocus();
                return Math.max(0f, Math.min(1f, v / hi));
            }
        }
    }

    private void panelAction() {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        switch (proPanel) {
            case Q_SHUTTER:
                shutterAngleUnit = !shutterAngleUnit;
                cb.onShutterAngleView(shutterAngleUnit);
                showHud(shutterAngleUnit ? "Shutter Angle" : "Shutter Speed");
                break;
            case Q_ISO:
                if (manualExposureOn) {
                    manualExposureOn = false;
                    manualIsoOn = false;
                    manualShutterOn = false;
                    cb.onManualExposure(false);
                } else if (!manualSensorCap) {
                    showHud("Manual exposure unsupported");
                    break;
                } else {
                    manualIso = shownIso();
                    manualShutterNs = shownShutterNs();
                    manualExposureOn = true;
                    manualIsoOn = true;
                    manualShutterOn = true;
                    cb.onManualIso(manualIso);
                    cb.onManualShutterNs(manualShutterNs);
                }
                break;
            case Q_WB:
                if (manualWbOn) {
                    manualWbOn = false;
                    cb.onWhiteBalanceAuto(true);
                } else {
                    manualKelvin = shownKelvin();
                    manualWbOn = true;
                    cb.onManualKelvin(manualKelvin);
                    cb.onManualTint(manualTint);
                }
                break;
            case Q_FOCUS:
                if (manualFocusOn) {
                    manualFocusOn = false;
                    cb.onManualFocus(0f, false);
                } else if (manualFocusCap && minFocusDiopters > 0.01f) {
                    manualFocusD = Math.max(0.01f, Math.min(minFocusDiopters,
                            manualFocusD > 0.01f ? manualFocusD : shownFocus()));
                    manualFocusOn = true;
                    cb.onManualFocus(manualFocusD, true);
                } else {
                    showHud("Fixed focus");
                }
                break;
            default:
                bias = 0;
                sunOffset.to(0);
                cb.onExposureBias(0);
                break;
        }
        updateQuickCache();
        kick();
    }

    private void beginProDrag(float x, float y) {
        proDragging = true;
        proDownX = x;
        proDownY = y;
        switch (proPanel) {
            case Q_ISO:
            case Q_SHUTTER:
                proStartValue = shownIso();
                proStartNs = shownShutterNs();
                break;
            case Q_WB:
                proStartKelvin = shownKelvin();
                proStartTint = manualWbOn ? manualTint : 0;
                break;
            case Q_EV:
                proStartValue = bias;
                break;
            default:
                proStartValue = shownFocus();
                break;
        }
    }

    private void enterManualExposure(float iso, long ns) {
        manualExposureOn = true;
        manualIsoOn = true;
        manualShutterOn = true;
        manualIso = iso;
        manualShutterNs = ns;
        cb.onManualIso(manualIso);
        cb.onManualShutterNs(manualShutterNs);
    }

    private void updateProDrag(float x, float y, boolean force) {
        if (!proDragging) return;
        long now = SystemClock.uptimeMillis();
        float span = Math.max(1, proTrackRect.width());
        float dx = x - proDownX;
        float dy = y - proDownY;
        switch (proPanel) {
            case Q_ISO: {
                if (!manualExposureOn && !manualSensorCap) { showHud("Manual exposure unsupported"); return; }
                if (!manualExposureOn) enterManualExposure(proStartValue, proStartNs);
                float stops = Math.max(2f, (float) (Math.log(isoMax / isoMin) / Math.log(2)));
                float v = proStartValue * (float) Math.pow(2, dx / span * stops);
                v = Math.max(isoMin, Math.min(isoMax, Math.round(v / 10f) * 10f));
                manualIso = v;
                manualIsoOn = true;
                manualExposureOn = true;
                manualShutterOn = true;
                if (!force && now - quickSentAt < 45) break;
                quickSentAt = now;
                cb.onManualIso(v);
                break;
            }
            case Q_SHUTTER: {
                if (!manualExposureOn && !manualSensorCap) { showHud("Manual exposure unsupported"); return; }
                if (!manualExposureOn) enterManualExposure(proStartValue, proStartNs);
                long frame = 1_000_000_000L / Math.max(1, readout != null && readout.fps > 0 ? readout.fps : fps);
                long hi = Math.max(1L, Math.min(shutterMaxNs, frame));
                long lo = Math.max(1L, Math.min(shutterMinNs, hi));
                double stops = Math.max(1.0, Math.log((double) hi / lo) / Math.log(2));
                long v = (long) (Math.max(lo, Math.min(hi,
                        proStartNs * Math.pow(2, dx / span * stops))) / 1000L) * 1000L;
                manualShutterNs = v;
                manualShutterOn = true;
                manualExposureOn = true;
                manualIsoOn = true;
                if (!force && now - quickSentAt < 45) break;
                quickSentAt = now;
                cb.onManualShutterNs(v);
                break;
            }
            case Q_WB: {
                int v = Math.round(proStartKelvin + dx / span * 8000f);
                v = Math.max(2000, Math.min(10000, Math.round(v / 50f) * 50));
                int t = Math.round(proStartTint - dy / span * 220f);
                t = Math.max(-100, Math.min(100, t));
                manualKelvin = v;
                manualTint = t;
                manualWbOn = true;
                if (!force && now - quickSentAt < 45) break;
                quickSentAt = now;
                cb.onManualKelvin(v);
                cb.onManualTint(t);
                break;
            }
            case Q_EV: {
                float v = Math.max(-2f, Math.min(2f, proStartValue + dx / span * 4f));
                bias = Math.round(v * 10f) / 10f;
                if (!force && now - quickSentAt < 45) break;
                quickSentAt = now;
                cb.onExposureBias(bias);
                break;
            }
            default: {
                float hi = Math.max(0.01f, minFocusDiopters);
                float v = Math.max(0f, Math.min(hi,
                        Math.round((proStartValue + dx / span * hi) * 100f) / 100f));
                manualFocusD = v;
                manualFocusOn = true;
                if (!force && now - quickSentAt < 45) break;
                quickSentAt = now;
                cb.onManualFocus(v, true);
                break;
            }
        }
        updateQuickCache();
        invalidate();
    }

    private void handleProPanelTouch(MotionEvent ev, float x, float y) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            int hit = proPanelHit(x, y);
            if (hit == PANEL_MODE) {
                panelAction();
            } else if (hit == PANEL_TRACK) {
                beginProDrag(x, y);
            }
            return;
        }
        if (proDragging && action == MotionEvent.ACTION_MOVE) {
            updateProDrag(x, y, false);
            return;
        }
        if (proDragging && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
            if (action == MotionEvent.ACTION_UP) updateProDrag(x, y, true);
            proDragging = false;
            updateQuickCache();
            invalidate();
        }
    }

    /** Compact single-control mini-menu with a functional gradient track. */
    private void drawProPanel(Canvas c) {
        if (proPanel == PANEL_NONE) return;
        RectF box = proPanelBounds();
        ensureProGradient();
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x55000000);
        rf.set(box);
        rf.offset(0, 2 * dp);
        c.drawRoundRect(rf, 16 * dp, 16 * dp, p);
        p.setColor(0xEE121214);
        c.drawRoundRect(box, 16 * dp, 16 * dp, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, 0.6f * dp));
        p.setColor(0x33FFFFFF);
        c.drawRoundRect(box, 16 * dp, 16 * dp, p);

        value.setTextAlign(Paint.Align.LEFT);
        value.setTextSize(10.5f * dp);
        value.setColor(0xFFB8B8BD);
        c.drawText(proTitle(), box.left + 14 * dp, box.top + 19 * dp, value);

        boolean auto = proAuto();
        p.setStyle(Paint.Style.FILL);
        p.setColor(auto ? 0x2EF6C200 : 0x1AFFFFFF);
        c.drawRoundRect(proModeRect, 9 * dp, 9 * dp, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, 0.5f * dp));
        p.setColor(auto ? 0x66F6C200 : 0x33FFFFFF);
        c.drawRoundRect(proModeRect, 9 * dp, 9 * dp, p);
        value.setTextAlign(Paint.Align.CENTER);
        value.setTextSize(8.2f * dp);
        value.setColor(auto ? YELLOW : WHITE);
        c.drawText(proModeText(), proModeRect.centerX(), proModeRect.centerY() + 3 * dp, value);

        value.setTextAlign(Paint.Align.RIGHT);
        value.setTextSize(13.5f * dp);
        value.setColor(auto ? YELLOW : WHITE);
        c.drawText(proValueText(), proModeRect.left - 8 * dp, box.top + 38 * dp, value);

        gradientMatrix.setTranslate(proTrackRect.left, 0);
        if (proGradient != null) proGradient.setLocalMatrix(gradientMatrix);
        gradientPaint.setShader(proGradient);
        c.drawRoundRect(proTrackRect, 4 * dp, 4 * dp, gradientPaint);
        gradientPaint.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, 0.5f * dp));
        p.setColor(0x33FFFFFF);
        c.drawRoundRect(proTrackRect, 4 * dp, 4 * dp, p);
        p.setColor(0x3DFFFFFF);
        for (int k = 1; k < 4; k++) {
            float tickX = proTrackRect.left + proTrackRect.width() * k / 4f;
            c.drawLine(tickX, proTrackRect.top + 1.5f * dp,
                    tickX, proTrackRect.bottom - 1.5f * dp, p);
        }

        float u = Math.max(0f, Math.min(1f, proFraction()));
        float tx = proTrackRect.left + proTrackRect.width() * u;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x66000000);
        c.drawCircle(tx, proTrackRect.centerY() + 1.5f * dp, 8.5f * dp, p);
        p.setColor(WHITE);
        c.drawCircle(tx, proTrackRect.centerY(), 7 * dp, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f * dp);
        p.setColor(YELLOW);
        c.drawCircle(tx, proTrackRect.centerY(), 8.8f * dp, p);

        value.setTextAlign(Paint.Align.LEFT);
        value.setTextSize(8f * dp);
        value.setColor(GREY);
        c.drawText(proMinText, proTrackRect.left, box.top + 78 * dp, value);
        value.setTextAlign(Paint.Align.RIGHT);
        c.drawText(proMaxText, proTrackRect.right, box.top + 78 * dp, value);
        value.setTextAlign(Paint.Align.CENTER);
        value.setColor(WHITE);
    }

    private int hit(float x, float y) {
        updatePictureRect();
        if (chromeHidden() && minimalMode) {
            // Minimal state: only the record button, lens / zoom indicator and zoom pill are
            // live. Every other control is intentionally invisible in this mode.
            if (minimalLensBounds().contains(x, y)) return B_LENS;
            if (near(x, y, shutterX(), shutterY(), shutterRing() + 12 * dp)) return B_SHUTTER;
            if (statusBounds.contains(x, y)) return -4;
            int z = zoomHit(x, y, picRect);
            if (z >= 0) return z;
            if (picRect.contains(x, y)) return PICTURE;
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

        // The record ring sits just above the rail. Its hit test runs after the quick rail so a
        // tap at the top edge of a chip opens the chip, not the shutter.
        // The settings button shares the bottom-right corner with the lower end of the zoom
        // rail; the button must win the tap there.
        if (near(x, y, settingsX(), settingsY(), (portrait() ? 28 : 32) * dp)) return B_SETTINGS;
        int q = quickHit(x, y);
        if (q >= 0) return q;

        // The zoom pill sits above the picture and must win before the generic picture tap.
        int z = zoomHit(x, y, picRect);
        if (z >= 0) return z;

        boolean por = portrait();
        if ((lenses.size() > 1 || zoomPresets.length > 1)
                && Math.abs(x - lensButtonX()) < (por ? 34 : 52) * dp
                && Math.abs(y - lensY()) < (por ? 22 : 20) * dp) return B_LENS;
        float tr = (por ? 23 : 32) * dp;
        for (int i = 0; i < TILE_COUNT; i++) {
            if (!tileShown(i)) continue;
            if (near(x, y, tileX(i), tileY(i), tr)) return i;
        }
        if (near(x, y, shutterX(), shutterY(), shutterRing() + 8 * dp)) return B_SHUTTER;
        if (near(x, y, galleryX(), galleryY(), (por ? 28 : 32) * dp)) return B_GALLERY;
        if (near(x, y, settingsX(), settingsY(), (por ? 28 : 32) * dp)) return B_SETTINGS;
        if (Math.abs(x - lookX()) < (por ? 30 : 50) * dp
                && Math.abs(y - lookY()) < 22 * dp) return B_LOOK;
        if (picRect.contains(x, y)) return PICTURE;
        return -1;
    }

    /** Quick rail with vertical slop; the black bar is short but fingers are not. */
    private int quickHit(float x, float y) {
        RectF[] lay = rowLayout();
        float slop = 7 * dp;
        for (int i = 0; i < QUICK_COUNT; i++) {
            RectF r = lay[i];
            if (r.isEmpty()) continue;
            if (x >= r.left - 3 * dp && x <= r.right + 3 * dp
                    && y >= r.top - slop && y <= r.bottom + slop) return QUICK_BASE + i;
        }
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
        if (proPanel != PANEL_NONE) {
            int action = ev.getActionMasked();
            if (proPanelTouch || proDragging) {
                handleProPanelTouch(ev, x, y);
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    proPanelTouch = false;
                }
                return true;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                if (proPanelBounds().contains(x, y)) {
                    proPanelTouch = true;
                    handleProPanelTouch(ev, x, y);
                    return true;
                }
                // A quick chip keeps the panel alive until its tap/drag decides; the shutter
                // and everything else dismiss the panel first.
                if (quickHit(x, y) < 0) {
                    boolean shutter = near(x, y, shutterX(), shutterY(), shutterRing() + 12 * dp);
                    closeProPanel();
                    pressed = -1;
                    pressedFromHidden = false;
                    if (!shutter) return true;
                }
            }
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = x;
                downY = y;
                longFired = false;
                dragBias = false;
                pinching = false;
                quickDrag = -1;
                quickDragging = false;
                quickStep = Integer.MIN_VALUE;
                pendingZoom = false;
                boolean hidden = chromeHidden();
                pressedFromHidden = hidden;
                pressed = hit(x, y);
                if (pressed >= QUICK_BASE && pressed < QUICK_BASE + QUICK_COUNT) {
                    beginQuick(pressed - QUICK_BASE, x, y);
                }
                zoomDragging = pressed == ZOOM_SLIDER;
                if (zoomDragging) {
                    layoutZoomTrack();
                    zoomThumb.snap(1.5);
                    zoomFromX(y, true);
                }
                if (pressed == B_SHUTTER) shutterPress.to(0.9);
                else if (pressed >= 0 && pressed < press.length) press[pressed].to(0.88);
                if (pressed == PICTURE && !hidden) {
                    biasAtDown = bias;
                    postDelayed(longPress, 500);
                }
                showControls();
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (quickDrag >= 0) {
                    if (quickDragging) sendQuick(quickDrag, true, SystemClock.uptimeMillis());
                    quickDrag = -1;
                    quickDragging = false;
                    pressed = -1;
                }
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
                    finishPinch();
                    pressed = -1;
                    removeCallbacks(longPress);
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (pinching && ev.getPointerCount() >= 2) {
                    float d = spacing(ev);
                    if (pinchStartDist > 1 && d > 1 && zoomPresets.length > 0) {
                        float z = Math.max(zoomMin, Math.min(zoomMax, pinchStartZoom * d / pinchStartDist));
                        if (Math.abs(z - zoom) > 0.005f) {
                            zoom = z;
                            zoomSlide.snap(zoomPos(z));
                            updateZoomText();
                            int near = nearestPreset(z);
                            if (near != zoomNearPreset) {
                                zoomNearPreset = near;
                                if (near >= 0) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                            }
                            if (!isSwitching()) cb.onZoom(z);
                            invalidate();
                        }
                    }
                    return true;
                }
                if (quickDrag >= 0) {
                    handleQuickMove(x, y);
                    return true;
                }
                if (zoomDragging) {
                    zoomFromX(y, false);
                    return true;
                }
                // A press that started on a lens stop becomes a normal rail drag once it
                // moves vertically, so stops are both tappable and draggable.
                if (pressed >= ZOOM_CHIP && pressed < ZOOM_CHIP + zoomPresets.length
                        && Math.abs(y - downY) > 8 * dp
                        && Math.abs(y - downY) > Math.abs(x - downX)) {
                    layoutZoomTrack();
                    zoomDragging = true;
                    zoomThumb.snap(1.5);
                    zoomFromX(y, false);
                    return true;
                }
                if (pressed == PICTURE && !pressedFromHidden && focusPx >= 0
                        && focusAlpha.f() > 0.05f
                        && Math.abs(y - downY) > 10 * dp && Math.abs(y - downY) > Math.abs(x - downX)) {
                    removeCallbacks(longPress);
                    dragBias = true;
                    bias = Math.max(-2f, Math.min(2f, biasAtDown - (y - downY) / (45 * dp)));
                    sunOffset.snap(-bias * 40 * dp);
                    focusAlpha.to(1);
                    focusShownAt = SystemClock.elapsedRealtime();
                    cb.onExposureBias(bias);
                    updateQuickCache();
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
                    if (quickDrag >= 0 && quickDragging) sendQuick(quickDrag, true, SystemClock.uptimeMillis());
                    quickDrag = -1;
                    quickDragging = false;
                    zoomDragging = false;
                    zoomThumb.to(1);
                    showControls();
                    return true;
                }
                if (quickDrag >= 0) {
                    finishQuickDrag(x, y);
                    return true;
                }
                if (zoomDragging) {
                    finishZoomDrag();
                    return true;
                }
                showControls();
                if (fromHidden && b == PICTURE) {
                    // Waking the chrome must never refocus or re-expose the shot.
                    dragBias = false;
                    return true;
                }
                if (b == PICTURE) {
                    if (!dragBias && !longFired) focusTap(x, y, false);
                    dragBias = false;
                } else if (b == -3) {
                    setLensMenu(false);
                } else if (b >= QUICK_BASE && b < QUICK_BASE + QUICK_COUNT) {
                    if (hit(x, y) == b) quickTap(b - QUICK_BASE);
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

    // ------------------------------------------------------------------ quick rail gestures

    private long shownShutterNs() {
        if (manualExposureOn && manualShutterOn) return manualShutterNs;
        return readout != null && readout.exposureNs > 0 ? readout.exposureNs : manualShutterNs;
    }

    private int shownKelvin() {
        if (manualWbOn) return manualKelvin;
        return readout != null && readout.cctK > 0 ? readout.cctK : manualKelvin;
    }

    private void beginQuick(int i, float x, float y) {
        if (isSwitching()) {
            quickDrag = -1;
            return;
        }
        if (i != Q_ISO && i != Q_SHUTTER && i != Q_WB && i != Q_EV && i != Q_FOCUS) {
            quickDrag = -1;
            return;
        }
        if ((i == Q_ISO || i == Q_SHUTTER) && !manualSensorCap) {
            showHud("Manual exposure unsupported");
            quickDrag = -1;
            return;
        }
        quickDrag = i;
        quickDragging = false;
        // A comfortable full-range drag, independent of how narrow the phone is.
        quickDragSpan = Math.max(140 * dp, rowLayout()[i].width() * 2f);
        if (i == Q_ISO) {
            quickStartValue = manualExposureOn ? manualIso : shownIso();
            quickStartNs = manualExposureOn ? manualShutterNs : shownShutterNs();
        } else if (i == Q_SHUTTER) {
            quickStartValue = manualExposureOn ? manualIso : shownIso();
            quickStartNs = manualExposureOn ? manualShutterNs : shownShutterNs();
        } else if (i == Q_EV) {
            quickStartValue = bias;
        } else if (i == Q_FOCUS) {
            quickStartValue = manualFocusOn ? manualFocusD : shownFocus();
        } else {
            quickStartKelvin = shownKelvin();
            quickStartTint = manualWbOn ? manualTint : 0;
        }
    }

    private int shownIso() {
        if (manualExposureOn && manualIsoOn) return Math.round(manualIso);
        return readout != null && readout.iso > 0 ? readout.iso : Math.round(manualIso);
    }

    private float shownFocus() {
        if (manualFocusOn) return manualFocusD;
        return readout != null && readout.focusDiopters > 0 ? readout.focusDiopters : 0f;
    }

    private void handleQuickMove(float x, float y) {
        float dx = x - downX, dy = y - downY;
        if (!quickDragging) {
            if (Math.abs(dx) < 7 * dp || Math.abs(dx) < Math.abs(dy) * 0.8f) return;
            quickDragging = true;
            if (proPanel != PANEL_NONE) closeProPanel();
        }
        long now = SystemClock.uptimeMillis();
        float span = Math.max(1, quickDragSpan);
        switch (quickDrag) {
            case Q_ISO: {
                if (!manualExposureOn) enterManualExposure(quickStartValue, quickStartNs);
                float stops = Math.max(2f, (float) (Math.log(isoMax / isoMin) / Math.log(2)));
                float v = quickStartValue * (float) Math.pow(2, dx / span * stops);
                v = Math.max(isoMin, Math.min(isoMax, Math.round(v / 10f) * 10f));
                manualIso = v;
                manualIsoOn = true;
                manualExposureOn = true;
                int step = Math.round(v / 100f);
                if (step != quickStep) {
                    quickStep = step;
                    tick(now);
                    updateQuickCache();
                }
                sendQuick(Q_ISO, false, now);
                break;
            }
            case Q_SHUTTER: {
                if (!manualExposureOn) enterManualExposure(quickStartValue, quickStartNs);
                long frame = 1_000_000_000L / Math.max(1, readout != null && readout.fps > 0 ? readout.fps : fps);
                long hi = Math.max(1L, Math.min(shutterMaxNs, frame));
                long lo = Math.max(1L, Math.min(shutterMinNs, hi));
                double stops = Math.max(1.0, Math.log((double) hi / lo) / Math.log(2));
                double ns = quickStartNs * Math.pow(2, dx / span * stops);
                long value = (long) (Math.max(lo, Math.min(hi, ns)) / 1000L) * 1000L;
                manualShutterNs = value;
                manualShutterOn = true;
                manualExposureOn = true;
                int fpsNow = readout != null && readout.fps > 0 ? readout.fps : fps;
                int step = (int) Math.round(value * 360.0 * fpsNow / 1e9 / 15.0);
                if (step != quickStep) {
                    quickStep = step;
                    tick(now);
                    updateQuickCache();
                }
                sendQuick(Q_SHUTTER, false, now);
                break;
            }
            case Q_WB: {
                int value = Math.round(quickStartKelvin + dx / span * 7500f);
                value = Math.max(2000, Math.min(10000, Math.round(value / 50f) * 50));
                int tintValue = Math.round(quickStartTint - dy / span * 220f);
                tintValue = Math.max(-100, Math.min(100, tintValue));
                manualKelvin = value;
                manualTint = tintValue;
                manualWbOn = true;
                int step = value / 100 + tintValue * 13;
                if (step != quickStep) {
                    quickStep = step;
                    tick(now);
                    updateQuickCache();
                }
                sendQuick(Q_WB, false, now);
                break;
            }
            case Q_FOCUS: {
                float range = Math.max(0.01f, minFocusDiopters);
                float value = quickStartValue + dx / span * range;
                value = Math.max(0f, Math.min(range, Math.round(value * 100f) / 100f));
                manualFocusD = value;
                manualFocusOn = true;
                int step = Math.round(value * 100f);
                if (step != quickStep) {
                    quickStep = step;
                    tick(now);
                    updateQuickCache();
                }
                sendQuick(Q_FOCUS, false, now);
                break;
            }
            case Q_EV: {
                float value = Math.max(-2f, Math.min(2f, quickStartValue + dx / span * 4.0f));
                value = Math.round(value * 10f) / 10f;
                bias = value;
                int step = Math.round(value * 5f);
                if (step != quickStep) {
                    quickStep = step;
                    tick(now);
                    updateQuickCache();
                }
                sendQuick(Q_EV, false, now);
                break;
            }
            default:
                break;
        }
        invalidate();
    }

    private void tick(long now) {
        if (now - quickHapticAt < 35) return;
        quickHapticAt = now;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    private void sendQuick(int i, boolean force, long now) {
        if (!force && now - quickSentAt < 45) return;
        quickSentAt = now;
        switch (i) {
            case Q_ISO: cb.onManualIso(manualIso); break;
            case Q_SHUTTER: cb.onManualShutterNs(manualShutterNs); break;
            case Q_WB:
                cb.onManualKelvin(manualKelvin);
                cb.onManualTint(manualTint);
                break;
            case Q_EV: cb.onExposureBias(bias); break;
            case Q_FOCUS: cb.onManualFocus(manualFocusD, manualFocusOn); break;
            default: break;
        }
    }

    private void finishQuickDrag(float x, float y) {
        int i = quickDrag;
        boolean dragged = quickDragging;
        quickDrag = -1;
        quickDragging = false;
        if (i < 0) return;
        if (!dragged) {
            quickTap(i);
            return;
        }
        sendQuick(i, true, SystemClock.uptimeMillis());
        updateQuickCache();
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        showControls();
        kick();
    }

    private void quickTap(int i) {
        if (isSwitching()) return;
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        switch (i) {
            case Q_ISO:
            case Q_SHUTTER:
            case Q_WB:
            case Q_EV:
            case Q_FOCUS: {
                boolean wasOpen = proPanel == i;
                openProPanel(i);
                if (i == Q_ISO) {
                    // Auto exposure goes straight to manual from the live AE values.
                    if (!manualExposureOn || wasOpen) panelAction();
                } else if ((i == Q_WB || i == Q_FOCUS) && wasOpen) {
                    panelAction();
                }
                break;
            }
            default:
                return;
        }
        updateQuickCache();
        invalidate();
        kick();
    }

    private void focusTap(float x, float y, boolean lock) {
        RectF pic = picture();
        if (!pic.contains(x, y) || isSwitching()) return;
        focusPx = x;
        focusPy = y;
        bias = 0;
        sunOffset.snap(0);
        updateQuickCache();
        focusScale.snap(1.45);
        focusScale.to(1);
        focusAlpha.snap(1);
        focusShownAt = SystemClock.elapsedRealtime();
        if (!lock && locked) setLocked(false);
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        cb.onFocus((x - pic.left) / pic.width(), (y - pic.top) / pic.height(), lock);
        kick();
    }

    // ------------------------------------------------------------------ accessibility

    @Override
    public AccessibilityNodeProvider getAccessibilityNodeProvider() {
        return a11yProvider;
    }

    private int a11yCount() {
        return 6 + TILE_COUNT;
    }

    private int a11yIdAt(int index) {
        return index < 6 ? index + 1 : A11Y_TILE_BASE + index - 6;
    }

    private int a11yAction(int id) {
        switch (id) {
            case A11Y_RECORD: return B_SHUTTER;
            case A11Y_GALLERY: return B_GALLERY;
            case A11Y_SETTINGS: return B_SETTINGS;
            case A11Y_LENS: return B_LENS;
            case A11Y_LOOK: return B_LOOK;
            case A11Y_MINIMAL: return B_MINIMAL;
            default:
                int tile = id - A11Y_TILE_BASE;
                return tile >= 0 && tile < TILE_COUNT ? tile : Integer.MIN_VALUE;
        }
    }

    private AccessibilityNodeInfo a11yNode(int id) {
        String label;
        boolean toggle = false, checked = false;
        switch (id) {
            case A11Y_RECORD:
                label = recording ? "Stop recording" : "Start recording";
                break;
            case A11Y_GALLERY:
                label = "Open gallery";
                break;
            case A11Y_SETTINGS:
                label = recording ? "Camera settings, stop recording to change" : "Camera settings";
                break;
            case A11Y_LENS:
                label = "Lens and zoom";
                break;
            case A11Y_LOOK:
                label = "Log look " + look;
                break;
            case A11Y_MINIMAL:
                label = minimalMode ? "Exit minimal mode" : "Minimal mode";
                break;
            default:
                int tile = id - A11Y_TILE_BASE;
                if (tile < 0 || tile >= TILE_COUNT || !tileShown(tile)) return null;
                toggle = true;
                switch (tile) {
                    case T_LOCK: label = "AE/AF lock"; checked = locked; break;
                    case T_STAB: label = "Stabilization"; checked = stab; break;
                    case T_NR: label = "Noise reduction"; checked = nr; break;
                    case T_PEAK: label = "Focus peaking"; checked = peakingOn; break;
                    default: label = "Tone mapping"; checked = tone; break;
                }
                label += checked ? ", on" : ", off";
                break;
        }
        RectF bounds = a11yBounds(id);
        if (bounds == null) return null;
        Rect parent = new Rect(Math.max(0, Math.round(bounds.left)), Math.max(0, Math.round(bounds.top)),
                Math.min(getWidth(), Math.round(bounds.right)), Math.min(getHeight(), Math.round(bounds.bottom)));
        if (parent.width() <= 0 || parent.height() <= 0) return null;
        AccessibilityNodeInfo n = AccessibilityNodeInfo.obtain(this, id);
        n.setSource(this, id);
        n.setParent(this);
        n.setPackageName(getContext().getPackageName());
        n.setClassName(toggle ? "android.widget.ToggleButton" : "android.widget.Button");
        n.setContentDescription(label);
        n.setEnabled(true);
        n.setClickable(true);
        n.setFocusable(true);
        n.setVisibleToUser(true);
        n.setBoundsInParent(parent);
        int[] loc = new int[2];
        getLocationOnScreen(loc);
        Rect screen = new Rect(parent);
        screen.offset(loc[0], loc[1]);
        n.setBoundsInScreen(screen);
        n.addAction(AccessibilityNodeInfo.ACTION_CLICK);
        if (toggle) {
            n.setCheckable(true);
            n.setChecked(checked);
        }
        return n;
    }

    private RectF a11yBounds(int id) {
        switch (id) {
            case A11Y_RECORD: {
                float r = shutterRing() + 12 * dp;
                return new RectF(shutterX() - r, shutterY() - r, shutterX() + r, shutterY() + r);
            }
            case A11Y_GALLERY: {
                float r = 28 * dp;
                return new RectF(galleryX() - r, galleryY() - r, galleryX() + r, galleryY() + r);
            }
            case A11Y_SETTINGS: {
                float r = 32 * dp;
                return new RectF(settingsX() - r, settingsY() - r, settingsX() + r, settingsY() + r);
            }
            case A11Y_LENS:
                return new RectF(lensButtonX() - 34 * dp, lensY() - 22 * dp,
                        lensButtonX() + 34 * dp, lensY() + 22 * dp);
            case A11Y_LOOK:
                return new RectF(lookX() - 30 * dp, lookY() - 22 * dp,
                        lookX() + 30 * dp, lookY() + 22 * dp);
            case A11Y_MINIMAL:
                return statusToggleBounds.width() > 0 ? new RectF(statusToggleBounds) : null;
            default: {
                int tile = id - A11Y_TILE_BASE;
                if (tile < 0 || tile >= TILE_COUNT) return null;
                float r = tileHalf();
                return new RectF(tileX(tile) - r, tileY(tile) - r,
                        tileX(tile) + r, tileY(tile) + r);
            }
        }
    }

    private void click(int b) {
        if (isSwitching() && b != B_GALLERY && b != B_MINIMAL && b != B_SETTINGS) return;   // camera restarting
        if (recording && b == B_GALLERY) {
            showHud("Stop recording to open the gallery");
            return;
        }
        if (recording && (b == B_SETTINGS || b == B_LOOK || b == B_RES || b == B_FPS
                || b == B_LENS || b == T_STAB)) {
            showHud("Stop recording to change this");
            return;
        }
        if (b >= ZOOM_CHIP && b < QUICK_BASE) {
            showControls();
            int k = b - ZOOM_CHIP;
            if (k >= 0 && k < zoomPresets.length) selectPreset(k);
            return;
        }
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (b == B_MINIMAL) {
            setMinimalMode(!minimalMode);
            cb.onMinimalMode(minimalMode);
            return;
        }
        showControls();
        switch (b) {
            case B_SHUTTER: cb.onShutter(); break;
            case B_GALLERY: cb.onGallery(); break;
            case B_SETTINGS: if (!recording) cb.onSettings(); break;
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
            case T_PEAK: peakingOn = !peakingOn; syncGlow(false); cb.onPeaking(peakingOn); break;
            case T_TONE: tone = !tone; syncGlow(false); cb.onToneMapping(tone); break;
            case B_LOOK: if (!recording) cb.onLookToggle(); break;
            case B_RES: if (!recording) cb.onResolutionCycle(); break;
            case B_FPS: if (!recording) cb.onFpsCycle(); break;
            case B_LENS:
                if (recording) break;
                if (!zoomOpen) {
                    zoomOpen = true;
                    if (lenses.size() > 1) setLensMenu(true);
                    showControls();
                } else {
                    zoomOpen = false;
                    setLensMenu(false);
                }
                break;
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
        moving |= audioL.step(dt);
        moving |= audioR.step(dt);
        moving |= hudAlpha.step(dt);
        moving |= lensMenuA.step(dt);
        moving |= cover.step(dt);
        moving |= levelAlpha.step(dt);
        moving |= chrome.step(dt);
        boolean zoomMoving = zoomSlide.step(dt);
        moving |= zoomMoving;
        moving |= zoomThumb.step(dt);
        if (!zoomDragging && !pinching && Math.abs(posZoom(zoomSlide.f()) - zoom) > 0.004f) {
            long now = SystemClock.uptimeMillis();
            if (!zoomMoving || now - zoomSentAt > 55) {
                zoomSentAt = now;
                zoom = posZoom(zoomSlide.f());
                updateZoomText();
                if (!isSwitching()) cb.onZoom(zoom);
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
