package dev.procam.proto;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

/**
 * Settings, as an iOS-style grouped sheet that springs up from the bottom. Three tabs keep the
 * camera, monitoring tools and audio apart: rounded cards of compact rows, uppercase section
 * headers, switches and expanding choice lists. Options this phone cannot do are greyed out
 * (from {@link DeviceSetup}); format options are locked while recording. Every row edits
 * {@link Settings} and reports the key that changed.
 */
final class SettingsSheet extends FrameLayout implements Choreographer.FrameCallback {
    interface Listener {
        void onChanged(String key);

        void onClosed();

        /** "Support" rows: copy or share the diagnostic log. */
        void onDiagnostics(boolean share);
    }

    static final String[] RESTART_KEYS = {"res", "aspect", "fps", "bitrate", "codec"};

    private static final int BG = 0xFF1C1C1E, CARD = 0xFF2C2C2E, SEP = 0xFF3A3A3C,
            LABEL = 0xFFFFFFFF, SECONDARY = 0xFFA1A1A6, TERTIARY = 0xFF8E8E93,
            ACCENT = 0xFFF6C200, GREEN = 0xFF34C759, CHEVRON = 0xFF8E8E93,
            SOON = 0xFFAEAEB2, SOON_BG = 0xFF3A3A3C;
    private static final String[] TABS = {"Camera", "Tools", "Audio"};

    private final Settings st;
    private final Listener listener;
    private final float dp;
    private final View scrim;
    private final SheetPanel panel;
    private final LinearLayout body;
    private final ScrollView scroll;
    private final Segmented tabs;
    private final Spring slide = new Spring(0.42, 0.88, 1);   // 0 open .. 1 closed
    private boolean animating, open;
    private long lastNs;
    private DeviceSetup caps;
    private boolean recording;
    private final Typeface semibold, medium, regular;

    /** 0 Camera, 1 Tools, 2 Audio. */
    private int tab;
    /** Key of the choice row whose options are open, or null. */
    private String expanded;

    SettingsSheet(Context c, Settings st, Listener l) {
        super(c);
        this.st = st;
        this.listener = l;
        dp = c.getResources().getDisplayMetrics().density;
        semibold = Typeface.create(Typeface.DEFAULT, 600, false);
        medium = Typeface.create(Typeface.DEFAULT, 500, false);
        regular = Typeface.create(Typeface.DEFAULT, 400, false);

        scrim = new View(c);
        scrim.setBackgroundColor(0xFF000000);
        scrim.setAlpha(0);
        scrim.setOnClickListener(v -> close());
        addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        panel = new SheetPanel(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(BG);
        bg.setCornerRadius(22 * dp);
        panel.setBackground(bg);
        panel.setClipToOutline(true);
        panel.setElevation(28 * dp);
        panel.setClickable(true);   // touches on the panel do not reach the scrim

        // header: title + Done, then the three tabs
        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(0, 0, 0, i(6));

        LinearLayout titleRow = new LinearLayout(c);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setPadding(i(20), i(8), i(10), 0);
        TextView title = text("Settings", 20, LABEL, semibold);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView done = text("Done", 16, ACCENT, semibold);
        done.setPadding(i(14), i(6), i(14), i(6));
        done.setBackground(ripple());
        done.setOnClickListener(v -> close());
        titleRow.addView(done);
        header.addView(titleRow);

        tabs = new Segmented(c, TABS, null, 0, true, 13f, 0, this::selectTab);
        LinearLayout.LayoutParams tabsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, i(40));
        tabsLp.leftMargin = i(16);
        tabsLp.rightMargin = i(16);
        tabsLp.topMargin = i(6);
        header.addView(tabs, tabsLp);
        panel.addView(header);

        scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setClipToPadding(false);
        body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(i(16), 0, i(16), i(28));
        scroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        addView(panel);
        setVisibility(GONE);
        rebuild(true);
    }

    void setCapabilities(DeviceSetup s) {
        caps = s;
        rebuild(false);
    }

    void setRecording(boolean r) {
        recording = r;
        rebuild(false);
    }

    boolean isOpen() {
        return open;
    }

    // ------------------------------------------------------------------ open / close

    void open(int insetRight) {
        tab = 0;
        expanded = null;
        tabs.setSelected(0, false);
        rebuild(true);

        open = true;
        layoutPanel(insetRight);
        panel.setTranslationY(panel.maxH + i(40));
        setVisibility(VISIBLE);
        slide.to(0);
        kick();
        scroll.post(() -> scroll.scrollTo(0, 0));
    }

    /** Recompute the sheet after a rotation or inset change. One stable height, all tabs. */
    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (open) {
            panel.setTranslationY(0);
            layoutPanel(lastInsetRight);
        }
    }

    private int lastInsetRight;

    private void layoutPanel(int insetRight) {
        lastInsetRight = insetRight;
        // Use the display's current metrics, not this view's last measured bounds. Settings is
        // GONE until opened; after a rotation it can still carry the previous orientation's
        // height, which would place the sheet above the screen.
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        int l = 0, r = insetRight, t = 0, b = 0;
        WindowInsets wi = getRootWindowInsets();
        if (wi != null) {
            Insets in = wi.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            l = in.left;
            r = in.right;
            t = in.top;
            b = in.bottom;
        }

        int availW = Math.max(i(260), w - l - r);
        int freeH = h - t - b - i(16);
        boolean landscape = w > h;
        int pw;
        if (landscape) {
            // A deliberate side sheet instead of a narrow full-height column.
            pw = Math.max(i(280), Math.min(i(440), availW - i(24)));
        } else {
            pw = Math.min(i(600), availW - i(24));
        }
        // The content scrolls inside this box. Fixing the height keeps the tab row still
        // and guarantees that the bottom edge stays on screen in landscape.
        panel.maxH = Math.max(i(220), Math.min(freeH, Math.round(h * 0.88f)));
        LayoutParams lp = new LayoutParams(pw, panel.maxH,
                landscape ? (Gravity.BOTTOM | Gravity.END) : (Gravity.BOTTOM | Gravity.START));
        if (landscape) lp.rightMargin = r + i(12);
        else lp.leftMargin = l + Math.max(0, (availW - pw) / 2);
        lp.bottomMargin = b + i(8);
        panel.setLayoutParams(lp);
    }

    void close() {
        if (!open) return;
        open = false;
        slide.to(1);
        kick();
        listener.onClosed();
    }

    private void kick() {
        if (!animating) {
            animating = true;
            lastNs = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    @Override
    public void doFrame(long t) {
        double dt = lastNs == 0 ? 1 / 60.0 : (t - lastNs) / 1e9;
        lastNs = t;
        boolean moving = slide.step(dt);
        float s = slide.f();
        float travel = (panel.isLayoutRequested() || panel.getHeight() <= 0)
                ? panel.maxH + i(40) : panel.getHeight() + i(40);
        panel.setTranslationY(s * travel);
        scrim.setAlpha(0.35f * (1 - s));
        if (moving) {
            Choreographer.getInstance().postFrameCallback(this);
        } else {
            animating = false;
            if (!open) setVisibility(GONE);
        }
    }

    private void selectTab(int idx) {
        if (idx == tab) return;
        tab = idx;
        expanded = null;
        rebuild(true);
    }

    // ------------------------------------------------------------------ content

    private void rebuild(boolean resetScroll) {
        int keep = resetScroll ? 0 : scroll.getScrollY();
        body.removeAllViews();
        switch (tab) {
            case 1:
                buildTools();
                break;
            case 2:
                buildAudio();
                break;
            default:
                buildCamera();
                break;
        }
        if (resetScroll) {
            scroll.scrollTo(0, 0);
        } else {
            scroll.post(() -> scroll.scrollTo(0, keep));
        }
    }

    private void buildCamera() {
        section("FORMAT");
        LinearLayout fmt = group();
        // The preview is a portrait affordance. In a short landscape side sheet it would take
        // a quarter of the height and push the actual format rows below the fold.
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT) {
            fmt.addView(new FormatPreview(getContext()),
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, i(84)));
        }

        String[] resSubs = new String[Settings.RES_NAMES.length];
        for (int k = 0; k < resSubs.length; k++) {
            int[] sz = Settings.size(k, st.aspect);
            resSubs[k] = sz[0] + " × " + sz[1];
        }
        choiceRow(fmt, "res", "Resolution", resSubs[st.res], Settings.RES_NAMES, resSubs,
                caps != null ? caps.resOk : null, st.res, !recording,
                v -> { st.res = v; changed("res"); });

        String[] fpsNames = new String[Settings.FPS.length];
        for (int k = 0; k < fpsNames.length; k++) fpsNames[k] = Settings.FPS[k] + " fps";
        choiceRow(fmt, "fps", "Frame rate", null, fpsNames, null,
                caps != null ? caps.fpsOk : null, st.fps, !recording,
                v -> { st.fps = v; changed("fps"); });

        choiceRow(fmt, "aspect", "Aspect ratio", null, Settings.ASPECT_NAMES, null,
                caps != null ? caps.aspectOk : null, st.aspect, !recording,
                v -> { st.aspect = v; changed("aspect"); });

        boolean[] codecOk = caps == null ? null
                : new boolean[]{caps.hasHevc10 || caps.hasAvc, caps.hasHevc10, caps.hasAvc};
        choiceRow(fmt, "codec", "Codec", "Auto prefers HEVC 10-bit when supported",
                Settings.CODEC_NAMES, null, codecOk, st.codec, !recording,
                v -> { st.codec = v; changed("codec"); });

        choiceRow(fmt, "bitrate", "Bitrate", null, Settings.BITRATE_NAMES, null, null,
                st.bitrate, !recording, v -> { st.bitrate = v; changed("bitrate"); });

        formatFootnote();

        section("COLOR");
        LinearLayout color = group();
        switchRow(color, "Log recording", "Flat, gradeable profile", st.log, !recording,
                v -> { st.log = v; changed("look"); });
        if (st.log) {
            String[] profileNames = new String[ColorSpaces.LOG_PROFILES.length];
            String[] profileSubs = new String[profileNames.length];
            for (int k = 0; k < profileNames.length; k++) {
                ColorSpaces.Profile pr = ColorSpaces.LOG_PROFILES[k];
                profileNames[k] = pr.name;
                profileSubs[k] = ColorSpaces.GAMUTS[pr.gamut].name;
            }
            choiceRow(color, "logProfile", "Profile", null, profileNames, profileSubs, null,
                    st.logProfile, !recording,
                    v -> { st.logProfile = v; changed("look"); });

            String[] gamutNames = new String[ColorSpaces.GAMUTS.length + 1];
            String[] gamutSubs = new String[gamutNames.length];
            gamutNames[0] = "Matching profile";
            gamutSubs[0] = ColorSpaces.GAMUTS[st.profile().gamut].name;
            for (int k = 0; k < ColorSpaces.GAMUTS.length; k++) {
                gamutNames[k + 1] = ColorSpaces.GAMUTS[k].name;
            }
            String gamutValue = st.gamut < 0 ? "Automatic" : ColorSpaces.GAMUTS[st.gamut].name;
            String gamutSub = st.gamut < 0 ? gamutSubs[0] : "Overrides the log profile";
            choiceRow(color, "gamut", "Gamut", gamutSub, gamutValue, gamutNames, gamutSubs, null,
                    st.gamut + 1, !recording,
                    v -> { st.gamut = v - 1; changed("look"); });

            switchRow(color, "Show log as Rec.709", "Live preview only; the file stays log",
                    st.monitor709, true, v -> { st.monitor709 = v; changed("monitor709"); });
        }

        section("EXPOSURE");
        LinearLayout exp = group();
        switchRow(exp, "Manual exposure", "Set ISO and shutter yourself", st.manualExposure,
                true, v -> { st.manualExposure = v; changed("manual"); });
        if (st.manualExposure) {
            choiceRow(exp, "iso", "ISO", null, Settings.MANUAL_ISO_NAMES, null, null,
                    st.manualIso, true, v -> { st.manualIso = v; changed("manual"); });
            choiceRow(exp, "shutter", "Shutter", null, Settings.MANUAL_SHUTTER_NAMES, null, null,
                    st.manualShutter, true, v -> { st.manualShutter = v; changed("manual"); });
        }
        choiceRow(exp, "wb", "White balance", null, Settings.WB_NAMES, null, null, st.wb, true,
                v -> { st.wb = v; changed("manual"); });
        choiceRow(exp, "focus", "Focus", null, Settings.FOCUS_NAMES, null, null, st.manualFocus,
                true, v -> { st.manualFocus = v; changed("manual"); });

        section("IMAGE");
        LinearLayout image = group();
        switchRow(image, "Dynamic tone mapping", "Local contrast in shadows and highlights",
                st.tone, true, v -> { st.tone = v; changed("tone"); });
        switchRow(image, "Noise reduction", "Temporal and colour, keeps natural grain", st.nr,
                true, v -> { st.nr = v; changed("nr"); });
        if (st.nr) {
            choiceRow(image, "denoise", "Denoise", null, Settings.DENOISE_NAMES, null, null,
                    st.denoise, true, v -> { st.denoise = v; changed("denoise"); });
            choiceRow(image, "grain", "Grain", null, Settings.GRAIN_NAMES, null, null,
                    st.grain, true, v -> { st.grain = v; changed("grain"); });
        }

        section("STABILIZATION");
        LinearLayout motion = group();
        switchRow(motion, "Stabilization", "Gyro and rolling-shutter correction · crops 1.2×",
                st.eis, !recording, v -> { st.eis = v; changed("eis"); });
        switchRow(motion, "180° shutter", "Cinematic motion blur when steady", st.filmShutter,
                true, v -> { st.filmShutter = v; changed("film"); });
        choiceRow(motion, "flicker", "Anti-flicker", null, Settings.FLICKER_NAMES, null, null,
                st.flicker, true, v -> { st.flicker = v; changed("flicker"); });

        section("FRAMING");
        LinearLayout framing = group();
        soonRow(framing, "Mirror front camera", "Flip the preview when using the front lens");

        endSpace();
    }

    private void buildTools() {
        section("GUIDES");
        LinearLayout guides = group();
        switchRow(guides, "Grid", "Rule-of-thirds overlay", st.grid, true,
                v -> { st.grid = v; changed("grid"); });
        soonRow(guides, "Aspect guides", "Safe-area marks for social and widescreen crops");

        section("MONITORING");
        LinearLayout monitor = group();
        switchRow(monitor, "Histogram", "Live luminance graph", st.histogram, true,
                v -> { st.histogram = v; changed("histogram"); });
        switchRow(monitor, "Overexposure (zebra)", "Stripes on highlights above the clipping point",
                st.zebra, true, v -> { st.zebra = v; changed("zebra"); });
        switchRow(monitor, "Clipping (red)", "Solid red on pixels that hit the top end",
                st.clipping, true, v -> { st.clipping = v; changed("clipping"); });
        switchRow(monitor, "Focus peaking", "Highlights the sharpest edges in the viewfinder",
                st.peaking, true, v -> { st.peaking = v; changed("peaking"); });
        if (st.peaking) {
            choiceRow(monitor, "peakingStyle", "Peaking style", "Colour of the edge overlay",
                    Settings.PEAKING_STYLE_NAMES, null, null, st.peakingStyle, true,
                    v -> { st.peakingStyle = v; changed("peakingStyle"); });
            choiceRow(monitor, "peakingSensitivity", "Peaking sensitivity",
                    "How much detail qualifies as an edge", Settings.PEAKING_SENSITIVITY_NAMES,
                    null, null, st.peakingSensitivity, true,
                    v -> { st.peakingSensitivity = v; changed("peakingSensitivity"); });
        }

        section("SIDE BUTTONS");
        LinearLayout sides = group();
        switchRow(sides, "Focus lock", "Tap-to-lock tile", (st.sideButtons & Settings.SIDE_LOCK) != 0,
                true, v -> { setSideButton(Settings.SIDE_LOCK, v); });
        switchRow(sides, "Stabilization", "Fast on/off tile",
                (st.sideButtons & Settings.SIDE_STAB) != 0, true,
                v -> { setSideButton(Settings.SIDE_STAB, v); });
        switchRow(sides, "Noise reduction", "Fast on/off tile",
                (st.sideButtons & Settings.SIDE_NR) != 0, true,
                v -> { setSideButton(Settings.SIDE_NR, v); });
        switchRow(sides, "Peaking", "Fast on/off tile",
                (st.sideButtons & Settings.SIDE_PEAK) != 0, true,
                v -> { setSideButton(Settings.SIDE_PEAK, v); });
        switchRow(sides, "Tone mapping", "Fast on/off tile",
                (st.sideButtons & Settings.SIDE_TONE) != 0, true,
                v -> { setSideButton(Settings.SIDE_TONE, v); });
        footnote("Keep the side column for controls you change while shooting. Hidden tiles stay "
                + "available in this sheet; at least one tile is always shown.");

        section("POWER");
        LinearLayout power = group();
        switchRow(power, "Record with screen off",
                "Keep recording when the display sleeps or you leave the app",
                st.screenOffRecord, true,
                v -> { st.screenOffRecord = v; changed("screenOffRecord"); });
        switchRow(power, "Battery saver",
                "Fewer preview frames and no RAW preview; recording starts a little slower",
                st.batterySaver, true, v -> { st.batterySaver = v; changed("batterySaver"); });

        if (caps != null) {
            section("THIS PHONE");
            LinearLayout device = group();
            int[] sz = st.size();
            infoRow(device, "Recording " + caps.outW + " × " + caps.outH + " at " + caps.fps + " fps"
                    + ((caps.outW != sz[0] || caps.outH != sz[1])
                    ? "  ·  closest to " + sz[0] + " × " + sz[1] : ""));
            infoRow(device, "Sensor " + caps.rawSize.getWidth() + " × " + caps.rawSize.getHeight()
                    + " " + DeviceSetup.fmtName(caps.rawFormat)
                    + "  ·  " + (caps.tenBit ? "HEVC 10-bit" : "H.264 8-bit")
                    + "  ·  " + Math.round(caps.bitrate / 1e6) + " Mbps");
        }

        buildSupport();
        endSpace();
    }

    private void buildAudio() {
        section("INPUT");
        LinearLayout input = group();
        choiceRow(input, "audioSource", "Audio source", "Mic used for the next recording",
                Settings.AUDIO_SOURCE_NAMES, null, null,
                Settings.audioSourceIndex(st.audioSource), !recording,
                v -> { st.setAudioSourceIndex(v); changed("audioSource"); });
        choiceRow(input, "audioChannels", "Channels", "Stereo keeps both microphones separate",
                Settings.AUDIO_CHANNEL_NAMES, null, null, st.audioChannels, !recording,
                v -> { st.audioChannels = v; changed("audioChannels"); });
        infoRow(input, st.audioChannels == 1
                ? "48 kHz  ·  mono  ·  AAC-LC 128 kbps"
                : "48 kHz  ·  stereo  ·  AAC-LC 256 kbps");

        section("MONITORING");
        LinearLayout monitor = group();
        switchRow(monitor, "Audio meter", "Show input level while recording", st.audioMeter, true,
                v -> { st.audioMeter = v; changed("audioMeter"); });
        soonRow(monitor, "Headphone monitoring", "Hear the recorded signal through wired headphones");

        footnote("Auto lets Android choose the microphone. Wired, USB and Bluetooth inputs fall "
                + "back to the built-in mic when they are unavailable."
                + (recording ? " Stop recording to change the source." : ""));
        endSpace();
    }

    private void buildSupport() {
        section("SUPPORT");
        LinearLayout support = group();
        actionRow(support, "Copy Diagnostic Log", () -> listener.onDiagnostics(false));
        actionRow(support, "Share Diagnostic Log", () -> listener.onDiagnostics(true));
        footnote("Only diagnostics: phone and Android version, camera and encoder setup, these "
                + "settings, heat and battery state, and the app's own logs. It never contains "
                + "videos, photos, location, accounts or file names.");
    }

    /** Live framing diagram: the selected sensor aspect inside the settings card. */
    private final class FormatPreview extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        FormatPreview(Context c) { super(c); }

        @Override protected void onDraw(Canvas c) {
            int[] sz = st.size();
            float ar = (float) sz[0] / Math.max(1, sz[1]);
            boolean narrow = ar < 1.3f;
            float availW = getWidth() - i(32);
            float availH = getHeight() - i(16) - (narrow ? i(24) : 0);
            float fw = availW, fh = fw / ar;
            if (fh > availH) { fh = availH; fw = fh * ar; }
            float cx = getWidth() / 2f, cy = getHeight() / 2f - (narrow ? i(8) : 0);
            r.set(cx - fw / 2, cy - fh / 2, cx + fw / 2, cy + fh / 2);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF161618);
            c.drawRoundRect(r, i(6), i(6), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1, i(1)));
            p.setColor(ACCENT);
            c.drawRoundRect(r, i(6), i(6), p);
            String label = Settings.ASPECT_NAMES[st.aspect] + "  ·  " + sz[0] + " × " + sz[1];
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xCCFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(i(narrow ? 10 : 11));
            while (p.measureText(label) > fw - i(10) && p.getTextSize() > i(7)) {
                p.setTextSize(p.getTextSize() - i(0.5f));
            }
            float ty = narrow ? Math.min(getHeight() - i(4), r.bottom + i(15)) : cy + i(4);
            c.drawText(label, cx, ty, p);
        }
    }

    private void formatFootnote() {
        int[] sz = caps != null ? new int[]{caps.outW, caps.outH} : st.size();
        int fps = caps != null ? caps.fps : st.fpsValue();
        String codec;
        if (st.codec == 2) {
            codec = "  ·  H.264 8-bit";
        } else if (st.codec == 1) {
            codec = "  ·  HEVC 10-bit";
        } else {
            codec = caps == null ? "" : (caps.tenBit ? "  ·  HEVC 10-bit" : "  ·  H.264 8-bit");
        }
        footnote((recording ? "Stop recording to change the format. " : "Format changes restart the camera. ")
                + "Output " + sz[0] + " × " + sz[1] + " at " + fps + " fps" + codec + ".");
    }

    private void setSideButton(int flag, boolean on) {
        int next = on ? (st.sideButtons | flag) : (st.sideButtons & ~flag);
        if (next == 0) next = flag;   // never empty: the lock tile is also the focus reset
        st.sideButtons = next;
        changed("sideButtons");
    }

    private void changed(String key) {
        expanded = null;
        st.save();
        listener.onChanged(key);
        post(() -> rebuild(false));   // rows that depend on others (log, grain) appear / hide
    }

    // ------------------------------------------------------------------ row builders

    private int i(float v) {
        return Math.round(v * dp);
    }

    private TextView text(String s, float sp, int color, Typeface tf) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(tf);
        return t;
    }

    private RippleDrawable ripple() {
        return new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, null);
    }

    private void section(String name) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(i(16), i(13), i(8), i(5));
        row.addView(new Glyph(getContext(), name),
                new LinearLayout.LayoutParams(i(19), i(19)));
        TextView t = text(name.toUpperCase(Locale.US), 11.5f, SECONDARY, medium);
        t.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = i(7);
        row.addView(t, tlp);
        body.addView(row);
    }

    /** Small line glyph for a settings section; keeps the long sheet scannable. */
    private final class Glyph extends View {
        private final String name;
        private final Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);

        Glyph(Context c, String name) { super(c); this.name = name; }

        @Override protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            float x = getWidth() / 2f, y = getHeight() / 2f;
            gp.setStyle(Paint.Style.STROKE);
            gp.setStrokeWidth(Math.max(1, i(1.35f)));
            gp.setStrokeCap(Paint.Cap.ROUND);
            gp.setColor(SECONDARY);
            if (name.equalsIgnoreCase("FORMAT") || name.equalsIgnoreCase("FRAMING")) {
                float w = s * 0.82f, h = s * 0.62f;
                c.drawRoundRect(new RectF(x - w / 2, y - h / 2, x + w / 2, y + h / 2),
                        i(2), i(2), gp);
                if (name.equalsIgnoreCase("FRAMING")) {
                    c.drawLine(x - w / 6, y - h / 2, x - w / 6, y + h / 2, gp);
                    c.drawLine(x + w / 6, y - h / 2, x + w / 6, y + h / 2, gp);
                }
            } else if (name.equalsIgnoreCase("COLOR")) {
                c.drawCircle(x, y, s * 0.34f, gp);
                c.drawLine(x, y - s * 0.34f, x, y + s * 0.34f, gp);
            } else if (name.equalsIgnoreCase("EXPOSURE")) {
                Icons.stroke(gp, s * 0.72f, SECONDARY);
                Icons.sun(c, gp, x, y, s * 0.7f);
            } else if (name.equalsIgnoreCase("IMAGE")) {
                for (int k = -1; k <= 1; k++) {
                    float yy = y + k * s * 0.28f;
                    c.drawLine(x - s * 0.38f, yy, x + s * 0.38f, yy, gp);
                    c.drawCircle(x + k * s * 0.16f, yy, i(2.1f), gp);
                }
            } else if (name.equalsIgnoreCase("STABILIZATION")) {
                Icons.gyroscope(c, gp, x, y, s * 0.72f, true);
            } else if (name.equalsIgnoreCase("GUIDES") || name.equalsIgnoreCase("MONITORING")) {
                c.drawRoundRect(new RectF(x - s * 0.38f, y - s * 0.38f,
                        x + s * 0.38f, y + s * 0.38f), i(2), i(2), gp);
                if (name.equalsIgnoreCase("GUIDES")) {
                    c.drawLine(x, y - s * 0.38f, x, y + s * 0.38f, gp);
                    c.drawLine(x - s * 0.38f, y, x + s * 0.38f, y, gp);
                } else {
                    c.drawLine(x - s * 0.26f, y + s * 0.18f, x - s * 0.12f, y - s * 0.12f, gp);
                    c.drawLine(x - s * 0.12f, y - s * 0.12f, x + s * 0.02f, y + s * 0.05f, gp);
                    c.drawLine(x + s * 0.02f, y + s * 0.05f, x + s * 0.18f, y - s * 0.22f, gp);
                }
            } else if (name.equalsIgnoreCase("SIDE BUTTONS")) {
                for (int j = 0; j < 2; j++) for (int k = 0; k < 2; k++) {
                    float cx = x + (k - 0.5f) * s * 0.45f;
                    float cy = y + (j - 0.5f) * s * 0.45f;
                    c.drawRoundRect(new RectF(cx - s * 0.13f, cy - s * 0.13f,
                            cx + s * 0.13f, cy + s * 0.13f), i(2), i(2), gp);
                }
            } else if (name.equalsIgnoreCase("POWER")) {
                Icons.battery(c, gp, x, y, s * 0.76f, 0.7f, false);
            } else if (name.equalsIgnoreCase("THIS PHONE")) {
                c.drawRoundRect(new RectF(x - s * 0.25f, y - s * 0.4f,
                        x + s * 0.25f, y + s * 0.4f), i(3), i(3), gp);
                c.drawLine(x - i(2), y + s * 0.3f, x + i(2), y + s * 0.3f, gp);
            } else if (name.equalsIgnoreCase("INPUT")) {
                c.drawRoundRect(new RectF(x - s * 0.16f, y - s * 0.38f,
                        x + s * 0.16f, y + s * 0.12f), s * 0.16f, s * 0.16f, gp);
                c.drawArc(new RectF(x - s * 0.3f, y - s * 0.08f,
                        x + s * 0.3f, y + s * 0.35f), 0, 180, false, gp);
                c.drawLine(x, y + s * 0.35f, x, y + s * 0.44f, gp);
            } else {
                c.drawCircle(x, y, s * 0.38f, gp);
                c.drawLine(x, y - s * 0.18f, x, y - s * 0.05f, gp);
                c.drawCircle(x, y + s * 0.16f, i(0.9f), gp);
            }
        }
    }

    private void footnote(String s) {
        TextView t = text(s, 12, TERTIARY, regular);
        t.setLineSpacing(i(2), 1f);
        t.setPadding(i(16), i(8), i(16), 0);
        body.addView(t);
    }

    private LinearLayout group() {
        LinearLayout g = new LinearLayout(getContext());
        g.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable d = new GradientDrawable();
        d.setColor(CARD);
        d.setCornerRadius(12 * dp);
        g.setBackground(d);
        g.setClipToOutline(true);
        body.addView(g);
        return g;
    }

    private void separator(LinearLayout g) {
        if (g.getChildCount() == 0) return;
        View v = new View(getContext());
        v.setBackgroundColor(SEP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, i(0.5f)));
        lp.leftMargin = i(16);
        g.addView(v, lp);
    }

    private void endSpace() {
        View end = new View(getContext());
        body.addView(end, new LinearLayout.LayoutParams(1, i(16)));
    }

    private interface IntChange { void on(int v); }

    private interface BoolChange { void on(boolean v); }

    private void switchRow(LinearLayout g, String label, String sub, boolean value,
                           boolean enabled, BoolChange ch) {
        separator(g);
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(i(16), i(9), i(16), i(9));
        row.setMinimumHeight(i(50));

        LinearLayout texts = new LinearLayout(getContext());
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(label, 15, LABEL, regular));
        if (sub != null) {
            TextView s = text(sub, 12, SECONDARY, regular);
            s.setLineSpacing(i(1), 1f);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        IosSwitch sw = new IosSwitch(getContext(), value, v -> ch.on(v));
        sw.setEnabled(enabled);
        sw.setA11yLabel(label + (sub == null ? "" : ". " + sub));
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(i(49), i(30));
        swLp.leftMargin = i(12);
        row.addView(sw, swLp);

        row.setAlpha(enabled ? 1f : 0.55f);
        if (enabled) {
            row.setBackground(ripple());
            row.setClickable(true);
            row.setOnClickListener(v -> sw.toggle());
        }
        g.addView(row);
    }

    private void choiceRow(LinearLayout g, String key, String label, String sub,
                           String[] opts, String[] subs, boolean[] ok, int sel,
                           boolean enabled, IntChange ch) {
        choiceRow(g, key, label, sub, opts[sel], opts, subs, ok, sel, enabled, ch);
    }

    private void choiceRow(LinearLayout g, String key, String label, String sub, String value,
                           String[] opts, String[] subs, boolean[] ok, int sel,
                           boolean enabled, IntChange ch) {
        boolean isOpen = enabled && key.equals(expanded);
        if (!enabled && key.equals(expanded)) expanded = null;
        separator(g);

        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(i(16), i(9), i(16), i(9));
        row.setMinimumHeight(i(50));

        LinearLayout texts = new LinearLayout(getContext());
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(label, 15, LABEL, regular));
        if (sub != null) {
            TextView s = text(sub, 12, SECONDARY, regular);
            s.setLineSpacing(i(1), 1f);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView val = text(value, 14, SECONDARY, regular);
        val.setSingleLine(true);
        val.setEllipsize(TextUtils.TruncateAt.END);
        val.setMaxWidth(i(150));
        LinearLayout.LayoutParams valLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        valLp.leftMargin = i(12);
        row.addView(val, valLp);

        Chevron chevron = new Chevron(getContext(), isOpen);
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(i(16), i(16));
        chLp.leftMargin = i(4);
        row.addView(chevron, chLp);

        row.setAlpha(enabled ? 1f : 0.55f);
        if (enabled) {
            row.setBackground(ripple());
            row.setClickable(true);
            row.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                expanded = isOpen ? null : key;
                rebuild(false);
            });
        }
        g.addView(row);

        if (isOpen) {
            for (int k = 0; k < opts.length; k++) {
                optionRow(g, opts, subs, ok, sel, k, ch);
            }
        }
    }

    private void optionRow(LinearLayout g, String[] opts, String[] subs, boolean[] ok,
                           int sel, int k, IntChange ch) {
        boolean available = ok == null || ok[k];
        boolean selected = k == sel;
        separator(g);

        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(i(16), i(8), i(16), i(8));
        row.setMinimumHeight(i(44));

        LinearLayout texts = new LinearLayout(getContext());
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(opts[k], 14.5f, available ? LABEL : TERTIARY, regular);
        texts.addView(t);
        if (subs != null && subs[k] != null) {
            TextView s = text(subs[k], 11.5f, SECONDARY, regular);
            s.setLineSpacing(i(1), 1f);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        Check check = new Check(getContext(), selected, available ? ACCENT : TERTIARY);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(i(19), i(19));
        cLp.leftMargin = i(10);
        row.addView(check, cLp);

        if (!available) {
            row.setAlpha(0.45f);
        } else {
            row.setBackground(ripple());
            row.setClickable(true);
            row.setOnClickListener(v -> {
                if (selected) {
                    expanded = null;
                    rebuild(false);
                    return;
                }
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                ch.on(k);
            });
        }
        g.addView(row);
    }

    private void soonRow(LinearLayout g, String label, String sub) {
        separator(g);
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(i(16), i(9), i(16), i(9));
        row.setMinimumHeight(i(50));

        LinearLayout texts = new LinearLayout(getContext());
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(label, 15, 0xFFC7C7CC, regular));
        if (sub != null) {
            TextView s = text(sub, 12, TERTIARY, regular);
            s.setLineSpacing(i(1), 1f);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView badge = text("SOON", 9.5f, SOON, semibold);
        badge.setLetterSpacing(0.08f);
        GradientDrawable bd = new GradientDrawable();
        bd.setColor(SOON_BG);
        bd.setCornerRadius(4 * dp);
        badge.setBackground(bd);
        badge.setPadding(i(7), i(2), i(7), i(3));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.leftMargin = i(12);
        row.addView(badge, bLp);

        g.addView(row);
    }

    private void actionRow(LinearLayout g, String label, Runnable r) {
        separator(g);
        TextView t = text(label, 15, ACCENT, regular);
        t.setPadding(i(16), i(12), i(16), i(12));
        t.setMinimumHeight(i(50));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setBackground(ripple());
        t.setClickable(true);
        t.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            r.run();
        });
        g.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void infoRow(LinearLayout g, String s) {
        separator(g);
        TextView t = text(s, 12.5f, SECONDARY, regular);
        t.setPadding(i(16), i(10), i(16), i(10));
        t.setLineSpacing(i(1), 1.05f);
        g.addView(t);
    }

    // ------------------------------------------------------------------ sheet panel

    /** The bottom sheet: as tall as its content, but never taller than the free space. */
    private static final class SheetPanel extends LinearLayout {
        int maxH = Integer.MAX_VALUE;

        SheetPanel(Context c) {
            super(c);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            if (MeasureSpec.getMode(heightSpec) == MeasureSpec.AT_MOST && maxH > 0) {
                int size = Math.min(MeasureSpec.getSize(heightSpec), maxH);
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(size, MeasureSpec.AT_MOST));
            } else {
                super.onMeasure(widthSpec, heightSpec);
            }
        }
    }

    // ------------------------------------------------------------------ controls

    /** iOS switch: green track, white thumb that springs across. */
    static final class IosSwitch extends View implements Choreographer.FrameCallback {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Spring pos;
        private final BoolChange ch;
        private boolean on, anim;
        private long last;
        private String a11yLabel = "Switch";

        IosSwitch(Context c, boolean on, BoolChange ch) {
            super(c);
            this.on = on;
            this.ch = ch;
            pos = new Spring(0.32, 0.72, on ? 1 : 0);
            setFocusable(true);
            setOnClickListener(v -> toggle());
            updateA11y();
        }

        void setA11yLabel(String label) {
            a11yLabel = label;
            updateA11y();
        }

        private void updateA11y() {
            setContentDescription(a11yLabel + (on ? ", on" : ", off"));
        }

        void toggle() {
            if (!isEnabled()) return;
            on = !on;
            pos.to(on ? 1 : 0);
            updateA11y();
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED);
            if (!anim) {
                anim = true;
                last = 0;
                Choreographer.getInstance().postFrameCallback(this);
            }
            ch.on(on);
        }

        @Override
        public void doFrame(long t) {
            double dt = last == 0 ? 1 / 60.0 : (t - last) / 1e9;
            last = t;
            boolean moving = pos.step(dt);
            invalidate();
            if (moving) Choreographer.getInstance().postFrameCallback(this); else anim = false;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), v = Math.max(0, Math.min(1, pos.f()));
            p.setColor(blend(0xFF39393D, GREEN, v));
            c.drawRoundRect(new RectF(0, 0, w, h), h / 2, h / 2, p);
            float inset = h * 0.07f, r = h / 2 - inset;
            float x = r + inset + (w - 2 * (r + inset)) * pos.f();
            p.setColor(0x33000000);
            c.drawCircle(x, h / 2 + h * 0.04f, r, p);
            p.setColor(0xFFFFFFFF);
            c.drawCircle(x, h / 2, r, p);
        }
    }

    /** iOS segmented control: a raised pill slides to the selected segment. Also the tab bar. */
    static final class Segmented extends View implements Choreographer.FrameCallback {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String[] opts;
        private final boolean[] ok;
        private final IntChange ch;
        private final boolean enabled;
        private final long delayMs;
        private int sel;
        private final Spring pos;
        private boolean anim;
        private long last;

        Segmented(Context c, String[] opts, boolean[] ok, int sel, boolean enabled, IntChange ch) {
            this(c, opts, ok, sel, enabled, 13f, 160, ch);
        }

        Segmented(Context c, String[] opts, boolean[] ok, int sel, boolean enabled,
                  float textSp, long delayMs, IntChange ch) {
            super(c);
            this.opts = opts;
            this.ok = ok;
            this.sel = sel;
            this.enabled = enabled;
            this.ch = ch;
            this.delayMs = delayMs;
            pos = new Spring(0.34, 0.8, sel);
            t.setTextAlign(Paint.Align.CENTER);
            t.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
            t.setTextSize(textSp * c.getResources().getDisplayMetrics().density);
            setFocusable(true);
            setClickable(true);
            updateA11y();
        }

        private void updateA11y() {
            StringBuilder sb = new StringBuilder("Options: ");
            for (int k = 0; k < opts.length; k++) {
                if (k > 0) sb.append(", ");
                sb.append(opts[k]);
            }
            sb.append(". Selected: ").append(opts[sel]);
            setContentDescription(sb);
        }

        @Override
        public boolean performClick() {
            if (!enabled || opts.length < 2) return false;
            for (int step = 1; step <= opts.length; step++) {
                int k = (sel + step) % opts.length;
                if (ok != null && !ok[k]) continue;
                setSelected(k, true);
                final int pick = k;
                if (delayMs > 0) postDelayed(() -> ch.on(pick), delayMs);
                else post(() -> ch.on(pick));
                sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED);
                return true;
            }
            return false;
        }

        void setSelected(int k, boolean animate) {
            if (k < 0 || k >= opts.length) return;
            if (sel == k) {
                if (!animate) {
                    pos.snap(k);
                    invalidate();
                }
                return;
            }
            sel = k;
            updateA11y();
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
            if (animate) {
                pos.to(k);
                if (!anim) {
                    anim = true;
                    last = 0;
                    Choreographer.getInstance().postFrameCallback(this);
                }
            } else {
                pos.snap(k);
                invalidate();
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!enabled) return false;
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                int k = (int) (e.getX() / (getWidth() / (float) opts.length));
                k = Math.max(0, Math.min(opts.length - 1, k));
                if (k != sel && (ok == null || ok[k])) {
                    sel = k;
                    updateA11y();
                    sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
                    pos.to(k);
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    if (!anim) {
                        anim = true;
                        last = 0;
                        Choreographer.getInstance().postFrameCallback(this);
                    }
                    final int pick = k;
                    if (delayMs > 0) postDelayed(() -> ch.on(pick), delayMs);
                    else post(() -> ch.on(pick));
                }
            }
            return true;
        }

        @Override
        public void doFrame(long tt) {
            double dt = last == 0 ? 1 / 60.0 : (tt - last) / 1e9;
            last = tt;
            boolean moving = pos.step(dt);
            invalidate();
            if (moving) Choreographer.getInstance().postFrameCallback(this); else anim = false;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
            p.setColor(0xFF2C2C2E);
            c.drawRoundRect(new RectF(0, 0, w, h), 9 * d, 9 * d, p);
            float sw = w / opts.length, x = pos.f() * sw;
            p.setColor(0xFF636366);
            c.drawRoundRect(new RectF(x + 2 * d, 2 * d, x + sw - 2 * d, h - 2 * d),
                    7 * d, 7 * d, p);
            for (int k = 0; k < opts.length; k++) {
                boolean avail = ok == null || ok[k];
                if (!avail) t.setColor(0x55FFFFFF);
                else t.setColor(k == sel ? 0xFFFFFFFF : 0xCCFFFFFF);
                c.drawText(opts[k], sw * k + sw / 2, h / 2 + 4.6f * d, t);
            }
        }
    }

    /** Check mark for list choices. */
    static final class Check extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean on;
        private final int color;

        Check(Context c, boolean on, int color) {
            super(c);
            this.on = on;
            this.color = color;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (!on) return;
            float s = getWidth();
            Icons.stroke(p, s * 1.2f, color);
            Icons.check(c, p, s / 2, s / 2, s);
        }
    }

    /** Small chevron that points right when closed and down when a choice list is open. */
    static final class Chevron extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean down;

        Chevron(Context c, boolean down) {
            super(c);
            this.down = down;
            float d = c.getResources().getDisplayMetrics().density;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.8f * d);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(CHEVRON);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (down) {
                c.drawLine(w * 0.28f, h * 0.38f, w * 0.5f, h * 0.63f, p);
                c.drawLine(w * 0.5f, h * 0.63f, w * 0.72f, h * 0.38f, p);
            } else {
                c.drawLine(w * 0.38f, h * 0.28f, w * 0.63f, h * 0.5f, p);
                c.drawLine(w * 0.63f, h * 0.5f, w * 0.38f, h * 0.72f, p);
            }
        }
    }

    static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return 0xFF000000 | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }
}
