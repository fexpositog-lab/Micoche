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
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

/**
 * Servicio nativo ligero de ubicación en segundo plano (sin Play Services).
 * Permanece activo ÚNICAMENTE mientras exista un aparcamiento guardado ("micoche_active_spot")
 * para liberar la plaza automáticamente al detectar circulación (>= 20 km/h) con la app cerrada.
 */
public class ParkingMonitorService extends Service {

    private static final String CHANNEL_MONITOR_ID = "micoche_parking_monitor";
    private static final String CHANNEL_ALERT_ID = "micoche_bt_alert";
    private static final int FOREGROUND_NOTIF_ID = 4101;
    private static final int RELEASED_NOTIF_ID = 4102;

    private LocationListener gpsListener;
    private LocationListener netListener;
    private boolean monitoring = false;

    private Location lastValidFix = null;
    private int speedConsecutiveCount = 0;
    private long lastSpeedReadingMs = 0L;
    private boolean hasWalkedAway = false;
    private boolean carArrivalDetected = false;
    private long trackedSpotTimestamp = 0L;

    public static void startIfSpotActive(Context context) {
        try {
            if (CarBluetoothService.isEffective(context)) {
                stopMonitoring(context);
                return;
            }
            SharedPreferences capPrefs = context.getSharedPreferences("CapacitorStorage", MODE_PRIVATE);
            String spotStr = capPrefs.getString("micoche_active_spot", null);
            if (spotStr == null || spotStr.trim().isEmpty() || "null".equals(spotStr)) {
                return;
            }
            boolean hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            boolean hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            if (!hasFine && !hasCoarse) return;

            Intent intent = new Intent(context, ParkingMonitorService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception ignored) {}
    }

    public static void stopMonitoring(Context context) {
        try {
            context.stopService(new Intent(context, ParkingMonitorService.class));
        } catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (CarBluetoothService.isEffective(this)) {
            AppLogger.log(this, "ParkingMonitor", "Auto-BT efectivo (BT encendido): liberación GPS desactivada");
            stopLocationUpdates();
            stopSelf();
            return START_NOT_STICKY;
        }
        JSONObject spot = readActiveSpot();
        if (spot == null) {
            AppLogger.log(this, "ParkingMonitor", "onStartCommand: sin plaza activa, deteniendo");
            stopLocationUpdates();
            stopSelf();
            return START_NOT_STICKY;
        }
        AppLogger.log(this, "ParkingMonitor", "Servicio iniciado para plaza activa");

        long spotTs = spot.optLong("timestamp", 0L);
        if (spotTs != trackedSpotTimestamp) {
            trackedSpotTimestamp = spotTs;
            lastValidFix = null;
            speedConsecutiveCount = 0;
            lastSpeedReadingMs = 0L;
            hasWalkedAway = false;
            carArrivalDetected = false;
        }

        Notification notif = buildMonitorNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(FOREGROUND_NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(FOREGROUND_NOTIF_ID, notif);
        }

        startLocationUpdates();
        return START_STICKY;
    }

    private JSONObject readActiveSpot() {
        try {
            SharedPreferences capPrefs = getSharedPreferences("CapacitorStorage", MODE_PRIVATE);
            String spotStr = capPrefs.getString("micoche_active_spot", null);
            if (spotStr == null || spotStr.trim().isEmpty() || "null".equals(spotStr)) {
                return null;
            }
            return new JSONObject(spotStr);
        } catch (Exception e) {
            return null;
        }
    }

    private void startLocationUpdates() {
        if (monitoring) return;
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!hasFine && !hasCoarse) {
            stopSelf();
            return;
        }

        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            stopSelf();
            return;
        }

        gpsListener = new LocationListener() {
            @Override public void onLocationChanged(@NonNull Location loc) { evaluateLocation(loc); }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(@NonNull String provider) {}
            @Override public void onProviderDisabled(@NonNull String provider) {}
        };

        netListener = new LocationListener() {
            @Override public void onLocationChanged(@NonNull Location loc) { evaluateLocation(loc); }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(@NonNull String provider) {}
            @Override public void onProviderDisabled(@NonNull String provider) {}
        };

        try {
            if (hasFine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 12000L, 15f, gpsListener, Looper.getMainLooper());
                monitoring = true;
            }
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

    private void evaluateLocation(Location loc) {
        JSONObject spot = readActiveSpot();
        if (spot == null) {
            stopLocationUpdates();
            stopSelf();
            return;
        }

        double spotLat = spot.optDouble("lat", 0);
        double spotLng = spot.optDouble("lng", 0);
        long spotTs = spot.optLong("timestamp", 0L);
        if (spotLat == 0 && spotLng == 0) return;

        float accuracy = loc.hasAccuracy() ? loc.getAccuracy() : 30f;
        boolean hasReliableAccuracy = accuracy <= 65f;

        float[] results = new float[1];
        Location.distanceBetween(loc.getLatitude(), loc.getLongitude(), spotLat, spotLng, results);
        float dist = results[0];
        long elapsedMs = System.currentTimeMillis() - spotTs;

        // Calcular velocidad efectiva (m/s)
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

        // Seguimiento de alejamiento a pie y retorno (GPS preciso <= 30m)
        if (elapsedMs > 60000L && dist > 40f && hasReliableAccuracy) {
            hasWalkedAway = true;
        }
        boolean isPreciseGpsFix = LocationManager.GPS_PROVIDER.equals(loc.getProvider()) && accuracy <= 30f;
        if ((hasWalkedAway || elapsedMs > 120000L) && isPreciseGpsFix && dist <= 35f) {
            carArrivalDetected = true;
        }

        // Detección de vehículo en marcha (>= 20 km/h = 5.5 m/s)
        // Zona de salida ampliada a 300m. Si Lectura #1 ocurrió dentro (<=300m),
        // la Lectura #2 en <=60s puede completar la liberación aunque ya haya rebasado los 300m.
        long nowMs = System.currentTimeMillis();
        if (speedConsecutiveCount > 0 && (nowMs - lastSpeedReadingMs) > 90000L) {
            speedConsecutiveCount = 0;
        }
        if (elapsedMs > 15000L && dist > 35f && hasReliableAccuracy) {
            boolean startedNearCar = speedConsecutiveCount >= 1 && (nowMs - lastSpeedReadingMs) <= 60000L;
            boolean nearCarOrReturned = carArrivalDetected || dist <= 300f || startedNearCar;
            if (!nearCarOrReturned) {
                if (speedConsecutiveCount > 0 || effectiveSpeed >= 5.5f) {
                    AppLogger.log(this, "ParkingMonitor", String.format(java.util.Locale.US,
                        "Velocidad ignorada fuera de zona (>300m): dist=%.0fm speed=%.1fm/s acc=%.0fm",
                        dist, effectiveSpeed, accuracy));
                }
                speedConsecutiveCount = 0;
            } else if (effectiveSpeed >= 5.5f) {
                speedConsecutiveCount++;
                lastSpeedReadingMs = nowMs;
                AppLogger.log(this, "ParkingMonitor", String.format(java.util.Locale.US,
                    "Lectura conducción #%d: dist=%.0fm speed=%.1fm/s acc=%.0fm arrival=%s",
                    speedConsecutiveCount, dist, effectiveSpeed, accuracy, String.valueOf(carArrivalDetected)));
            } else if (effectiveSpeed >= 0f && effectiveSpeed < 4.0f) {
                speedConsecutiveCount = 0;
            }

            if (nearCarOrReturned && speedConsecutiveCount >= 2) {
                AppLogger.log(this, "ParkingMonitor", String.format(java.util.Locale.US,
                    "Liberando plaza en segundo plano: dist=%.0fm speed=%.1fm/s count=%d arrival=%s",
                    dist, effectiveSpeed, speedConsecutiveCount, String.valueOf(carArrivalDetected)));
                releaseSpotFromBackground(spot);
            }
        }
    }

    private void releaseSpotFromBackground(JSONObject spot) {
        try {
            SharedPreferences capPrefs = getSharedPreferences("CapacitorStorage", MODE_PRIVATE);
            CarBluetoothService.archiveSpotInCapacitorStorage(capPrefs, spot);
            capPrefs.edit().remove("micoche_active_spot").apply();

            showReleasedNotification();

            Intent broadcast = new Intent(CarBluetoothService.ACTION_AUTO_RECOVERED);
            broadcast.setPackage(getPackageName());
            broadcast.putExtra("reason", "driving_detected");
            sendBroadcast(broadcast);
        } catch (Exception ignored) {}

        stopLocationUpdates();
        NoBtAutoParkService.startIfEnabled(this);
        stopSelf();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            NotificationChannel ch = new NotificationChannel(
                CHANNEL_MONITOR_ID,
                "Supervisión de Aparcamiento",
                NotificationManager.IMPORTANCE_LOW
            );
            ch.setDescription("Activa solo mientras hay un coche aparcado para liberar la plaza al conducir.");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);

            NotificationChannel alert = new NotificationChannel(
                CHANNEL_ALERT_ID,
                "Aparcamiento Automático",
                NotificationManager.IMPORTANCE_HIGH
            );
            nm.createNotificationChannel(alert);
        }
    }

    private Notification buildMonitorNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
            this, 10, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        return new NotificationCompat.Builder(this, CHANNEL_MONITOR_ID)
            .setContentTitle("MiCoche · Aparcamiento activo")
            .setContentText("Se liberará automáticamente cuando empieces a circular")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi)
            .setOngoing(true)
            .setSilent(true)
            .build();
    }

    private void showReleasedNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
            this, 11, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification notif = new NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
            .setContentTitle("🚗 MiCoche - ¡Plaza liberada!")
            .setContentText("Coche en marcha detectado automáticamente. ¡Buen viaje!")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build();
        nm.notify(RELEASED_NOTIF_ID, notif);
    }

    @Override
    public void onDestroy() {
        stopLocationUpdates();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
