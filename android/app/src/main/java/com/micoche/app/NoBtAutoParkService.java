package com.micoche.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

public class NoBtAutoParkService extends Service {

    public static final String KEY_NOBT_ENABLED = "nobt_enabled";

    private static final String CHANNEL_MONITOR_ID = "micoche_nobt_monitor";
    private static final String CHANNEL_PROMPT_ID = "micoche_nobt_prompt";
    private static final int FOREGROUND_NOTIF_ID = 4005;
    public static final int PROMPT_NOTIF_ID = 4006;

    private static final long STOP_CONFIRM_MS = 10000L;
    private static final long GPS_LOSS_STOP_MS = 15000L;
    private static final long PROMPT_COOLDOWN_MS = 180000L;
    private static final long CHECK_INTERVAL_MS = 5000L;

    private LocationListener gpsListener;
    private LocationListener netListener;
    private boolean monitoring = false;

    private Location lastValidFix = null;
    private Location lastReliableLocation = null;
    private long lastGpsFixMs = 0L;
    private int drivingReadings = 0;
    private boolean isDriving = false;
    private long stopDetectedSinceMs = 0L;
    private long lastPromptMs = 0L;

    private final Handler checkHandler = new Handler(Looper.getMainLooper());
    private final Runnable stopCheckRunnable = new Runnable() {
        @Override
        public void run() {
            if (!monitoring) return;
            evaluateStopTimeout();
            if (isDriving) {
                checkHandler.postDelayed(this, CHECK_INTERVAL_MS);
            }
        }
    };

    public static boolean isEnabled(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(CarBluetoothService.PREFS_NAME, MODE_PRIVATE);
        return prefs.getBoolean(KEY_NOBT_ENABLED, false);
    }

    public static void startIfEnabled(Context context) {
        if (!isEnabled(context)) return;
        boolean hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!hasFine) return;

        Intent intent = new Intent(context, NoBtAutoParkService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception ignored) {}
    }

    public static void stopService(Context context) {
        try {
            context.stopService(new Intent(context, NoBtAutoParkService.class));
        } catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!isEnabled(this)) {
            stopLocationUpdates();
            stopSelf();
            return START_NOT_STICKY;
        }

        Notification notif = buildMonitorNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(FOREGROUND_NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(FOREGROUND_NOTIF_ID, notif);
        }

        startLocationUpdates();
        AppLogger.log(this, "NoBtAutoPark", "Servicio iniciado (esperando conducción >= 20 km/h)");
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopLocationUpdates();
        checkHandler.removeCallbacks(stopCheckRunnable);
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private boolean hasActiveSpot() {
        try {
            SharedPreferences capPrefs = getSharedPreferences("CapacitorStorage", MODE_PRIVATE);
            String raw = capPrefs.getString("micoche_active_spot", null);
            return raw != null && !raw.trim().isEmpty() && !"null".equals(raw);
        } catch (Exception e) {
            return false;
        }
    }

    private void startLocationUpdates() {
        if (monitoring) return;
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!hasFine) {
            stopSelf();
            return;
        }

        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            stopSelf();
            return;
        }

        gpsListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                evaluateLocation(location);
            }
            @Override
            public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override
            public void onProviderEnabled(@NonNull String provider) {}
            @Override
            public void onProviderDisabled(@NonNull String provider) {}
        };

        netListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                evaluateLocation(location);
            }
            @Override
            public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override
            public void onProviderEnabled(@NonNull String provider) {}
            @Override
            public void onProviderDisabled(@NonNull String provider) {}
        };

        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 8000L, 10f, gpsListener, Looper.getMainLooper());
                monitoring = true;
            }
        } catch (SecurityException ignored) {}

        try {
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 30000L, 25f, netListener, Looper.getMainLooper());
                monitoring = true;
            }
        } catch (SecurityException ignored) {}

        if (!monitoring) {
            stopSelf();
        }
    }

    private void stopLocationUpdates() {
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm != null) {
            if (gpsListener != null) {
                try { lm.removeUpdates(gpsListener); } catch (Exception ignored) {}
            }
            if (netListener != null) {
                try { lm.removeUpdates(netListener); } catch (Exception ignored) {}
            }
        }
        monitoring = false;
    }

    private boolean isCarBtConnectedOrRecent() {
        try {
            SharedPreferences prefs = getSharedPreferences(CarBluetoothService.PREFS_NAME, MODE_PRIVATE);
            if (!prefs.getBoolean(CarBluetoothService.KEY_ENABLED, false)) return false;
            if (prefs.getBoolean(CarBluetoothService.KEY_CONNECTED, false)) return true;
            long lastBtEvent = prefs.getLong(CarBluetoothService.KEY_LAST_BT_EVENT_MS, 0L);
            return lastBtEvent > 0L && (System.currentTimeMillis() - lastBtEvent) < 30000L;
        } catch (Exception e) {
            return false;
        }
    }

    private void evaluateLocation(Location loc) {
        if (hasActiveSpot() || isCarBtConnectedOrRecent()) {
            resetDrivingState();
            return;
        }

        float accuracy = loc.hasAccuracy() ? loc.getAccuracy() : 30f;
        boolean hasReliableAccuracy = accuracy <= 65f;
        long now = System.currentTimeMillis();

        if (accuracy <= 50f) {
            lastReliableLocation = loc;
            lastGpsFixMs = now;
        }

        float effectiveSpeed = -1f;
        if (loc.hasSpeed() && loc.getSpeed() > 0.5f) {
            effectiveSpeed = loc.getSpeed();
        } else if (lastValidFix != null && accuracy <= 45f && (!lastValidFix.hasAccuracy() || lastValidFix.getAccuracy() <= 45f)) {
            float deltaSec = (loc.getTime() - lastValidFix.getTime()) / 1000f;
            if (deltaSec >= 1.5f && deltaSec <= 45f) {
                float deltaDist = lastValidFix.distanceTo(loc);
                effectiveSpeed = deltaDist >= 10f ? (deltaDist / deltaSec) : 0f;
            }
        }
        if (accuracy <= 50f) {
            lastValidFix = loc;
        }

        if (!hasReliableAccuracy) return;

        if (!isDriving) {
            if (effectiveSpeed >= 5.5f) {
                drivingReadings++;
                if (drivingReadings >= 2) {
                    isDriving = true;
                    stopDetectedSinceMs = 0L;
                    AppLogger.log(this, "NoBtAutoPark", String.format(java.util.Locale.US,
                        "Conducción detectada: speed=%.1fm/s acc=%.0fm", effectiveSpeed, accuracy));
                    checkHandler.removeCallbacks(stopCheckRunnable);
                    checkHandler.postDelayed(stopCheckRunnable, CHECK_INTERVAL_MS);
                }
            } else if (effectiveSpeed >= 0f && effectiveSpeed < 3.5f) {
                drivingReadings = 0;
            }
        } else {
            if (effectiveSpeed >= 3.0f) {
                stopDetectedSinceMs = 0L;
            } else if (effectiveSpeed >= 0f && effectiveSpeed < 1.5f) {
                if (stopDetectedSinceMs == 0L) {
                    stopDetectedSinceMs = now;
                }
                evaluateStopTimeout();
            }
        }
    }

    private void evaluateStopTimeout() {
        if (!isDriving || lastReliableLocation == null) return;
        if (hasActiveSpot()) {
            resetDrivingState();
            return;
        }

        long now = System.currentTimeMillis();
        boolean stoppedLongEnough = stopDetectedSinceMs > 0L && (now - stopDetectedSinceMs >= STOP_CONFIRM_MS);
        boolean gpsLostAfterDriving = lastGpsFixMs > 0L && (now - lastGpsFixMs >= GPS_LOSS_STOP_MS);

        if ((stoppedLongEnough || gpsLostAfterDriving) && (now - lastPromptMs >= PROMPT_COOLDOWN_MS)) {
            Location candidate = lastReliableLocation;
            float candAcc = candidate.hasAccuracy() ? candidate.getAccuracy() : -1f;
            AppLogger.log(this, "NoBtAutoPark", String.format(java.util.Locale.US,
                "Parada tras conducir -> notificación 1-toque (stopped=%s gpsLost=%s acc=%.0fm)",
                String.valueOf(stoppedLongEnough), String.valueOf(gpsLostAfterDriving), candAcc));
            lastPromptMs = now;
            resetDrivingState();
            showConfirmParkNotification(candidate);
        }
    }

    private void resetDrivingState() {
        isDriving = false;
        drivingReadings = 0;
        stopDetectedSinceMs = 0L;
        checkHandler.removeCallbacks(stopCheckRunnable);
    }

    private void showConfirmParkNotification(Location loc) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        Intent confirmIntent = new Intent(this, NoBtActionReceiver.class);
        confirmIntent.setAction(NoBtActionReceiver.ACTION_CONFIRM_PARK);
        confirmIntent.putExtra("lat", loc.getLatitude());
        confirmIntent.putExtra("lng", loc.getLongitude());
        confirmIntent.putExtra("timestamp", System.currentTimeMillis());
        PendingIntent confirmPi = PendingIntent.getBroadcast(
                this, 41, confirmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent dismissIntent = new Intent(this, NoBtActionReceiver.class);
        dismissIntent.setAction(NoBtActionReceiver.ACTION_DISMISS_PARK);
        PendingIntent dismissPi = PendingIntent.getBroadcast(
                this, 42, dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent openConfirmIntent = new Intent(this, NoBtActionReceiver.class);
        openConfirmIntent.setAction(NoBtActionReceiver.ACTION_CONFIRM_PARK);
        openConfirmIntent.putExtra("lat", loc.getLatitude());
        openConfirmIntent.putExtra("lng", loc.getLongitude());
        openConfirmIntent.putExtra("timestamp", System.currentTimeMillis());
        openConfirmIntent.putExtra("openApp", true);
        PendingIntent openPi = PendingIntent.getBroadcast(
                this, 43, openConfirmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_PROMPT_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("🚗 ¿Has aparcado aquí?")
                .setContentText("Toca esta notificación o \"Guardar plaza\" para registrar el coche.")
                .setStyle(new NotificationCompat.BigTextStyle()
                        .bigText("Se detectó una parada tras conducir. Toca la notificación o pulsa \"Guardar plaza\" para registrar la ubicación."))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                .setAutoCancel(true)
                .setContentIntent(openPi)
                .addAction(0, "✅ Guardar plaza", confirmPi)
                .addAction(0, "❌ Descartar", dismissPi);

        nm.notify(PROMPT_NOTIF_ID, builder.build());
    }

    private Notification buildMonitorNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 40, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_MONITOR_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("MiCoche · Auto-aparcado sin BT activo")
                .setContentText("Detectando paradas tras conducir para sugerirte guardar plaza.")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setContentIntent(pi)
                .build();
    }

    private void createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            NotificationChannel monitorChannel = new NotificationChannel(
                    CHANNEL_MONITOR_ID,
                    "Detección sin Bluetooth",
                    NotificationManager.IMPORTANCE_MIN
            );
            monitorChannel.setShowBadge(false);
            nm.createNotificationChannel(monitorChannel);

            NotificationChannel promptChannel = new NotificationChannel(
                    CHANNEL_PROMPT_ID,
                    "Confirmación de aparcamiento",
                    NotificationManager.IMPORTANCE_HIGH
            );
            promptChannel.enableVibration(true);
            nm.createNotificationChannel(promptChannel);
        }
    }
}
