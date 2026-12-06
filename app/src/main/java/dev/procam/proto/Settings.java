package dev.procam.proto;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.camera2.CaptureRequest;

/**
 * Everything the user can change, persisted. Options that need a new camera / encoder setup
 * (resolution, aspect, frame rate, bitrate, codec) take effect through a pipeline restart;
 * the rest apply live.
 *
 * <p>Manual exposure / white balance / focus used to be preset indices only. Schema 3 stores
 * continuous values (ISO, shutter nanoseconds, Kelvin, tint, focus dioptres) while keeping the
 * old index fields for the legacy settings rows. {@link #syncLegacyControls()} maps an index
 * changed by an old row to its continuous value, so both paths keep working during migration.
 */
final class Settings {
    static final int SCHEMA = 4;
    /** Fallback manual ranges when a device does not report its own. */
    static final int ISO_MIN = 25, ISO_MAX = 51200;

    static final String[] RES_NAMES = {"4K", "2.7K", "1080p", "720p"};
    static final int[] RES_W = {3840, 2704, 1920, 1280};   // 16:9 width
    static final int[] RES_H = {2160, 1520, 1080, 720};
    static final String[] ASPECT_NAMES = {"16:9", "17:9", "2:1", "2.39:1", "4:3", "1:1"};
    // 60 fps is offered only when DeviceSetup verifies the sensor and a 1080p-class encoder.
    static final int[] FPS = {24, 25, 30, 60};
    static final String[] BITRATE_NAMES = {"Light", "Standard", "High"};
    static final double[] BITS_PER_PIXEL = {0.25, 0.5, 0.75};   // per frame; Standard = 100 Mbps at 4K24
    static final String[] CODEC_NAMES = {"Auto", "HEVC 10-bit", "H.264 8-bit"};
    static final String[] GRAIN_NAMES = {"Natural", "Fine", "Clean"};
    static final float[] GRAIN = {0.35f, 0.2f, 0.08f};
    static final String[] DENOISE_NAMES = {"Light", "Balanced", "Strong"};
    static final String[] FLICKER_NAMES = {"50 Hz", "60 Hz"};
    static final String[] MANUAL_ISO_NAMES = {"100", "200", "400", "800", "1600", "3200"};
    static final int[] MANUAL_ISO = {100, 200, 400, 800, 1600, 3200};
    static final String[] MANUAL_SHUTTER_NAMES = {"1/24", "1/30", "1/48", "1/60", "1/120", "1/250", "1/500"};
    static final long[] MANUAL_SHUTTER_NS = {41_666_667L, 33_333_333L, 20_833_333L, 16_666_667L,
            8_333_333L, 4_000_000L, 2_000_000L};
    static final String[] WB_NAMES = {"Auto", "Daylight", "Cloudy", "Shade", "Tungsten", "Fluorescent"};
    static final int[] WB_MODES = {CaptureRequest.CONTROL_AWB_MODE_AUTO,
            CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT, CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,
            CaptureRequest.CONTROL_AWB_MODE_SHADE, CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT,
            CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT};
    /** Nominal Kelvin shown/used for each legacy AWB preset (0 = Auto). */
    static final int[] WB_PRESET_KELVIN = {5600, 5600, 6000, 7000, 3200, 4000};
    static final String[] FOCUS_NAMES = {"Auto", "∞", "2 m", "1 m", "0.5 m"};
    static final float[] FOCUS_DIOPTERS = {-1f, 0f, 0.5f, 1f, 2f};
    /** Video audio input, in the order the settings sheet can show it. */
    static final String[] AUDIO_SOURCE_NAMES = {"Auto", "Built-in", "Wired", "USB", "Bluetooth"};
    static final String[] AUDIO_SOURCE_IDS = {"auto", "builtin", "wired", "usb", "bluetooth"};
    static final String[] AUDIO_GAIN_NAMES = {"-12 dB", "-6 dB", "0 dB", "+6 dB", "+12 dB"};
    static final float[] AUDIO_GAIN_DB = {-12f, -6f, 0f, 6f, 12f};
    static final String[] AUDIO_CHANNEL_NAMES = {"Stereo", "Mono"};
    static final String[] PEAKING_STYLE_NAMES = {"Classic", "Neon", "Ember"};
    static final String[] PEAKING_SENSITIVITY_NAMES = {"Low", "Balanced", "High"};
    /** Side-tile bit mask, matching CameraUi's T_LOCK..T_PEAK order. */
    static final int SIDE_LOCK = 1, SIDE_STAB = 2, SIDE_NR = 4, SIDE_PEAK = 8, SIDE_TONE = 16;
    static final int SIDE_ALL = SIDE_LOCK | SIDE_STAB | SIDE_NR | SIDE_PEAK | SIDE_TONE;

    // restart-level
    int res, aspect, fps, bitrate = 1, codec;
    // live
    boolean log, nr = true, eis = true, tone = true, filmShutter = true, live, monitor709 = true, grid,
            histogram = true, audioMeter = true;
    // power
    boolean screenOffRecord = true;   // keep recording when the display turns off / app is backgrounded
    boolean batterySaver;             // fewer preview frames, no RAW stream behind the viewfinder
    // manual exposure / color (continuous values are the source of truth; indices are legacy)
    boolean manualExposure;
    int isoValue = 400;
    long shutterNs = 20_833_333L;
    /** Shutter angle at the current fps; ns is the source of truth, this mirrors it for the UI. */
    float shutterAngle = 180f;
    /** True when the user last chose an angle: changing fps keeps that angle. */
    boolean shutterAngleMode;
    boolean shutterAngleView = true;
    boolean manualWb;
    int wbKelvin = 5600, wbTint;
    boolean manualFocusOn;
    float focusDiopters;
    boolean manualIsoOn = true, manualShutterOn = true;
    boolean peaking, zebra, clipping;
    int zebraIre = 95, clipIre = 100;
    // legacy index fields, kept for SettingsSheet compatibility and migration
    int manualIso = 2, manualShutter = 3, wb = 0, manualFocus = 0;
    int logProfile, gamut = -1, grain, flicker, denoise = 1;
    String camera = "";   // lens (camera id); "" = automatic (the main back camera)
    float zoom = 1f;      // CONTROL_ZOOM_RATIO, 1 = main lens
    /** capture path for the audio track: one of {@link #AUDIO_SOURCE_IDS}. */
    String audioSource = "auto";
    /** Input gain in {@link #AUDIO_GAIN_DB}, applied before the encoder's soft limiter. */
    int audioGain = 2;
    /** 0 = stereo track, 1 = mono track. */
    int audioChannels;
    /** Focus peaking look: 0 Classic, 1 Neon, 2 Ember. */
    int peakingStyle;
    /** Focus peaking sensitivity: 0 Low, 1 Balanced, 2 High. */
    int peakingSensitivity = 1;
    /** Visible left-hand side tiles, bit mask of SIDE_*. */
    int sideButtons = SIDE_ALL;

    private final SharedPreferences prefs;
    // snapshots so an index written by an old row can be noticed without confusing our own writes
    private int seenIso, seenShutter, seenWb, seenFocus;

    Settings(Context c) {
        prefs = c.getSharedPreferences("procam", Context.MODE_PRIVATE);
        int schema = prefs.getInt("schema", 1);
        res = clamp(prefs.getInt("res", 0), RES_NAMES.length);
        aspect = clamp(prefs.getInt("aspect", 0), ASPECT_NAMES.length);
        fps = clamp(prefs.getInt("fps", 0), FPS.length);
        bitrate = clamp(prefs.getInt("bitrate", 1), BITRATE_NAMES.length);
        codec = clamp(prefs.getInt("codec", 0), CODEC_NAMES.length);
        log = prefs.getBoolean("log", false);
        nr = prefs.getBoolean("nr", true);
        eis = prefs.getBoolean("eis", true);
        tone = prefs.getBoolean("tone", true);
        filmShutter = prefs.getBoolean("film", true);
        live = false;   // the old RAW "live view" experiment; the standard ISP viewfinder is always used
        monitor709 = prefs.getBoolean("monitor709", true);
        grid = prefs.getBoolean("grid", false);
        histogram = prefs.getBoolean("histogram", true);
        audioMeter = prefs.getBoolean("audioMeter", true);
        screenOffRecord = prefs.getBoolean("screenOffRecord", true);
        batterySaver = prefs.getBoolean("batterySaver", false);
        manualExposure = prefs.getBoolean("manualExposure", false);
        manualIso = clamp(prefs.getInt("manualIso", 2), MANUAL_ISO.length);
        manualShutter = clamp(prefs.getInt("manualShutter", 3), MANUAL_SHUTTER_NS.length);
        wb = clamp(prefs.getInt("wb", 0), WB_NAMES.length);
        manualFocus = clamp(prefs.getInt("manualFocus", 0), FOCUS_NAMES.length);
        logProfile = clamp(prefs.getInt("logProfile", 0), ColorSpaces.LOG_PROFILES.length);
        gamut = Math.max(-1, Math.min(ColorSpaces.GAMUTS.length - 1, prefs.getInt("gamut", -1)));
        grain = clamp(prefs.getInt("grain", 0), GRAIN.length);
        denoise = clamp(prefs.getInt("denoise", 1), DENOISE_NAMES.length);
        flicker = clamp(prefs.getInt("flicker", defaultFlicker()), FLICKER_NAMES.length);
        camera = prefs.getString("camera", "");
        zoom = prefs.getFloat("zoom", 1f);
        audioSource = normalizeAudioSource(prefs.getString("audioSource", "auto"));
        audioGain = clamp(prefs.getInt("audioGain", 2), AUDIO_GAIN_NAMES.length);
        audioChannels = clamp(prefs.getInt("audioChannels", 0), AUDIO_CHANNEL_NAMES.length);
        peakingStyle = clamp(prefs.getInt("peakingStyle", 0), PEAKING_STYLE_NAMES.length);
        peakingSensitivity = clamp(prefs.getInt("peakingSensitivity", 1),
                PEAKING_SENSITIVITY_NAMES.length);
        sideButtons = prefs.getInt("sideButtons", SIDE_ALL) & SIDE_ALL;
        if (sideButtons == 0 || schema < 4) sideButtons = SIDE_ALL;

        // Continuous manual values, migrated from the old preset indices exactly once.
        isoValue = prefs.getInt("isoValue", MANUAL_ISO[manualIso]);
        shutterNs = prefs.getLong("shutterNs", MANUAL_SHUTTER_NS[manualShutter]);
        shutterAngle = Math.max(0.5f, Math.min(360f,
                prefs.getFloat("shutterAngle", shutterAngle(fpsValue()))));
        shutterAngleMode = prefs.getBoolean("shutterAngleMode", false);
        shutterAngleView = prefs.getBoolean("shutterAngleView", true);
        manualWb = prefs.getBoolean("manualWb", prefs.getBoolean("manualWbOn", false));
        wbKelvin = Math.max(2000, Math.min(10000, prefs.getInt("wbKelvin",
                wb > 0 ? WB_PRESET_KELVIN[wb] : 5600)));
        wbTint = Math.max(-100, Math.min(100, prefs.getInt("wbTint", 0)));
        manualFocusOn = prefs.getBoolean("manualFocusOn", false);
        manualIsoOn = prefs.getBoolean("manualIsoOn", true);
        manualShutterOn = prefs.getBoolean("manualShutterOn", true);
        float migratedFocus = FOCUS_DIOPTERS[manualFocus];
        focusDiopters = Math.max(0f, prefs.getFloat("focusDiopters", Math.max(0f, migratedFocus)));
        peaking = prefs.getBoolean("peaking", false);
        zebra = prefs.getBoolean("zebra", false);
        clipping = prefs.getBoolean("clipping", false);
        zebraIre = clamp(prefs.getInt("zebraIre", 95), 101);
        clipIre = clamp(prefs.getInt("clipIre", 100), 101);
        clampManualValues();
        seenIso = manualIso;
        seenShutter = manualShutter;
        seenWb = wb;
        seenFocus = manualFocus;
        if (schema < SCHEMA) writeMigrated(schema);
    }

    private void writeMigrated(int from) {
        prefs.edit().putInt("schema", SCHEMA)
                .putInt("isoValue", isoValue)
                .putLong("shutterNs", shutterNs)
                .putFloat("shutterAngle", shutterAngle)
                .putBoolean("shutterAngleView", shutterAngleView)
                .putBoolean("shutterAngleMode", shutterAngleMode)
                .putBoolean("manualWb", manualWb)
                .putInt("wbKelvin", wbKelvin)
                .putInt("wbTint", wbTint)
                .putBoolean("manualFocusOn", manualFocusOn)
                .putFloat("focusDiopters", focusDiopters)
                .putBoolean("peaking", peaking)
                .putBoolean("zebra", zebra)
                .putBoolean("clipping", clipping)
                .putInt("zebraIre", zebraIre)
                .putInt("clipIre", clipIre)
                .apply();
    }

    private void clampManualValues() {
        isoValue = Math.max(25, Math.min(51200, isoValue));
        shutterNs = Math.max(1_000L, Math.min(1_000_000_000L, shutterNs));
        shutterAngle = Float.isNaN(shutterAngle) || Float.isInfinite(shutterAngle)
                ? 180f : Math.max(0.5f, Math.min(360f, shutterAngle));
        wbKelvin = Math.max(2000, Math.min(10000, wbKelvin));
        wbTint = Math.max(-100, Math.min(100, wbTint));
        focusDiopters = Float.isNaN(focusDiopters) || Float.isInfinite(focusDiopters)
                ? 0f : Math.max(0f, Math.min(10f, focusDiopters));
    }

    void save() {
        shutterAngle = shutterAngle(fpsValue());
        prefs.edit().putInt("schema", SCHEMA)
                .putInt("res", res).putInt("aspect", aspect).putInt("fps", fps).putInt("bitrate", bitrate)
                .putInt("codec", codec).putBoolean("log", log).putBoolean("nr", nr).putBoolean("eis", eis)
                .putBoolean("tone", tone).putBoolean("film", filmShutter).putBoolean("live", live)
                .putBoolean("monitor709", monitor709).putBoolean("grid", grid)
                .putBoolean("histogram", histogram).putBoolean("audioMeter", audioMeter).putInt("logProfile", logProfile)
                .putInt("gamut", gamut).putInt("grain", grain).putInt("flicker", flicker)
                .putInt("denoise", denoise)
                .putBoolean("screenOffRecord", screenOffRecord).putBoolean("batterySaver", batterySaver)
                .putBoolean("manualExposure", manualExposure)
                .putInt("isoValue", isoValue).putLong("shutterNs", shutterNs)
                .putBoolean("shutterAngleView", shutterAngleView)
                .putBoolean("shutterAngleMode", shutterAngleMode)
                .putBoolean("manualWb", manualWb)
                .putBoolean("manualWbOn", manualWb)
                .putInt("wbKelvin", wbKelvin).putInt("wbTint", wbTint)
                .putBoolean("manualFocusOn", manualFocusOn).putFloat("focusDiopters", focusDiopters)
                .putBoolean("manualIsoOn", manualIsoOn).putBoolean("manualShutterOn", manualShutterOn)
                .putFloat("shutterAngle", shutterAngle(fpsValue()))
                .putBoolean("peaking", peaking).putBoolean("zebra", zebra).putBoolean("clipping", clipping)
                .putInt("zebraIre", zebraIre).putInt("clipIre", clipIre)
                // legacy keys are still written so a downgrade keeps a usable preset selection
                .putInt("manualIso", manualIso).putInt("manualShutter", manualShutter)
                .putInt("wb", wb).putInt("manualFocus", manualFocus)
                .putFloat("zoom", zoom)
                .putString("camera", camera)
                .putString("audioSource", audioSource)
                .putInt("audioGain", audioGain)
                .putInt("audioChannels", audioChannels)
                .putInt("peakingStyle", peakingStyle)
                .putInt("peakingSensitivity", peakingSensitivity)
                .putInt("sideButtons", sideButtons).apply();
    }

    /**
     * A legacy settings row changed an index directly. Map it to the continuous value so the
     * viewfinder chips and the Engine see the change. Returns true if anything was picked up.
     */
    boolean syncLegacyControls() {
        boolean changed = false;
        if (manualIso != seenIso) {
            seenIso = manualIso;
            isoValue = MANUAL_ISO[clamp(manualIso, MANUAL_ISO.length)];
            changed = true;
        }
        if (manualShutter != seenShutter) {
            seenShutter = manualShutter;
            shutterNs = MANUAL_SHUTTER_NS[clamp(manualShutter, MANUAL_SHUTTER_NS.length)];
            shutterAngleMode = false;
            changed = true;
        }
        if (wb != seenWb) {
            seenWb = wb;
            manualWb = false;
            wbKelvin = WB_PRESET_KELVIN[clamp(wb, WB_PRESET_KELVIN.length)];
            changed = true;
        }
        if (manualFocus != seenFocus) {
            seenFocus = manualFocus;
            float d = FOCUS_DIOPTERS[clamp(manualFocus, FOCUS_DIOPTERS.length)];
            manualFocusOn = d >= 0f;
            if (d >= 0f) focusDiopters = d;
            changed = true;
        }
        if (changed) clampManualValues();
        return changed;
    }

    // ------------------------------------------------------------------ manual helpers

    void setIsoValue(int iso) {
        isoValue = Math.max(25, Math.min(51200, iso));
    }

    void setShutterNs(long ns) {
        shutterNs = Math.max(1_000L, Math.min(1_000_000_000L, ns));
        shutterAngleMode = false;
        shutterAngle = shutterAngle(fpsValue());
    }

    void setShutterAngle(float degrees, int fps) {
        if (Float.isNaN(degrees) || Float.isInfinite(degrees)) return;
        float a = Math.max(0.5f, Math.min(360f, degrees));
        shutterAngle = a;
        shutterAngleMode = true;
        shutterNs = Math.max(1_000L, Math.round(a / 360.0 * 1e9 / Math.max(1, fps)));
    }

    void setShutterAngle(float degrees) {
        setShutterAngle(degrees, fpsValue());
    }

    void setWhiteBalance(int kelvin, int tint) {
        wbKelvin = clampKelvin(kelvin);
        wbTint = clampTint(tint);
    }

    /** Return to AWB and clear any fixed preset / manual WB state. */
    void setAutoWhiteBalance() {
        wb = 0;
        seenWb = 0;
        manualWb = false;
    }

    static int clampKelvin(int kelvin) {
        return Math.max(2000, Math.min(10000, kelvin));
    }

    static int clampTint(int tint) {
        return Math.max(-100, Math.min(100, tint));
    }

    void setFocusDiopters(float d) {
        if (Float.isNaN(d) || Float.isInfinite(d)) return;
        focusDiopters = Math.max(0f, Math.min(10f, d));
    }

    /** Manual shutter, capped to the frame time so the sensor never runs slower than the stream. */
    long manualShutterNs() {
        return manualShutterNs(fpsValue());
    }

    long manualShutterNs(int framesPerSecond) {
        if (shutterAngleMode) {
            long fromAngle = Math.round(shutterAngle / 360.0 * 1e9 / Math.max(1, framesPerSecond));
            return Math.min(fromAngle, 1_000_000_000L / Math.max(1, framesPerSecond));
        }
        return Math.min(shutterNs, 1_000_000_000L / Math.max(1, framesPerSecond));
    }

    float shutterAngle(int framesPerSecond) {
        if (shutterAngleMode) return shutterAngle;
        return manualShutterNs(framesPerSecond) * 360f * Math.max(1, framesPerSecond) / 1e9f;
    }

    /** Accept a persisted/UI value only if it is one of the known source ids. */
    static String normalizeAudioSource(String id) {
        if (id != null) {
            for (String known : AUDIO_SOURCE_IDS) if (known.equals(id)) return id;
        }
        return "auto";
    }

    static int audioSourceIndex(String id) {
        String s = normalizeAudioSource(id);
        for (int k = 0; k < AUDIO_SOURCE_IDS.length; k++) {
            if (AUDIO_SOURCE_IDS[k].equals(s)) return k;
        }
        return 0;
    }

    static String audioSourceLabel(String id) {
        return AUDIO_SOURCE_NAMES[audioSourceIndex(id)];
    }

    /** Settings UI helper: set + persist a source id, returning whether it changed. */
    boolean setAudioSource(String id) {
        String next = normalizeAudioSource(id);
        boolean changed = !next.equals(audioSource);
        audioSource = next;
        save();
        return changed;
    }

    /** Settings UI helper for an index into {@link #AUDIO_SOURCE_NAMES}. */
    boolean setAudioSourceIndex(int index) {
        if (index < 0 || index >= AUDIO_SOURCE_IDS.length) return false;
        return setAudioSource(AUDIO_SOURCE_IDS[index]);
    }

    String audioSourceLabel() {
        return audioSourceLabel(audioSource);
    }

    float audioGainDb() {
        return AUDIO_GAIN_DB[audioGain];
    }

    private static int clamp(int v, int n) {
        return Math.max(0, Math.min(n - 1, v));
    }

    /** 60 Hz mains in the Americas, Taiwan, Philippines, Korea, Saudi Arabia; 50 Hz elsewhere. */
    private static int defaultFlicker() {
        String c = java.util.Locale.getDefault().getCountry();
        String sixty = "US CA MX BR CO VE PE EC TW PH KR SA CU DO GT HN NI PA SV CR PR JM BS BZ BO";
        return !c.isEmpty() && sixty.contains(c) ? 1 : 0;
    }

    /** Output size for a resolution and aspect: width x height (width a multiple of 8, height even). */
    static int[] size(int res, int aspect) {
        int w = RES_W[res], h = RES_H[res];
        switch (aspect) {
            case 1: w = Math.round(h * 256f / 135f); break;   // 17:9 DCI
            case 2: h = Math.round(w / 2f); break;
            case 3: h = Math.round(w / 2.39f); break;
            case 4: w = Math.round(h * 4f / 3f); break;
            case 5: w = h; break;
            default: break;
        }
        return new int[]{w & ~7, h & ~1};   // 1080 stays 1080 (encoders pad internally)
    }

    int[] size() {
        return size(res, aspect);
    }

    int fpsValue() {
        return FPS[fps];
    }

    ColorSpaces.Profile profile() {
        return ColorSpaces.LOG_PROFILES[logProfile];
    }

    /** Gamut actually recorded in log: the profile's own unless overridden. */
    int gamutIndex() {
        return gamut >= 0 ? gamut : profile().gamut;
    }

    /** Short label for the viewfinder pill: "Rec.709" or e.g. "S-Log3". */
    String lookLabel() {
        return log ? profile().shortName : "Rec.709";
    }
}
