package com.micoche.app;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.util.Locale;

public class NoBtActionReceiver extends BroadcastReceiver {

    public static final String ACTION_CONFIRM_PARK = "com.micoche.app.ACTION_CONFIRM_NOBT_PARK";
    public static final String ACTION_DISMISS_PARK = "com.micoche.app.ACTION_DISMISS_NOBT_PARK";

    private static final String CHANNEL_ALERT_ID = "micoche_bt_alert";
    private static final int SAVED_NOTIF_ID = 4007;
    private static final float MAX_CONFIRM_DISTANCE_M = 80f;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(NoBtAutoParkService.PROMPT_NOTIF_ID);
        }

        if (ACTION_DISMISS_PARK.equals(action)) {
            AppLogger.log(context, "NoBtAction", "Usuario descartó notificación de aparcamiento");
            return;
        }

        if (ACTION_CONFIRM_PARK.equals(action)) {
            double lat = intent.getDoubleExtra("lat", 0);
            double lng = intent.getDoubleExtra("lng", 0);
            long ts = intent.getLongExtra("timestamp", System.currentTimeMillis());
            boolean openApp = intent.getBooleanExtra("openApp", false);
            if (lat == 0 && lng == 0) return;

            // Premisa: comprobar si el móvil tiene una ubicación reciente y sigue junto a la parada (<= 80m)
            Location freshLoc = getRecentAccurateLocation(context);
            if (freshLoc != null) {
                float[] results = new float[1];
                Location.distanceBetween(lat, lng, freshLoc.getLatitude(), freshLoc.getLongitude(), results);
                float distToPhone = results[0];
                if (distToPhone > MAX_CONFIRM_DISTANCE_M) {
                    AppLogger.log(context, "NoBtAction", String.format(Locale.US,
                            "Confirmación rechazada: móvil a %.0fm del punto de parada (>80m)", distToPhone));
                    showTooFarNotification(context, nm);
                    if (openApp) {
                        launchMainActivity(context);
                    }
                    return;
                }
                if (distToPhone <= 25f) {
                    lat = freshLoc.getLatitude();
                    lng = freshLoc.getLongitude();
                }
            }

            try {
                JSONObject spot = new JSONObject();
                spot.put("lat", lat);
                spot.put("lng", lng);
                spot.put("timestamp", ts);
                spot.put("address", "Aparcado (Auto Sin-BT)");
                spot.put("floor", "0");
                spot.put("spot", "");
                spot.put("note", "Guardado al confirmar parada tras circular");
                spot.put("photoId", "photo_" + ts);
                spot.put("meterEndTimestamp", JSONObject.NULL);
                spot.put("meterDurationMs", JSONObject.NULL);
                spot.put("autoNoBt", true);

                SharedPreferences capPrefs = context.getSharedPreferences("CapacitorStorage", Context.MODE_PRIVATE);
                capPrefs.edit().putString("micoche_active_spot", spot.toString()).apply();

                ParkingMonitorService.startIfSpotActive(context);
                AppLogger.log(context, "NoBtAction", "Usuario confirmó guardar plaza desde notificación (openApp=" + openApp + ")");

                Intent broadcast = new Intent(CarBluetoothService.ACTION_AUTO_PARKED);
                broadcast.setPackage(context.getPackageName());
                broadcast.putExtra("spotJson", spot.toString());
                context.sendBroadcast(broadcast);

                showSavedNotification(context, nm);
                if (openApp) {
                    launchMainActivity(context);
                }
            } catch (Exception ignored) {}
        }
    }

    private Location getRecentAccurateLocation(Context context) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        try {
            LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return null;
            Location gps = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            Location net = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            Location best = null;
            if (gps != null && net != null) {
                best = gps.getTime() >= net.getTime() ? gps : net;
            } else {
                best = gps != null ? gps : net;
            }
            if (best == null) return null;
            long ageMs = System.currentTimeMillis() - best.getTime();
            float acc = best.hasAccuracy() ? best.getAccuracy() : 999f;
            if (ageMs <= 120000L && acc <= 50f) {
                return best;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void launchMainActivity(Context context) {
        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        context.startActivity(openIntent);
    }

    private void showTooFarNotification(Context context, NotificationManager nm) {
        if (nm == null) return;
        ensureAlertChannel(nm);
        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                context, 45, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ALERT_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("⚠️ Ubicación cambiada (>80 m)")
                .setContentText("Ya te alejaste de la parada. Abre MiCoche para aparcar en tu posición actual.")
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pi);

        nm.notify(SAVED_NOTIF_ID, builder.build());
    }

    private void showSavedNotification(Context context, NotificationManager nm) {
        if (nm == null) return;
        ensureAlertChannel(nm);

        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                context, 44, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ALERT_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("📍 Plaza guardada")
                .setContentText("Ubicación registrada correctamente tras confirmar la parada.")
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(pi);

        nm.notify(SAVED_NOTIF_ID, builder.build());
    }

    private void ensureAlertChannel(NotificationManager nm) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ALERT_ID,
                    "Alertas de Aparcamiento",
                    NotificationManager.IMPORTANCE_HIGH
            );
            nm.createNotificationChannel(ch);
        }
    }
}
