package dev.procam.proto;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.os.Bundle;
import android.util.Log;
import android.util.Size;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

/**
 * Fullscreen viewfinder ({@link CameraUi}) with the settings sheet ({@link SettingsSheet}).
 * Settings apply live where the pipeline allows; format changes (resolution, aspect, frame
 * rate, bitrate, codec) restart the activity, which rebuilds the camera and encoder setup.
 * Recording can also be driven from adb:
 * {@code am broadcast -a dev.procam.proto.RECORD -p dev.procam.proto --ez on true}.
 */
public class MainActivity extends Activity {
    static final String ACTION_RECORD = "dev.procam.proto.RECORD";
    static final String ACTION_VIEW = "dev.procam.proto.VIEW";
    /** extra "src": cm | isp | fm */
    static final String ACTION_MATRIX = "dev.procam.proto.MATRIX";

    private Engine engine;
    private Settings settings;
    private boolean switching;            // a camera restart is under way (UI shows the spinner)
    private boolean permitted;
    private boolean permissionDialogShown;
    private SurfaceView view;
    private android.view.Surface surface;
    private int surfaceW, surfaceH, padL, padR, padB;
    /** Camera teardown / bring-up happens here, off the UI thread, strictly in order. */
    private final java.util.concurrent.ExecutorService lifecycle = java.util.concurrent.Executors.newSingleThreadExecutor();
    private CameraUi ui;
    private SettingsSheet sheet;
    private DeviceSetup setup;
    private android.net.Uri lastVideo;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (ACTION_VIEW.equals(i.getAction())) engine.togglePreview709();
            else if (ACTION_MATRIX.equals(i.getAction())) engine.setMatrixSource(i.getStringExtra("src"));
            else if (i.hasExtra("on")) setRecording(i.getBooleanExtra("on", false));
            else setRecording(!engine.isRecording());
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        DiagLog.start(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getAttributes().layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setDecorFitsSystemWindows(false);

        settings = new Settings(this);
        applySettingsToPipeline();
        try {
            lenses = DeviceSetup.lenses(getSystemService(android.hardware.camera2.CameraManager.class));
        } catch (Exception e) {
            android.util.Log.e("PROCAM", "lens scan failed", e);
            lenses = new java.util.ArrayList<>();
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        view = newPreviewView();
        // Keep the preview surface explicitly MATCH_PARENT: a default LayoutParams can keep the
        // pre-rotation bounds on some devices when the activity handles the configuration change.
        root.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        ui = new CameraUi(this, uiCallbacks);
        root.addView(ui);
        sheet = new SettingsSheet(this, settings, sheetListener);
        root.addView(sheet);
        setContentView(root);
        hideSystemBars();
        if (getIntent().getBooleanExtra("diagdump", false)) {
            // testing (adb only): the report exactly as Copy would give it, in the app's own folder
            ui.postDelayed(() -> {
                try {
                    java.nio.file.Files.write(new java.io.File(getExternalFilesDir(null), "diag_report.txt").toPath(),
                            DiagLog.report(this, settings, setup).getBytes());
                } catch (java.io.IOException ignored) {
                }
            }, 8000);
        }
        reflectSettingsInUi();
        ui.setSwitching(formatLabel());
        switching = true;
        ui.postDelayed(() -> {
            // A wedged camera provider must not lock the whole viewfinder behind the cover.
            if (switching) {
                switching = false;
                ui.setSwitching(null);
            }
        }, 5000);
        engine = new Engine(this);
        engine.setListener(engineListener);
        applyMonitoringToEngine();
        view.getHolder().setFormat(Engine.eightBit ? PixelFormat.RGBA_8888 : PixelFormat.RGBA_1010102);
        IntentFilter filter = new IntentFilter(ACTION_RECORD);
        filter.addAction(ACTION_VIEW);
        filter.addAction(ACTION_MATRIX);
        registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        try {
            android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
            thermalListener = status -> {
                // Hot phone: keep the take safe by drawing fewer preview frames.
                if (status >= android.os.PowerManager.THERMAL_STATUS_SEVERE) {
                    Engine.previewEveryWhileRecording = 3;
                    Log.w("ProCam", "thermal status " + status + ": preview throttled");
                } else if (status <= android.os.PowerManager.THERMAL_STATUS_LIGHT) {
                    Engine.previewEveryWhileRecording = settings.batterySaver ? 3 : 1;
                }
            };
            pm.addThermalStatusListener(getMainExecutor(), thermalListener);
        } catch (Throwable t) {
            Log.w("ProCam", "thermal status unavailable: " + t);
        }

        statusTick.run();
        android.net.Uri newest = newestVideo();
        if (newest != null) loadThumbnail(newest);

        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            permitted = true;
            openCamera(engine);
        } else {
            requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.BLUETOOTH_CONNECT}, 1);
        }
    }

    private String formatLabel() {
        if (lensLabel != null) {
            String l = lensLabel;
            lensLabel = null;
            return l;
        }
        int[] sz = settings.size();
        return resLabel(sz[1]) + " · " + settings.fpsValue();
    }

    private java.util.List<DeviceSetup.Lens> lenses = new java.util.ArrayList<>();
    private String lensLabel;

    private final Engine.Listener engineListener = new Engine.Listener() {
            @Override
            public void onRecordingChanged(boolean recording) {
                runOnUiThread(() -> {
                    ui.setRecording(recording);
                    sheet.setRecording(recording);
                    // One take, one perspective: turning the phone mid-recording would only
                    // confuse playback orientation and force a camera restart.
                    setRequestedOrientation(recording
                            ? ActivityInfo.SCREEN_ORIENTATION_LOCKED
                            : ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
                    if (recording) {
                        if (settings.screenOffRecord) RecordingService.start(MainActivity.this);
                        // let the display time out during long takes instead of holding it awake
                        if (settings.screenOffRecord)
                            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    } else {
                        RecordingService.stop(MainActivity.this);
                        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        if (backgrounded) {
                            // stopped while away: let the muxer finish, then free the camera
                            ui.postDelayed(() -> {
                                if (!backgrounded || engine.isRecording()) return;
                                backgrounded = false;
                                stopped = true;
                                Engine old = engine;
                                lifecycle.execute(() -> old.release(2500));
                            }, 2200);
                        }
                    }
                });
            }

            @Override
            public void onSaved(android.net.Uri uri) {
                lastVideo = uri;
                loadThumbnail(uri);
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    android.util.Log.e("PROCAM", message);
                    ui.setSwitching(null);
                    android.widget.Toast.makeText(MainActivity.this, message,
                            android.widget.Toast.LENGTH_LONG).show();
                });
            }

            @Override
            public void onSetup(DeviceSetup s) {
                runOnUiThread(() -> {
                    setup = s;
                    sheet.setCapabilities(s);
                    String wanted = engine != null ? engine.requestedLensId() : null;
                    String sel = wanted != null && !wanted.isEmpty() ? wanted : settings.camera;
                    boolean found = false;
                    for (DeviceSetup.Lens l : lenses) if (l.id.equals(sel)) found = true;
                    if (!found) {
                        float best = Float.MAX_VALUE;
                        for (DeviceSetup.Lens l : lenses) {
                            if (l.front) continue;
                            float d = Math.abs(l.zoom - settings.zoom);
                            if (d < best) { best = d; sel = l.id; }
                        }
                    }
                    if (sel == null || sel.isEmpty()) sel = s.cameraId;
                    if (!sel.equals(settings.camera)) {
                        settings.camera = sel;
                        for (DeviceSetup.Lens l : lenses)
                            if (l.id.equals(sel) && l.zoom > 0) settings.zoom = l.zoom;
                        settings.save();
                        Log.i("PROCAM", "lens resolved: " + sel + " zoom " + settings.zoom);
                    }
                    ui.setLenses(lenses, sel);
                    if (engine != null) engine.setOpticalLens(sel);
                    float[] ratios = new float[s.zoomPresets.size()];
                    String[] labels = new String[ratios.length];
                    for (int k = 0; k < ratios.length; k++) {
                        ratios[k] = s.zoomPresets.get(k).ratio;
                        labels[k] = s.zoomPresets.get(k).label;
                    }
                    ui.setZoomPresets(ratios, labels, settings.zoom, s.zoomMin, s.zoomMax);
                    ui.setManualRanges(s.isoRange != null ? s.isoRange.getLower() : Settings.ISO_MIN,
                            s.isoRange != null ? s.isoRange.getUpper() : Settings.ISO_MAX,
                            s.exposureRangeNs != null ? s.exposureRangeNs.getLower() : 1_000L,
                            s.exposureRangeNs != null ? s.exposureRangeNs.getUpper() : 1_000_000_000L,
                            s.minimumFocusDistance, s.manualSensor, s.manualFocus,
                            s.manualWhiteBalance, s.fps);
                    reflectSettingsInUi();

                });
            }

            @Override
            public void onFirstFrame() {
                // pictures are on screen: lift the loading cover
                runOnUiThread(() -> {
                    switching = false;
                    ui.setSwitching(null);
                });
            }

            @Override
            public void onLockChanged(boolean locked) {
                runOnUiThread(() -> {
                    ui.setLocked(locked);
                    if (locked) ui.showHud("AE/AF Lock");
                });
            }

            @Override
            public void onReadout(Engine.Readout r) {
                runOnUiThread(() -> {
                    lastFocusDiopters = r.focusDiopters;
                    ui.setReadout(r);
                });
            }

            @Override
            public void onFocusCleared() {
                runOnUiThread(() -> {
                    ui.hideFocus();
                    ui.setLocked(false);
                });
            }

            @Override
            public void onLensSwitch(String cameraId, boolean success, String detail) {
                runOnUiThread(() -> {
                    Log.i("PROCAM", "lens result: " + cameraId + " success=" + success + " " + detail);
                    ui.setSwitching(null);
                    if (success) {
                        updateLensSelection(cameraId);
                        ui.showHud("Lens " + lensName(cameraId));
                    } else if (detail != null) {
                        ui.showHud("Lens switch failed");
                        Toast.makeText(MainActivity.this, detail, Toast.LENGTH_SHORT).show();
                    }
                });
            }

            @Override
            public void onPreviewAnalysis(Engine.PreviewAnalysis a) {
                runOnUiThread(() -> ui.setPreviewAnalysis(a));
            }
        };

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        // The activity is not recreated for rotation. The camera's sensor-to-display
        // rotation is fixed when the session opens, so rebuild the pipeline for the new
        // display orientation (the recording path is orientation-locked and never lands here).
        if (sheet != null) sheet.close();
        if (ui != null) {
            ui.setFormat(resLabel(setup != null ? setup.outH : settings.size()[1]),
                    setup != null ? setup.fps : settings.fpsValue(),
                    setup != null ? setup.outW : settings.size()[0],
                    setup != null ? setup.outH : settings.size()[1]);
        }
        if (engine != null && !engine.isRecording()) {
            ui.setSwitching("Rotating camera");
            // Detach the old engine before the new SurfaceView reports its surface. Otherwise the
            // old and new engine race for the same BufferQueue, and EGL fails with
            // "already connected to another API", leaving a black preview.
            Engine old = engine;
            engine = null;
            replacePreviewView();
            restartPipeline(old);
        }
    }

    /**
     * A SurfaceView that keeps a stale SurfaceControl after a configuration change is common on
     * some MIUI builds: the view reports the new bounds, but its buffer layer stays at the old
     * portrait size. Replacing the view on rotation gives it a fresh SurfaceControl and avoids
     * the portrait strip in landscape.
     */
    private SurfaceView newPreviewView() {
        SurfaceView v = new SurfaceView(this);
        v.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        v.getHolder().setFormat(Engine.eightBit ? PixelFormat.RGBA_8888 : PixelFormat.RGBA_1010102);
        v.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder h) {
            }

            @Override
            public void surfaceChanged(SurfaceHolder h, int format, int w, int hgt) {
                if (view != v) return;   // an old view being torn down must not clear the new surface
                surface = h.getSurface();
                surfaceW = w;
                surfaceH = hgt;
                Log.i("PROCAM", "surfaceChanged " + w + "x" + hgt
                        + " view " + v.getWidth() + "x" + v.getHeight());
                if (engine != null) engine.setPreviewSurface(surface, w, hgt);
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder h) {
                if (view != v) return;
                surface = null;
                if (engine != null) engine.setPreviewSurface(null, 0, 0);
            }
        });
        return v;
    }

    private void replacePreviewView() {
        if (view == null || !(view.getParent() instanceof FrameLayout)) return;
        FrameLayout parent = (FrameLayout) view.getParent();
        SurfaceView old = view;
        parent.removeView(old);
        surface = null;
        surfaceW = surfaceH = 0;
        view = newPreviewView();
        parent.addView(view, 0, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        view.requestLayout();
        Log.i("PROCAM", "preview view recreated");
    }

    private void hideSystemBars() {
        WindowInsetsController c = getWindow().getInsetsController();
        if (c == null) return;
        c.hide(WindowInsets.Type.systemBars());
        c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    // ------------------------------------------------------------------ settings

    /** Settings -> pipeline switches (before the engine exists; launch extras may override). */
    /** Light / Balanced / Strong: temporal depth, spatial threshold and noise gain together. */
    private void applyDenoise(int level) {
        switch (level) {
            case 0:
                NoiseReducer.minFrames = 3; NoiseReducer.maxFrames = 4;
                NoiseReducer.motionTol = 2.0f; NoiseReducer.lumaK = 0.7f; NoiseReducer.noiseGain = 0.7f;
                break;
            case 2:
                NoiseReducer.minFrames = 6; NoiseReducer.maxFrames = 12;
                NoiseReducer.motionTol = 1.0f; NoiseReducer.lumaK = 1.5f; NoiseReducer.noiseGain = 1.5f;
                break;
            default:
                NoiseReducer.minFrames = 4; NoiseReducer.maxFrames = 8;
                NoiseReducer.motionTol = 1.5f; NoiseReducer.lumaK = 1.0f; NoiseReducer.noiseGain = 1.0f;
        }
    }

    private void applySettingsToPipeline() {
        settings.syncLegacyControls();
        int[] sz = settings.size();
        DeviceSetup.targetW = sz[0];
        DeviceSetup.targetH = sz[1];
        DeviceSetup.targetFps = settings.fpsValue();
        DeviceSetup.bitsPerPixel = Settings.BITS_PER_PIXEL[settings.bitrate];
        DeviceSetup.codecPref = settings.codec;
        Engine.eightBit = settings.codec == 2 || (settings.codec == 0 && !DeviceSetup.deviceHasHevc10());
        Engine.recordLog = settings.log;
        ColorSpaces.Profile pr = settings.profile();
        Engine.logCurve = pr.curve;
        Engine.logGamut = settings.gamutIndex();
        Engine.logTag = pr.fileTag + "_" + ColorSpaces.GAMUTS[settings.gamutIndex()].name.replaceAll("[^A-Za-z0-9.]", "");
        Engine.monitor709 = settings.monitor709;
        Engine.autoTone = settings.tone;
        Engine.nr = settings.nr;
        Engine.eis = settings.eis;
        Engine.filmShutter = settings.filmShutter;
        Engine.flickerHz = settings.flicker == 1 ? 60 : 50;
        Engine.instantStart = !settings.batterySaver;
        Engine.previewEveryWhileRecording = settings.batterySaver ? 3 : 1;
        // Continuous manual values (schema 3); the legacy index rows are mapped first.
        Engine.manualExposure = settings.manualExposure;
        Engine.manualIso = settings.isoValue;
        Engine.manualShutterNs = settings.manualShutterNs();
        Engine.manualShutterAngle = settings.shutterAngle(settings.fpsValue());
        Engine.manualIsoOn = settings.manualIsoOn || settings.manualExposure;
        Engine.manualShutterOn = settings.manualShutterOn || settings.manualExposure;
        Engine.manualWbOn = settings.manualWb;
        Engine.manualWbKelvin = settings.wbKelvin;
        Engine.manualWbTint = settings.wbTint;
        Engine.manualWbMode = Settings.WB_MODES[settings.wb];
        Engine.manualFocusDiopters = settings.manualFocusOn ? settings.focusDiopters : -1f;
        Engine.setAudioSource(settings.audioSource);
        Engine.setAudioMono(settings.audioChannels == 1);
        AudioEncoder.setGainDb(settings.audioGainDb());
        NoiseReducer.grain = Settings.GRAIN[settings.grain];
        applyDenoise(settings.denoise);
    }

    /** Preview overlays and their thresholds, applied to the running engine. */
    private void applyMonitoringToEngine() {
        if (engine == null) return;
        engine.setPreviewAnalyzerEnabled(settings.peaking || settings.zebra || settings.clipping);
        int peakingThreshold = settings.peakingSensitivity == 0 ? 110
                : settings.peakingSensitivity == 2 ? 45 : 70;
        engine.setPeakingThreshold(settings.peaking ? peakingThreshold : 255);
        engine.setZebraThresholds(settings.zebra ? settings.zebraIre : 109f, -1f);
    }

    private void reflectSettingsInUi() {
        ui.setStab(settings.eis);
        ui.setNr(settings.nr);
        ui.setTone(settings.tone);
        ui.setGrid(settings.grid);
        ui.setHistogram(settings.histogram);
        ui.setAudioMeter(settings.audioMeter);
        ui.setLook(settings.lookLabel());
        ui.setManualState(settings.manualExposure, settings.isoValue, settings.manualShutterNs(),
                settings.manualIsoOn, settings.manualShutterOn, settings.manualWb,
                settings.wbKelvin, settings.wbTint, settings.manualFocusOn,
                settings.focusDiopters, settings.peaking);
        ui.setShutterUnit(settings.shutterAngleView);
        ui.setMonitoring(settings.peaking, settings.zebra, settings.clipping);
        ui.setMonitoringThresholds(settings.zebraIre, settings.clipIre);
        ui.setPeakingLook(settings.peakingStyle, settings.peakingSensitivity);
        ui.setSideButtons(settings.sideButtons);
        int w = setup != null ? setup.outW : settings.size()[0], h = setup != null ? setup.outH : settings.size()[1];
        int fps = setup != null ? setup.fps : settings.fpsValue();
        ui.setFormat(resLabel(h), fps, w, h);
    }

    private static String resLabel(int h) {
        for (int k = 0; k < Settings.RES_H.length; k++) if (Math.abs(Settings.RES_H[k] - h) < 60) return Settings.RES_NAMES[k];
        return h + "p";
    }

    private final SettingsSheet.Listener sheetListener = new SettingsSheet.Listener() {
        @Override
        public void onChanged(String key) {
            for (String k : SettingsSheet.RESTART_KEYS) {
                if (k.equals(key)) {
                    restartPipeline();
                    return;
                }
            }
            applyLive(key);
        }

        @Override
        public void onClosed() {
        }

        @Override
        public void onDiagnostics(boolean share) {
            String text = DiagLog.report(MainActivity.this, settings, setup);
            if (share) {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_SUBJECT, "ProCam diagnostic log");
                send.putExtra(Intent.EXTRA_TEXT, text);
                startActivity(Intent.createChooser(send, "Share diagnostic log"));
            } else {
                android.content.ClipboardManager cb = getSystemService(android.content.ClipboardManager.class);
                android.content.ClipData clip = android.content.ClipData.newPlainText("ProCam diagnostic log", text);
                cb.setPrimaryClip(clip);
                // Android 13+ confirms a copy itself
                if (android.os.Build.VERSION.SDK_INT < 33) {
                    android.widget.Toast.makeText(MainActivity.this, "Log copied", android.widget.Toast.LENGTH_SHORT).show();
                }
            }
        }
    };

    /** A setting that applies without restarting. */
    private void applyLive(String key) {
        switch (key) {
            case "look":
                engine.setOutput(settings.log, settings.profile(), settings.gamutIndex());
                break;
            case "monitor709":
                engine.setPreview709(settings.monitor709);
                break;
            case "tone":
                Engine.autoTone = settings.tone;
                break;
            case "nr":
                Engine.nr = settings.nr;
                break;
            case "grain":
                NoiseReducer.grain = Settings.GRAIN[settings.grain];
                break;
            case "denoise":
                applyDenoise(settings.denoise);
                break;
            case "eis":
                engine.setStabilization(settings.eis);
                break;
            case "film":
                engine.setFilmShutter(settings.filmShutter);
                break;
            case "flicker":
                engine.setFlicker(settings.flicker == 1 ? 60 : 50);
                break;
            case "manual":
                settings.syncLegacyControls();
                applySettingsToPipeline();
                if (engine != null) engine.refreshRequest();
                break;
            case "iso":
            case "shutter":
            case "manualExposure":
            case "wb":
            case "wbKelvin":
            case "wbTint":
            case "focus":
            case "manualFocus":
                settings.syncLegacyControls();
                applySettingsToPipeline();
                if (engine != null) engine.refreshRequest();
                break;
            case "peaking":
            case "zebra":
            case "clipping":
            case "zebraIre":
            case "clipIre":
            case "peakingSensitivity":
                applyMonitoringToEngine();
                break;
            case "shutterAngleView":
                break;   // UI preference only
            case "screenOffRecord":
                if (!settings.screenOffRecord && engine.isRecording()) RecordingService.stop(this);
                break;
            case "batterySaver":
                engine.setBatterySaver(settings.batterySaver);
                break;
            case "audioSource":
                Engine.setAudioSource(settings.audioSource);
                break;
            case "audioChannels":
                Engine.setAudioMono(settings.audioChannels == 1);
                break;
            case "audioGain":
                AudioEncoder.setGainDb(settings.audioGainDb());
                break;
            case "grid":
            case "histogram":
            case "audioMeter":
            case "peakingStyle":
            case "sideButtons":
                break;   // reflectSettingsInUi below
            default:
                break;
        }
        reflectSettingsInUi();
    }

    /**
     * New camera / encoder setup, in place: the UI stays, the picture area shows a spinner while
     * the old camera pipeline is released (off the UI thread) and a new one is brought up.
     */
    private void restartPipeline() {
        restartPipeline(engine);
    }

    private void restartPipeline(Engine old) {
        if (switching || old == null || old.isRecording()) return;
        settings.save();
        switching = true;
        ui.setSwitching(formatLabel());
        engine = null;   // no old callback may claim the new surface during the handover
        lifecycle.execute(() -> {
            old.release(2500);
            runOnUiThread(this::startEngine);
        });
    }

    /** A fresh engine on the existing preview surface (settings re-applied). */
    private void startEngine() {
        if (isDestroyed()) return;
        try {
            applySettingsToPipeline();
            engine = new Engine(this);
            engine.setListener(engineListener);
            applyMonitoringToEngine();
            engine.setPreviewPadding(padL, padR, padB);
            int fmt = Engine.eightBit ? PixelFormat.RGBA_8888 : PixelFormat.RGBA_1010102;
            view.getHolder().setFormat(fmt);   // a format change re-delivers surfaceChanged
            // The surface callback can arrive after the pipeline restart on some devices, so
            // never reuse a size captured before the rotation. The view already has the new
            // bounds at this point; fall back to the callback values only if it does not.
            if (view.getWidth() > 0 && view.getHeight() > 0) {
                surfaceW = view.getWidth();
                surfaceH = view.getHeight();
            }
            if (surface != null) engine.setPreviewSurface(surface, surfaceW, surfaceH);
            if (permitted) openCamera(engine);
        } catch (Throwable t) {
            Log.e("ProCam", "could not start camera", t);
            ui.setSwitching(null);
            Toast.makeText(this, "Camera could not start on this device: " + t.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    /** UI and adb recording commands share the same audio-route setup. */
    private void setRecording(boolean on) {
        if (engine == null) return;
        if (on) {
            Engine.setAudioSource(settings.audioSource);
        }
        engine.setRecording(on);
    }

    private final CameraUi.Callbacks uiCallbacks = new CameraUi.Callbacks() {
        @Override
        public void onShutter() {
            if (!engine.isRecording() && storageMinutes >= 0 && storageMinutes < 1) {
                ui.showHud("Storage Full");
                return;
            }
            setRecording(!engine.isRecording());
        }

        @Override
        public void onGallery() {
            openGallery();
        }

        @Override
        public void onSettings() {
            sheet.open(ui.getRootWindowInsets() == null ? 0
                    : ui.getRootWindowInsets().getInsets(WindowInsets.Type.displayCutout()).right);
        }

        @Override
        public void onLock(boolean on) {
            engine.setAeAfLock(on);
            if (!on) ui.showHud("AE/AF Unlocked");
        }

        @Override
        public void onStabilization(boolean on) {
            settings.eis = on;
            settings.save();
            engine.setStabilization(on);
            ui.showHud(on ? "Stabilization On" : "Stabilization Off");
        }

        @Override
        public void onNoiseReduction(boolean on) {
            settings.nr = on;
            settings.save();
            Engine.nr = on;
            ui.showHud(on ? "Noise Reduction On" : "Noise Reduction Off");
        }

        @Override
        public void onToneMapping(boolean on) {
            settings.tone = on;
            settings.save();
            Engine.autoTone = on;
            ui.showHud(on ? "Dynamic Tone Mapping On" : "Dynamic Tone Mapping Off");
        }

        @Override
        public void onLookToggle() {
            settings.log = !settings.log;
            settings.save();
            applyLive("look");
            ui.showHud(settings.log ? settings.profile().name + " · " + ColorSpaces.GAMUTS[settings.gamutIndex()].name : "Rec.709");
        }

        @Override
        public void onResolutionCycle() {
            int next = nextSupported(settings.res, setup != null ? setup.resOk : null);
            if (next == settings.res) return;
            settings.res = next;
            restartPipeline();
        }

        @Override
        public void onFpsCycle() {
            int next = nextSupported(settings.fps, setup != null ? setup.fpsOk : null);
            if (next == settings.fps) return;
            settings.fps = next;
            restartPipeline();
        }

        @Override
        public void onFocus(float nx, float ny, boolean lock) {
            engine.focusAt(nx, ny, lock);
        }

        @Override
        public void onExposureBias(float ev) {
            engine.setEvBias(ev);
        }

        @Override
        public void onLens(String id) {
            if (engine == null || engine.isRecording()) return;
            Log.i("PROCAM", "lens request: " + id + " (current " + settings.camera
                    + ", engine " + engine.currentCameraId() + ")");
            ui.setSwitching("Switching lens");
            if (!engine.switchLens(id)) {
                ui.setSwitching(null);
                ui.showHud("Lens unavailable");
            }
        }

        @Override
        public void onZoom(float ratio) {
            settings.zoom = ratio;
            float apply = ratio;
            if (engine != null && engine.isRecording()) {
                // Keep the take on one camera; digital/optical ratio changes still apply, but
                // the saved lens id must not drift while the pipeline is locked.
                engine.setZoom(apply);
                ui.removeCallbacks(saveZoom);
                ui.postDelayed(saveZoom, 700);
                return;
            }
            // The logical camera switches optics by zoom ratio. Follow it in the UI as soon as
            // the slider crosses each lens, instead of waiting for a separate camera restart.
            DeviceSetup.Lens target = targetLens(ratio);
            if (target != null && !target.id.equals(settings.camera)) {
                boolean sameBase = sameLensCamera(settings.camera, target.id);
                settings.camera = target.id;
                lensLabel = target.name + " \u00B7 " + target.label();
                ui.setLenses(lenses, target.id);
                if (!sameBase && engine != null && !engine.isRecording()) {
                    Log.i("PROCAM", "zoom " + ratio + " -> lens " + target.id);
                    ui.setSwitching("Switching lens");
                    engine.switchLens(target.id);
                } else if (engine != null) {
                    engine.setOpticalLens(target.id);
                }
            }
            if (engine != null) {
                engine.setZoom(apply);
                Log.i("PROCAM", "zoom result: request " + ratio + " -> " + engine.zoomRatio()
                        + " (" + engine.zoomMin() + ".." + engine.zoomMax() + ")");
            }
            ui.removeCallbacks(saveZoom);
            ui.postDelayed(saveZoom, 700);
        }

        /** Closest physical lens for a zoom ratio, using the optical stops. */
        private DeviceSetup.Lens targetLens(float ratio) {
            DeviceSetup.Lens wide = null, ultra = null, tele = null;
            for (DeviceSetup.Lens lens : lenses) {
                if (lens.front) continue;
                if (Math.abs(lens.zoom - 1f) < 0.1f) wide = lens;
                if (ultra == null || lens.zoom < ultra.zoom) ultra = lens;
                if (lens.zoom >= 2.5f && (tele == null || lens.zoom < tele.zoom)) tele = lens;
            }
            if (ratio >= 2.6f && tele != null) return tele;
            if (ratio < 0.9f && ultra != null && ultra.zoom < 0.9f) return ultra;
            return wide;
        }

        @Override
        public void onManualExposure(boolean on) {
            if (on && setup != null && !setup.manualSensor) {
                ui.showHud("Manual exposure unsupported");
                return;
            }
            settings.syncLegacyControls();
            settings.manualExposure = on;
            settings.manualIsoOn = on || settings.manualIsoOn;
            settings.manualShutterOn = on || settings.manualShutterOn;
            if (!on) {
                settings.manualIsoOn = false;
                settings.manualShutterOn = false;
            }
            settings.save();
            if (engine != null) engine.setManualExposure(on);
            reflectSettingsInUi();
            ui.showHud(on ? "Manual Exposure" : "Auto Exposure");
        }

        @Override
        public void onWhiteBalanceAuto(boolean auto) {
            settings.syncLegacyControls();
            if (auto) settings.setAutoWhiteBalance();
            else settings.manualWb = true;
            settings.save();
            if (engine != null) engine.setManualWhiteBalanceEnabled(!auto);
            reflectSettingsInUi();
            ui.showHud(auto ? "Auto White Balance" : "Manual White Balance");
        }

        @Override
        public void onManualIso(float iso) {
            if (setup != null && !setup.manualSensor) {
                ui.showHud("Manual exposure unsupported");
                return;
            }
            int v = Math.max(1, Math.round(iso));
            settings.syncLegacyControls();
            settings.manualExposure = true;
            settings.manualIsoOn = true;
            settings.setIsoValue(v);
            settings.save();
            if (engine != null) engine.setManualIso(v);
            Log.i("PROCAM", "manual ISO request " + v);
        }

        @Override
        public void onManualShutterNs(long ns) {
            if (setup != null && !setup.manualSensor) {
                ui.showHud("Manual exposure unsupported");
                return;
            }
            settings.syncLegacyControls();
            settings.manualExposure = true;
            settings.manualShutterOn = true;
            settings.setShutterNs(ns);
            settings.save();
            if (engine != null) engine.setManualShutterNs(ns);
            Log.i("PROCAM", "manual shutter request " + ns + "ns");
        }

        @Override
        public void onManualKelvin(int kelvin) {
            settings.syncLegacyControls();
            settings.manualWb = true;
            settings.setWhiteBalance(kelvin, settings.wbTint);
            settings.save();
            if (engine != null) engine.setManualWhiteBalance(settings.wbKelvin, settings.wbTint);
            Log.i("PROCAM", "manual WB request " + settings.wbKelvin + "K tint " + settings.wbTint);
        }

        @Override
        public void onManualTint(int tint) {
            settings.syncLegacyControls();
            settings.manualWb = true;
            settings.wbTint = Settings.clampTint(tint);
            settings.save();
            if (engine != null) engine.setManualWhiteBalance(settings.wbKelvin, settings.wbTint);
            Log.i("PROCAM", "manual WB tint request " + settings.wbTint);
        }

        @Override
        public void onManualFocus(float diopters, boolean manual) {
            if (manual && setup != null && !setup.manualFocus) {
                ui.showHud("Fixed focus lens");
                return;
            }
            settings.manualFocusOn = manual;
            if (manual) settings.setFocusDiopters(diopters);
            settings.save();
            if (engine != null) {
                if (manual) engine.setManualFocus(settings.focusDiopters);
                else engine.setManualFocusAuto();
            }
            Log.i("PROCAM", "manual focus " + (manual
                    ? String.format(java.util.Locale.US, "%.3f D", settings.focusDiopters)
                    : "AF"));
        }

        @Override
        public void onShutterAngleView(boolean angle) {
            settings.shutterAngleView = angle;
            settings.shutterAngleMode = angle;
            if (angle) settings.shutterAngle = settings.shutterAngle(settings.fpsValue());
            settings.save();
        }

        @Override
        public void onPeaking(boolean on) {
            settings.peaking = on;
            settings.save();
            applyMonitoringToEngine();
            ui.setMonitoring(settings.peaking, settings.zebra, settings.clipping);
            ui.setPeaking(on);
            ui.showHud(on ? "Focus Peaking On" : "Focus Peaking Off");
        }

        @Override
        public void onToggleAeLock() {
            if (engine == null) return;
            engine.setAeAfLock(!engine.isAeAfLocked());
            Log.i("PROCAM", "AE lock " + engine.isAeAfLocked());
        }

        @Override
        public void onToggleAfLock() {
            if (engine == null) return;
            engine.setAeAfLock(!engine.isAeAfLocked());
            Log.i("PROCAM", "AF lock " + engine.isAeAfLocked());
        }

        @Override
        public void onPadding(int left, int right, int bottom) {
            padL = left;
            padR = right;
            padB = bottom;
            if (engine != null) engine.setPreviewPadding(left, right, bottom);
        }
    };

    private void updateLensSelection(String id) {
        for (DeviceSetup.Lens l : lenses) {
            if (!l.id.equals(id)) continue;
            settings.camera = l.id;
            if (l.zoom > 0) settings.zoom = l.zoom;
            if (engine != null) {
                engine.setOpticalLens(l.id);
                float applied = engine.zoomRatio();
                if (applied > 0) settings.zoom = applied;
            }
            settings.save();
            lensLabel = l.name + " \u00B7 " + l.label();
            ui.setLenses(lenses, l.id);
            ui.setZoom(settings.zoom);
            Log.i("PROCAM", "lens result: selected " + l.id + " (" + lensLabel + ") zoom " + settings.zoom);
            return;
        }
        Log.w("PROCAM", "lens result: " + id + " not in the selectable lens list");
    }

    private String lensName(String id) {
        for (DeviceSetup.Lens l : lenses)
            if (l.id.equals(id)) return l.name + " " + l.label();
        return id;
    }

    private static int nextSupported(int cur, boolean[] ok) {
        int n = ok == null ? 1 : ok.length;
        for (int k = 1; k <= n; k++) {
            int c = (cur + k) % n;
            if (ok == null || ok[c]) return c;
        }
        return cur;
    }

    /**
     * True when both lens ids are served by the same physical camera set, so switching between
     * them is just a zoom ratio (the HAL picks the optical lens) and does not need a restart.
     * Virtual ids ("0@257") share the public logical camera by string, hidden logical ids
     * (Xiaomi camera 5) by their physical camera set.
     */
    private boolean sameLensCamera(String a, String b) {
        if (b == null || b.isEmpty()) return true;
        String ab = DeviceSetup.baseCameraId(a);
        String bb = DeviceSetup.baseCameraId(b);
        if (bb == null || bb.isEmpty()) return true;
        if (ab == null || ab.isEmpty()) return b != null && b.indexOf('@') > 0;
        if (ab.equals(bb)) return true;
        try {
            android.hardware.camera2.CameraManager cm =
                    getSystemService(android.hardware.camera2.CameraManager.class);
            if (cm == null) return false;
            java.util.Set<String> pa = cm.getCameraCharacteristics(ab).getPhysicalCameraIds();
            java.util.Set<String> pb = cm.getCameraCharacteristics(bb).getPhysicalCameraIds();
            return !pa.isEmpty() && pa.equals(pb);
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ gallery

    /** In-app gallery: every ProCam recording, newest first, with playback and delete. */
    private void openGallery() {
        try {
            startActivity(new Intent(this, GalleryActivity.class));
        } catch (RuntimeException e) {
            android.util.Log.e("PROCAM", "gallery failed", e);
            android.widget.Toast.makeText(this, "Gallery unavailable", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void loadThumbnail(android.net.Uri uri) {
        new Thread(() -> {
            try {
                Bitmap bm = getContentResolver().loadThumbnail(uri, new Size(192, 192), null);
                runOnUiThread(() -> ui.setThumbnail(bm));
            } catch (Exception e) {
                android.util.Log.w("PROCAM", "thumbnail: " + e);
            }
        }, "thumb").start();
    }

    private android.net.Uri newestVideo() {
        android.net.Uri coll = android.provider.MediaStore.Video.Media.getContentUri(
                android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY);
        try (android.database.Cursor c = getContentResolver().query(coll,
                new String[]{android.provider.MediaStore.Video.Media._ID},
                android.provider.MediaStore.Video.Media.RELATIVE_PATH + " LIKE ?", new String[]{"DCIM/ProCam%"},
                android.provider.MediaStore.Video.Media.DATE_ADDED + " DESC")) {
            if (c != null && c.moveToFirst()) return android.content.ContentUris.withAppendedId(coll, c.getLong(0));
        }
        return null;
    }

    // ------------------------------------------------------------------ camera

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code != 1) return;
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        if (!cam) {
            showCameraPermissionDialog();
            return;
        }
        permitted = true;
        openCamera(engine);
        if (!mic) {
            ui.showHud("Recording without sound · allow Microphone in Settings");
        }
    }

    /** Camera denial must not leave a black viewfinder that looks usable. */
    private void showCameraPermissionDialog() {
        if (isFinishing() || isDestroyed() || permissionDialogShown) return;
        permissionDialogShown = true;
        ui.setSwitching(null);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("Camera access needed")
                .setMessage("ProCam needs the camera to show a preview and record.")
                .setPositiveButton("Open settings", (d, w) -> {
                    android.content.Intent i = new android.content.Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                })
                .setNegativeButton("Close app", (d, w) -> finish())
                .create();
        dialog.setOnDismissListener(d -> permissionDialogShown = false);
        dialog.show();
    }

    private void openCamera(Engine engine) {
        applyMonitoringToEngine();
        // Tuning / test overrides (adb launch extras): --ez fp16 true, --ez ispmin true,
        // --ei pevery N, --ez eis false, --ef zoom 1.1, --ef sigma 0.35, --ef lookahead 0.5, ...
        Engine.fp16 = getIntent().getBooleanExtra("fp16", Engine.fp16);
        Engine.eis = getIntent().getBooleanExtra("eis", Engine.eis);
        Engine.eisZoom = getIntent().getFloatExtra("zoom", Engine.eisZoom);
        Engine.dynamicZoom = getIntent().getBooleanExtra("dynzoom", Engine.dynamicZoom);
        Engine.recordLog = getIntent().getBooleanExtra("log", Engine.recordLog);
        Engine.autoTone = getIntent().getBooleanExtra("autotone", Engine.autoTone);
        Engine.nr = getIntent().getBooleanExtra("nr", Engine.nr);
        Engine.sidecars = getIntent().getBooleanExtra("sidecars", Engine.sidecars);
        Engine.spikeFilter = getIntent().getBooleanExtra("spike", Engine.spikeFilter);
        NoiseReducer.motionComp = getIntent().getBooleanExtra("mc", NoiseReducer.motionComp);   // experiment
        NoiseReducer.maxFrames = getIntent().getFloatExtra("nrframes", NoiseReducer.maxFrames);
        NoiseReducer.motionTol = getIntent().getFloatExtra("nrtol", NoiseReducer.motionTol);
        NoiseReducer.lumaK = getIntent().getFloatExtra("nrluma", NoiseReducer.lumaK);
        NoiseReducer.noiseGain = getIntent().getFloatExtra("nrgain", NoiseReducer.noiseGain);
        NoiseReducer.grain = getIntent().getFloatExtra("nrgrain", NoiseReducer.grain);
        NoiseReducer.maskLo = getIntent().getFloatExtra("nrmasklo", NoiseReducer.maskLo);
        NoiseReducer.maskHi = getIntent().getFloatExtra("nrmaskhi", NoiseReducer.maskHi);
        Engine.eisSigmaS = getIntent().getFloatExtra("sigma", Engine.eisSigmaS);
        Engine.lookaheadS = getIntent().getFloatExtra("lookahead", Engine.lookaheadS);
        //         --ef gyrooff MS, --ef oisk K, --ef oistau S  (from sim/tools/Analyze.java)
        Engine.gyroOffsetMs = getIntent().getFloatExtra("gyrooff", Engine.gyroOffsetMs);
        if ("CPH2585".equals(android.os.Build.MODEL)) {
            // measured on this model's main camera with sim/tools/Analyze.java
            Engine.oisGain = 0.70f;
            Engine.oisTauS = 0.15f;
            Engine.oisCameraId = "2";   // the main camera; the ultra-wide / front have no OIS
        }
        Engine.oisGain = getIntent().getFloatExtra("oisk", Engine.oisGain);
        Engine.oisTauS = getIntent().getFloatExtra("oistau", Engine.oisTauS);
        Engine.vendorStabMode = getIntent().getIntExtra("stabmode", Engine.vendorStabMode);
        String camExtra = getIntent().getStringExtra("cam");   // test override
        DeviceSetup.forceCameraId = camExtra != null ? camExtra : settings.camera.isEmpty() ? null : settings.camera;
        DeviceSetup.fullFov = getIntent().getBooleanExtra("fullfov", false);   // with --ei outw/outh
        Engine.shutterCapMs = getIntent().getFloatExtra("shutter", Engine.shutterCapMs);   // ms, 0 = auto
        Engine.flickerHz = getIntent().getIntExtra("flicker", Engine.flickerHz);           // 50, 60, 0
        Engine.filmShutter = getIntent().getBooleanExtra("filmshutter", Engine.filmShutter);
        Engine.aeDebug = getIntent().getBooleanExtra("aedebug", false);
        Engine.visionOisOn = getIntent().getBooleanExtra("vision", Engine.visionOisOn);
        Engine.visionSigmaS = getIntent().getFloatExtra("vsigma", Engine.visionSigmaS);
        DeviceSetup.ispMin = getIntent().getBooleanExtra("ispmin", DeviceSetup.ispMin);
        Engine.previewEveryWhileRecording = Math.max(1, getIntent().getIntExtra("pevery",
                Engine.previewEveryWhileRecording));
        int[] degrees = {0, 90, 180, 270};
        // Test overrides: --es raw raw10|raw12|raw16, --ei outw N --ei outh N
        String raw = getIntent().getStringExtra("raw");
        int fmt = raw == null ? 0 : raw.equals("raw10") ? android.graphics.ImageFormat.RAW10
                : raw.equals("raw12") ? android.graphics.ImageFormat.RAW12
                : android.graphics.ImageFormat.RAW_SENSOR;
        engine.setZoom(settings.zoom);
        engine.openCamera(degrees[getDisplay().getRotation()], fmt,
                getIntent().getIntExtra("outw", 0), getIntent().getIntExtra("outh", 0));
        engine.setRawPreview(false);
    }

    private boolean stopped;
    private boolean backgrounded;   // recording continues with the activity stopped
    private android.os.PowerManager.OnThermalStatusChangedListener thermalListener;
    private final Runnable saveZoom = () -> settings.save();
    private int storageMinutes = -1;
    private float lastFocusDiopters = -1f;

    /** Gravity -> horizon angle on screen, for the level shown with the grid. */
    private final android.hardware.SensorEventListener level = new android.hardware.SensorEventListener() {
        @Override
        public void onSensorChanged(android.hardware.SensorEvent e) {
            float gx = e.values[0], gy = e.values[1];
            int rot = getDisplay().getRotation();
            // canvas angle of the true horizon, landscape either way round
            double a = rot == android.view.Surface.ROTATION_270 ? Math.atan2(gy, -gx) : Math.atan2(-gy, gx);
            ui.setLevel((float) Math.toDegrees(a));
        }

        @Override
        public void onAccuracyChanged(android.hardware.Sensor s, int acc) {
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        // Returning from system settings after granting camera access: pick it up without
        // requiring a restart.
        if (!permitted && checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            permitted = true;
            if (engine != null) openCamera(engine);
        }
        android.hardware.SensorManager sm = getSystemService(android.hardware.SensorManager.class);
        android.hardware.Sensor g = sm == null ? null : sm.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY);
        if (g != null) sm.registerListener(level, g, android.hardware.SensorManager.SENSOR_DELAY_UI);
    }

    @Override
    protected void onPause() {
        super.onPause();
        android.hardware.SensorManager sm = getSystemService(android.hardware.SensorManager.class);
        if (sm != null) sm.unregisterListener(level);
    }

    /** Recording time left on the storage at the current bitrate, and the battery, every 5 s. */
    private final Runnable statusTick = new Runnable() {
        @Override
        public void run() {
            if (isDestroyed()) return;
            long free = new android.os.StatFs(android.os.Environment.getExternalStorageDirectory().getPath()).getAvailableBytes();
            int rate = setup != null ? setup.bitrate : (int) (Settings.BITS_PER_PIXEL[settings.bitrate]
                    * settings.size()[0] * settings.size()[1] * settings.fpsValue());
            int minutes = (int) (free * 8 / (rate + 256_000L) / 60);
            android.os.BatteryManager bm = getSystemService(android.os.BatteryManager.class);
            int pct = bm == null ? -1 : bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
            boolean chg = bm != null && bm.isCharging();
            storageMinutes = minutes;
            ui.setDeviceStatus(minutes, pct, chg);
            ui.postDelayed(this, 5000);
        }
    };

    /**
     * Leaving the app (gallery, home, screen off): Android takes the camera from background
     * apps, so stop cleanly here (a recording is stopped and saved) and rebuild on return.
     * With "record with screen off" a running take keeps the camera through the foreground
     * service; the preview is rebuilt when the activity comes back.
     */
    @Override
    protected void onStop() {
        super.onStop();
        if (isChangingConfigurations() || stopped) return;
        if (engine != null && engine.isRecording() && settings.screenOffRecord) {
            backgrounded = true;
            return;
        }
        stopped = true;
        switching = true;
        DiagLog.cleanExit();
        ui.setSwitching(formatLabel());
        Engine old = engine;
        lifecycle.execute(() -> old.release(2500));
    }

    @Override
    protected void onStart() {
        super.onStart();
        DiagLog.markRunning();
        if (backgrounded) {
            backgrounded = false;
            return;   // preview is reattached by the surface callbacks
        }
        if (stopped) {
            stopped = false;
            ui.setSwitching(formatLabel());
            // after the release queued in onStop has finished
            lifecycle.execute(() -> runOnUiThread(this::startEngine));
        }
    }

    @Override
    public void onBackPressed() {
        if (sheet.isOpen()) sheet.close();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(receiver);
        try {
            if (thermalListener != null) {
                getSystemService(android.os.PowerManager.class).removeThermalStatusListener(thermalListener);
            }
        } catch (Throwable ignored) {
        }
        RecordingService.stop(this);
        Engine e = engine;
        lifecycle.execute(() -> {
            e.release(2000);
        });
        lifecycle.shutdown();
        DiagLog.cleanExit();
        super.onDestroy();
    }
}
