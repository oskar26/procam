package dev.procam.proto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

/**
 * Keeps a long recording alive while the activity is stopped (screen off, home, lock screen).
 * A foreground service is what lets Android keep camera and microphone access in the background;
 * the partial wake lock keeps the encoder running with the display off.
 */
public final class RecordingService extends Service {
    private static final String TAG = "PROCAM";
    private static final String CHANNEL = "recording";
    private static final int NOTIFICATION_ID = 7;

    static final String ACTION_START = "dev.procam.proto.RECORDING_START";
    static final String ACTION_STOP = "dev.procam.proto.RECORDING_STOP";
    private static final String ACTION_STOP_TAKE = "dev.procam.proto.RECORDING_STOP_TAKE";

    private PowerManager.WakeLock wake;

    static void start(Context c) {
        try {
            Intent i = new Intent(c, RecordingService.class).setAction(ACTION_START);
            c.startForegroundService(i);
        } catch (Exception e) {
            // e.g. background start restriction; the recording itself can still continue in the
            // foreground while no service is allowed.
            Log.w(TAG, "recording service start: " + e);
        }
    }

    static void stop(Context c) {
        try {
            c.stopService(new Intent(c, RecordingService.class));
        } catch (Exception e) {
            Log.w(TAG, "recording service stop: " + e);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Recording",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Recording in the background");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm != null) {
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ProCam:recording");
            wake.setReferenceCounted(false);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_STOP_TAKE.equals(action)) {
            sendBroadcast(new Intent(MainActivity.ACTION_RECORD)
                    .setPackage(getPackageName()).putExtra("on", false));
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, notification());
        if (wake != null && !wake.isHeld()) wake.acquire();
        return START_NOT_STICKY;
    }

    private Notification notification() {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, RecordingService.class).setAction(ACTION_STOP_TAKE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("ProCam is recording")
                .setContentText("Tap to return to the camera")
                .setContentIntent(pi)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stop)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .build();
    }

    @Override
    public void onDestroy() {
        if (wake != null && wake.isHeld()) wake.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
