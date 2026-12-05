package dev.procam.proto;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.camera2.CaptureRequest;

/**
 * Everything the user can change, persisted. Options that need a new camera / encoder setup
 * (resolution, aspect, frame rate, bitrate, codec) take effect through a pipeline restart;
 * the rest apply live.
 */
final class Settings {
    static final String[] RES_NAMES = {"4K", "2.7K", "1080p", "720p"};
    static final int[] RES_W = {3840, 2704, 1920, 1280};   // 16:9 width
    static final int[] RES_H = {2160, 1520, 1080, 720};
    static final String[] ASPECT_NAMES = {"16:9", "17:9", "2:1", "2.39:1", "4:3", "1:1"};
    static final int[] FPS = {24, 25, 30};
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
    static final String[] FOCUS_NAMES = {"Auto", "∞", "2 m", "1 m", "0.5 m"};
    static final float[] FOCUS_DIOPTERS = {-1f, 0f, 0.5f, 1f, 2f};
    /** Video audio input, in the order the settings sheet can show it. */
    static final String[] AUDIO_SOURCE_NAMES = {"Auto", "Built-in", "Wired", "USB", "Bluetooth"};
    static final String[] AUDIO_SOURCE_IDS = {"auto", "builtin", "wired", "usb", "bluetooth"};

    // restart-level
    int res, aspect, fps, bitrate = 1, codec;
    // live
    boolean log, nr = true, eis = true, tone = true, filmShutter = true, live, monitor709 = true, grid,
            histogram = true, audioMeter = true;
    // power
    boolean screenOffRecord = true;   // keep recording when the display turns off / app is backgrounded
    boolean batterySaver;             // fewer preview frames, no RAW stream behind the viewfinder
    // manual exposure / color
    boolean manualExposure;
    int manualIso = 2, manualShutter = 3, wb = 0, manualFocus = 0;
    int logProfile, gamut = -1, grain, flicker, denoise = 1;
    String camera = "";   // lens (camera id); "" = automatic (the main back camera)
    float zoom = 1f;      // CONTROL_ZOOM_RATIO, 1 = main lens
    /** capture path for the audio track: one of {@link #AUDIO_SOURCE_IDS}. */
    String audioSource = "auto";

    private final SharedPreferences prefs;

    Settings(Context c) {
        prefs = c.getSharedPreferences("procam", Context.MODE_PRIVATE);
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
        live = prefs.getBoolean("live", false);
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
    }

    void save() {
        prefs.edit().putInt("res", res).putInt("aspect", aspect).putInt("fps", fps).putInt("bitrate", bitrate)
                .putInt("codec", codec).putBoolean("log", log).putBoolean("nr", nr).putBoolean("eis", eis)
                .putBoolean("tone", tone).putBoolean("film", filmShutter).putBoolean("live", live)
                .putBoolean("monitor709", monitor709).putBoolean("grid", grid)
                .putBoolean("histogram", histogram).putBoolean("audioMeter", audioMeter).putInt("logProfile", logProfile)
                .putInt("gamut", gamut).putInt("grain", grain).putInt("flicker", flicker)
                .putInt("denoise", denoise)
                .putBoolean("screenOffRecord", screenOffRecord).putBoolean("batterySaver", batterySaver)
                .putBoolean("manualExposure", manualExposure).putInt("manualIso", manualIso)
                .putInt("manualShutter", manualShutter).putInt("wb", wb).putInt("manualFocus", manualFocus)
                .putFloat("zoom", zoom)
                .putString("camera", camera)
                .putString("audioSource", audioSource).apply();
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

    /** Manual shutter, capped to the frame time so the sensor never runs slower than the stream. */
    long manualShutterNs() {
        return Math.min(MANUAL_SHUTTER_NS[manualShutter], 1_000_000_000L / fpsValue());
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
