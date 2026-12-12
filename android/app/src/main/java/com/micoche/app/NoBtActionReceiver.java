package com.micoche.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import org.json.JSONObject;

public class NoBtActionReceiver extends BroadcastReceiver {

    public static final String ACTION_CONFIRM_PARK = "com.micoche.app.ACTION_CONFIRM_NOBT_PARK";
    public static final String ACTION_DISMISS_PARK = "com.micoche.app.ACTION_DISMISS_NOBT_PARK";

    private static final String CHANNEL_ALERT_ID = "micoche_bt_alert";
    private static final int SAVED_NOTIF_ID = 4007;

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
        }
        if (ACTION_CONFIRM_PARK.equals(action)) {
            double lat = intent.getDoubleExtra("lat", 0);
            double lng = intent.getDoubleExtra("lng", 0);
            long ts = intent.getLongExtra("timestamp", System.currentTimeMillis());
            if (lat == 0 && lng == 0) return;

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
                AppLogger.log(context, "NoBtAction", "Usuario confirmó guardar plaza desde notificación");

                Intent broadcast = new Intent(CarBluetoothService.ACTION_AUTO_PARKED);
                broadcast.setPackage(context.getPackageName());
                broadcast.putExtra("spotJson", spot.toString());
                context.sendBroadcast(broadcast);

                showSavedNotification(context, nm);
            } catch (Exception ignored) {}
        }
    }

    private void showSavedNotification(Context context, NotificationManager nm) {
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ALERT_ID,
                    "Alertas de Aparcamiento",
                    NotificationManager.IMPORTANCE_HIGH
            );
            nm.createNotificationChannel(ch);
        }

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
}
