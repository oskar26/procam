package dev.procam.proto;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Routes the recording microphone to a built-in, wired, Bluetooth (SCO) or USB input.
 *
 * <p>Auto leaves the choice to Android (the same CAMCORDER default as before). An explicit
 * source is a preference only: if the device is not connected, or disappears mid-clip, the
 * recorder falls back to the system default instead of failing. Bluetooth additionally needs
 * the communication route to be selected for SCO capture on most phones.</p>
 */
public final class AudioRouting {
    private static final String TAG = "PROCAM";

    static final String PREFS = "procam";
    static final String PREF_AUDIO_SOURCE = "audioSource";

    public static final String SOURCE_AUTO = "auto";
    public static final String SOURCE_BUILTIN = "builtin";
    public static final String SOURCE_WIRED = "wired";
    public static final String SOURCE_BLUETOOTH = "bluetooth";
    public static final String SOURCE_USB = "usb";
    public static final String DEFAULT_SOURCE = SOURCE_AUTO;

    /** Stored source ids, in the order a settings row should offer them. */
    public static final String[] SOURCES = {SOURCE_AUTO, SOURCE_BUILTIN, SOURCE_WIRED, SOURCE_USB,
            SOURCE_BLUETOOTH};

    /** Called with a human-readable list whenever the input devices are enumerated. */
    public interface Listener {
        void onInputDevices(String summary);
    }

    private static volatile Listener listener;
    // Communication device / audio mode we selected, so another audio user is not disturbed.
    private static volatile int routedCommunicationId;
    private static volatile boolean modeChanged;
    private static volatile int previousMode = AudioManager.MODE_NORMAL;

    private AudioRouting() {
    }

    /** Optional: lets the UI show the current input list. May be called on a background thread. */
    public static void setListener(Listener l) {
        listener = l;
    }

    /** The source saved by {@link Settings}; never null. */
    public static String storedSource(Context context) {
        if (context == null) return DEFAULT_SOURCE;
        try {
            Context app = appContext(context);
            SharedPreferences p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            return normalize(p.getString(PREF_AUDIO_SOURCE, DEFAULT_SOURCE));
        } catch (Exception e) {
            Log.w(TAG, "audio source setting: " + e);
            return DEFAULT_SOURCE;
        }
    }

    /** Maps aliases and stale values to one of {@link #SOURCES}; unknown values mean Auto. */
    public static String normalize(String source) {
        if (source == null) return SOURCE_AUTO;
        switch (source.trim().toLowerCase(Locale.US)) {
            case SOURCE_BUILTIN:
            case "built-in":
            case "builtin mic":
            case "internal":
            case "phone":
                return SOURCE_BUILTIN;
            case SOURCE_WIRED:
            case "headset":
            case "wired headset":
                return SOURCE_WIRED;
            case SOURCE_BLUETOOTH:
            case "bt":
            case "sco":
                return SOURCE_BLUETOOTH;
            case SOURCE_USB:
            case "usb_mic":
            case "external":
                return SOURCE_USB;
            case SOURCE_AUTO:
            default:
                return SOURCE_AUTO;
        }
    }

    /** Human-readable name for a settings row: "Auto", "Bluetooth: WH-1000XM4", ... */
    public static String label(Context context, String source) {
        String s = normalize(source);
        if (SOURCE_BUILTIN.equals(s)) return "Built-in mic";
        if (SOURCE_WIRED.equals(s)) {
            AudioDeviceInfo d = preferredDevice(context, s);
            return d == null ? "Wired (not connected)" : "Wired: " + deviceName(d);
        }
        if (SOURCE_BLUETOOTH.equals(s)) {
            AudioDeviceInfo d = preferredDevice(context, s);
            return d == null ? "Bluetooth (not connected)" : "Bluetooth: " + deviceName(d);
        }
        if (SOURCE_USB.equals(s)) {
            AudioDeviceInfo d = preferredDevice(context, s);
            return d == null ? "USB (not connected)" : "USB: " + deviceName(d);
        }
        return "Auto";
    }

    /**
     * The input device for a stored source, or null for Auto / a source that is not connected.
     * A null result is safe: the recorder then uses the system default microphone.
     */
    public static AudioDeviceInfo preferredDevice(Context context, String source) {
        String s = normalize(source);
        if (SOURCE_AUTO.equals(s)) return null;
        for (AudioDeviceInfo d : inputs(context)) {
            if (matches(s, d.getType())) return d;
        }
        return null;
    }

    /** Available audio input devices (never null). */
    public static List<AudioDeviceInfo> inputs(Context context) {
        List<AudioDeviceInfo> out = new ArrayList<>();
        AudioManager am = audioManager(context);
        if (am == null) return out;
        try {
            AudioDeviceInfo[] devices = am.getDevices(AudioManager.GET_DEVICES_INPUTS);
            if (devices != null) {
                for (AudioDeviceInfo d : devices) {
                    if (d != null && d.isSource()) out.add(d);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "audio inputs: " + e);
        }
        return out;
    }

    /** "built-in mic #3 (Pixel Mic), USB device #9 (Yeti)" — one line for the log/UI. */
    public static String describeInputs(Context context) {
        StringBuilder b = new StringBuilder();
        for (AudioDeviceInfo d : inputs(context)) {
            if (b.length() > 0) b.append(", ");
            b.append(typeName(d.getType())).append(" #").append(d.getId());
            String name = productName(d);
            if (!name.isEmpty()) b.append(" (").append(name).append(')');
        }
        return b.length() == 0 ? "none" : b.toString();
    }

    /** Logs one line with every available input and notifies the optional listener. */
    public static void logInputs(Context context) {
        String summary = describeInputs(context);
        Log.i(TAG, "audio inputs: " + summary);
        Listener l = listener;
        if (l != null) {
            try {
                l.onInputDevices(summary);
            } catch (Exception e) {
                Log.w(TAG, "audio input listener: " + e);
            }
        }
    }

    /**
     * Applies the selected route to an existing AudioRecord. Safe to call repeatedly and while
     * a device is unplugged: failures are logged and the recorder continues on the default mic.
     *
     * @return true if the preferred input was applied
     */
    public static boolean apply(Context context, AudioRecord record, String source) {
        if (record == null) return false;
        String s = normalize(source);
        boolean applied = false;
        try {
            AudioDeviceInfo device = preferredDevice(context, s);
            if (device != null) {
                applied = record.setPreferredDevice(device);
                if (applied) {
                    Log.i(TAG, "audio route: " + s + " -> " + describe(device));
                } else {
                    Log.w(TAG, "audio route: " + s + " rejected " + describe(device));
                }
            } else {
                // Auto, or the selected mic vanished: clear any stale preference and let the
                // framework pick the default input. This is harmless while recording.
                record.setPreferredDevice(null);
                if (!SOURCE_AUTO.equals(s)) {
                    Log.w(TAG, "audio route: " + s + " selected but not connected; using default mic");
                }
            }
            applyCommunication(context, s);
        } catch (Exception e) {
            // setPreferredDevice may throw if the record was released or the HAL vanished.
            Log.w(TAG, "audio route " + s + ": " + e);
            applied = false;
        }
        return applied;
    }

    /** AudioRecord source matching the route. SCO capture is a communication use case. */
    static int recordSource(String source) {
        return SOURCE_BLUETOOTH.equals(normalize(source))
                ? MediaRecorder.AudioSource.VOICE_COMMUNICATION
                : MediaRecorder.AudioSource.CAMCORDER;
    }

    /**
     * Starts applying {@code source} and listens for input devices coming and going. Re-applies
     * the route on every change so unplugging USB or losing Bluetooth falls back to the phone
     * microphone without stopping the clip. Close it before releasing the AudioRecord.
     */
    public static Watcher watch(Context context, AudioRecord record, String source) {
        return new Watcher(context, record, source);
    }

    public static final class Watcher implements AutoCloseable {
        private final Context context;
        private final AudioRecord record;
        private final String source;
        private final AudioManager manager;
        private final AudioDeviceCallback callback;
        private volatile boolean closed;

        private Watcher(Context context, AudioRecord record, String source) {
            this.context = appContext(context);
            this.record = record;
            this.source = normalize(source);
            this.manager = audioManager(this.context);
            apply(this.context, record, this.source);
            this.callback = new AudioDeviceCallback() {
                @Override
                public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                    changed("added", addedDevices);
                }

                @Override
                public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                    changed("removed", removedDevices);
                }
            };
            if (manager != null) {
                try {
                    manager.registerAudioDeviceCallback(callback, null);
                } catch (Exception e) {
                    Log.w(TAG, "audio device listener: " + e);
                }
            }
            logInputs(this.context);
        }

        private void changed(String what, AudioDeviceInfo[] devices) {
            if (closed) return;
            Log.i(TAG, "audio devices " + what + ": " + describe(devices));
            // Re-resolve the route; a removed Bluetooth/USB device becomes the default mic.
            apply(context, record, source);
            logInputs(context);
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (manager != null) {
                try {
                    manager.unregisterAudioDeviceCallback(callback);
                } catch (Exception e) {
                    Log.w(TAG, "audio device listener release: " + e);
                }
            }
            clearCommunication(context);
        }
    }

    // ------------------------------------------------------------------ internals

    private static void applyCommunication(Context context, String source) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        AudioManager am = audioManager(context);
        if (am == null) return;
        try {
            if (SOURCE_BLUETOOTH.equals(source)) {
                // setCommunicationDevice() only accepts a sink (output) device; the platform
                // selects the matching SCO microphone. AudioRecord still gets the input device.
                AudioDeviceInfo comm = bluetoothCommunicationDevice(am);
                if (comm != null) {
                    if (routedCommunicationId == comm.getId()) return;   // already ours
                    AudioDeviceInfo active = am.getCommunicationDevice();
                    if (routedCommunicationId == 0 && isBluetooth(active)) {
                        // Another component (the UI's audio router) already selected this route;
                        // use it and do not take ownership or clear it on release.
                        Log.i(TAG, "audio route: using active Bluetooth communication device ("
                                + deviceName(active) + ")");
                        return;
                    }
                    // Communication mode gives this app priority for the SCO link on phones
                    // where the route is not opened by setCommunicationDevice() alone.
                    if (!modeChanged) {
                        previousMode = am.getMode();
                        if (previousMode != AudioManager.MODE_IN_COMMUNICATION
                                && previousMode != AudioManager.MODE_IN_CALL) {
                            am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                            modeChanged = true;
                        }
                    }
                    if (am.setCommunicationDevice(comm)) {
                        routedCommunicationId = comm.getId();
                        Log.i(TAG, "audio route: Bluetooth SCO communication device set ("
                                + deviceName(comm) + ")");
                    } else {
                        Log.w(TAG, "audio route: Bluetooth SCO communication device refused");
                        if (modeChanged) {
                            am.setMode(previousMode);
                            modeChanged = false;
                        }
                    }
                } else {
                    Log.w(TAG, "audio route: Bluetooth selected but no SCO device connected");
                    clearCommunication(am);
                }
            } else {
                clearCommunication(am);
            }
        } catch (Exception e) {
            Log.w(TAG, "audio route: Bluetooth communication: " + e);
        }
    }

    private static AudioDeviceInfo bluetoothCommunicationDevice(AudioManager am) {
        try {
            for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                if (d != null && d.isSink()
                        && (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || d.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET)) {
                    return d;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "audio route: communication devices: " + e);
        }
        return null;
    }

    private static void clearCommunication(Context context) {
        clearCommunication(audioManager(context));
    }

    private static void clearCommunication(AudioManager am) {
        if (am == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            if (routedCommunicationId != 0) {
                AudioDeviceInfo current = am.getCommunicationDevice();
                if (current != null && current.getId() == routedCommunicationId) {
                    am.clearCommunicationDevice();
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "audio route: Bluetooth communication release: " + e);
        } finally {
            routedCommunicationId = 0;
            if (modeChanged) {
                try {
                    am.setMode(previousMode);
                } catch (Exception e) {
                    Log.w(TAG, "audio mode restore: " + e);
                }
                modeChanged = false;
            }
        }
    }

    private static boolean matches(String source, int type) {
        if (SOURCE_BUILTIN.equals(source)) {
            return type == AudioDeviceInfo.TYPE_BUILTIN_MIC;
        }
        if (SOURCE_WIRED.equals(source)) {
            return type == AudioDeviceInfo.TYPE_WIRED_HEADSET;
        }
        if (SOURCE_BLUETOOTH.equals(source)) {
            return type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                    || type == AudioDeviceInfo.TYPE_BLE_HEADSET;
        }
        if (SOURCE_USB.equals(source)) {
            return type == AudioDeviceInfo.TYPE_USB_DEVICE
                    || type == AudioDeviceInfo.TYPE_USB_HEADSET
                    || type == AudioDeviceInfo.TYPE_USB_ACCESSORY;
        }
        return false;
    }

    private static boolean isBluetooth(AudioDeviceInfo d) {
        if (d == null) return false;
        int type = d.getType();
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || type == AudioDeviceInfo.TYPE_BLE_HEADSET;
    }

    private static AudioManager audioManager(Context context) {
        if (context == null) return null;
        try {
            return (AudioManager) appContext(context).getSystemService(Context.AUDIO_SERVICE);
        } catch (Exception e) {
            Log.w(TAG, "AudioManager: " + e);
            return null;
        }
    }

    private static Context appContext(Context context) {
        if (context == null) return null;
        Context app = context.getApplicationContext();
        return app == null ? context : app;
    }

    private static String describe(AudioDeviceInfo d) {
        return typeName(d.getType()) + " #" + d.getId() + " (" + deviceName(d) + ")";
    }

    private static String describe(AudioDeviceInfo[] devices) {
        if (devices == null || devices.length == 0) return "none";
        StringBuilder b = new StringBuilder();
        for (AudioDeviceInfo d : devices) {
            if (d == null) continue;
            if (b.length() > 0) b.append(", ");
            b.append(describe(d));
        }
        return b.length() == 0 ? "none" : b.toString();
    }

    private static String productName(AudioDeviceInfo d) {
        CharSequence n = d.getProductName();
        return n == null ? "" : n.toString().trim();
    }

    private static String deviceName(AudioDeviceInfo d) {
        String n = productName(d);
        return n.isEmpty() ? typeName(d.getType()) : n;
    }

    private static String typeName(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_MIC: return "built-in mic";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: return "wired headset";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return "Bluetooth SCO";
            case AudioDeviceInfo.TYPE_BLE_HEADSET: return "Bluetooth LE headset";
            case AudioDeviceInfo.TYPE_USB_DEVICE: return "USB device";
            case AudioDeviceInfo.TYPE_USB_HEADSET: return "USB headset";
            case AudioDeviceInfo.TYPE_USB_ACCESSORY: return "USB accessory";
            default: return "input type " + type;
        }
    }
}
