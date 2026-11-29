package com.micoche.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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

import org.json.JSONArray;
import org.json.JSONObject;

public class CarBluetoothService extends Service {

    public static final String PREFS_NAME = "MiCocheBTPrefs";
    public static final String KEY_ENABLED = "bt_enabled";
    public static final String KEY_MAC = "bt_mac";
    public static final String KEY_NAME = "bt_name";

    public static final String ACTION_AUTO_PARKED = "com.micoche.app.CAR_AUTO_PARKED";
    public static final String ACTION_AUTO_RECOVERED = "com.micoche.app.CAR_AUTO_RECOVERED";

    private static final String CHANNEL_MONITOR_ID = "micoche_bt_monitor";
    private static final String CHANNEL_ALERT_ID = "micoche_bt_alert";
    private static final int FOREGROUND_NOTIF_ID = 4001;
    private static final int PARKED_NOTIF_ID = 4002;
    private static final int RECOVERED_NOTIF_ID = 4003;

    private BroadcastReceiver btReceiver;
    private boolean receiverRegistered = false;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(KEY_ENABLED, false);
        String targetName = prefs.getString(KEY_NAME, "Coche");

        if (!enabled) {
            stopSelf();
            return START_NOT_STICKY;
        }

        Notification notif = buildMonitorNotification(targetName);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                FOREGROUND_NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION | ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            );
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(FOREGROUND_NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(FOREGROUND_NOTIF_ID, notif);
        }

        registerBluetoothReceiver();
        return START_STICKY;
    }

    private void registerBluetoothReceiver() {
        if (receiverRegistered) return;

        btReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                String action = intent.getAction();
                if (action == null) return;

                BluetoothDevice device = null;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                } else {
                    device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                }
                if (device == null) return;

                SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                String targetMac = prefs.getString(KEY_MAC, "");
                String targetName = prefs.getString(KEY_NAME, "tu coche");

                if (targetMac.isEmpty() || !targetMac.equalsIgnoreCase(device.getAddress())) {
                    return;
                }

                if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
                    // Coche apagado -> Guardar aparcamiento automático
                    captureAndSaveParkingLocation(targetName);
                } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                    // Coche encendido y conectado de nuevo -> Liberar plaza inmediatamente
                    handleBluetoothReconnected(targetName);
                }
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(btReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(btReceiver, filter);
        }
        receiverRegistered = true;
    }

    private void captureAndSaveParkingLocation(final String deviceName) {
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!hasFine && !hasCoarse) return;

        final LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;

        final Location bestLast = getBestLastKnownLocation(lm);
        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] handled = {false};

        final LocationListener singleListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                if (handled[0]) return;
                handled[0] = true;
                try { lm.removeUpdates(this); } catch (Exception ignored) {}
                persistSpotAndNotify(location, deviceName);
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
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0, 0f, singleListener, Looper.getMainLooper());
            } else if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0, 0f, singleListener, Looper.getMainLooper());
            }
        } catch (Exception ignored) {}

        // Timeout de seguridad de 6 segundos
        handler.postDelayed(() -> {
            if (!handled[0]) {
                handled[0] = true;
                try { lm.removeUpdates(singleListener); } catch (Exception ignored) {}
                if (bestLast != null) {
                    persistSpotAndNotify(bestLast, deviceName);
                }
            }
        }, 6000);
    }

    private Location getBestLastKnownLocation(LocationManager lm) {
        Location best = null;
        try {
            Location gps = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            Location net = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (gps != null && net != null) {
                best = gps.getTime() >= net.getTime() ? gps : net;
            } else {
                best = gps != null ? gps : net;
            }
        } catch (SecurityException ignored) {}
        return best;
    }

    private void persistSpotAndNotify(Location loc, String deviceName) {
        try {
            long now = System.currentTimeMillis();
            JSONObject spot = new JSONObject();
            spot.put("lat", loc.getLatitude());
            spot.put("lng", loc.getLongitude());
            spot.put("timestamp", now);
            spot.put("address", "Aparcado vía Bluetooth (" + deviceName + ")");
            spot.put("floor", "0");
            spot.put("spot", "");
            spot.put("note", "Guardado automático al apagar " + deviceName);
            spot.put("photoId", "photo_" + now);
            spot.put("meterEndTimestamp", JSONObject.NULL);
            spot.put("meterDurationMs", JSONObject.NULL);
            spot.put("autoBluetooth", true);

            SharedPreferences capPrefs = getSharedPreferences("CapacitorStorage", MODE_PRIVATE);
            capPrefs.edit().putString("micoche_active_spot", spot.toString()).apply();

            showParkedNotification(deviceName);

            Intent broadcast = new Intent(ACTION_AUTO_PARKED);
            broadcast.setPackage(getPackageName());
            broadcast.putExtra("spotJson", spot.toString());
            sendBroadcast(broadcast);
        } catch (Exception ignored) {}
    }

    private void handleBluetoothReconnected(String deviceName) {
        try {
            SharedPreferences capPrefs = getSharedPreferences("CapacitorStorage", MODE_PRIVATE);
            String spotJsonStr = capPrefs.getString("micoche_active_spot", null);
            if (spotJsonStr == null || spotJsonStr.trim().isEmpty() || "null".equals(spotJsonStr)) {
                return; // No hay plaza que liberar
            }

            JSONObject spot = new JSONObject(spotJsonStr);
            archiveSpotInCapacitorStorage(capPrefs, spot);
            capPrefs.edit().remove("micoche_active_spot").apply();

            showRecoveredNotification("Bluetooth reconectado (" + deviceName + ")");

            Intent broadcast = new Intent(ACTION_AUTO_RECOVERED);
            broadcast.setPackage(getPackageName());
            broadcast.putExtra("reason", "bluetooth_reconnected");
            sendBroadcast(broadcast);
        } catch (Exception ignored) {}
    }

    private void archiveSpotInCapacitorStorage(SharedPreferences capPrefs, JSONObject spot) {
        try {
            String historyStr = capPrefs.getString("micoche_spot_history", "[]");
            JSONArray history = new JSONArray(historyStr);
            spot.put("archivedAt", System.currentTimeMillis());

            JSONArray newHistory = new JSONArray();
            newHistory.put(spot);
            for (int i = 0; i < history.length() && newHistory.length() < 3; i++) {
                newHistory.put(history.get(i));
            }
            capPrefs.edit().putString("micoche_spot_history", newHistory.toString()).apply();
        } catch (Exception ignored) {}
    }

    private void createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;

            NotificationChannel monitor = new NotificationChannel(
                CHANNEL_MONITOR_ID,
                "Detección Bluetooth Coche",
                NotificationManager.IMPORTANCE_LOW
            );
            monitor.setDescription("Mantiene activa la detección automática al apagar el coche.");
            nm.createNotificationChannel(monitor);

            NotificationChannel alert = new NotificationChannel(
                CHANNEL_ALERT_ID,
                "Aparcamiento Automático",
                NotificationManager.IMPORTANCE_HIGH
            );
            alert.setDescription("Avisa cuando MiCoche guarda o libera la ubicación.");
            nm.createNotificationChannel(alert);
        }
    }

    private Notification buildMonitorNotification(String deviceName) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        return new NotificationCompat.Builder(this, CHANNEL_MONITOR_ID)
            .setContentTitle("MiCoche · Bluetooth activo")
            .setContentText("Supervisando conexión con " + deviceName)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi)
            .setOngoing(true)
            .build();
    }

    private void showParkedNotification(String deviceName) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.LOCATION_SERVICE);
        if (nm == null) return;
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
            this, 1, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification notif = new NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
            .setContentTitle("🚗 MiCoche - ¡Ubicación guardada!")
            .setContentText("Aparcamiento registrado automáticamente al desconectarse de " + deviceName)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build();
        nm.notify(PARKED_NOTIF_ID, notif);
    }

    private void showRecoveredNotification(String reason) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.LOCATION_SERVICE);
        if (nm == null) return;
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
            this, 2, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification notif = new NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
            .setContentTitle("🚗 MiCoche - ¡Coche recuperado!")
            .setContentText("Plaza liberada automáticamente (" + reason + "). ¡Buen viaje!")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build();
        nm.notify(RECOVERED_NOTIF_ID, notif);
    }

    @Override
    public void onDestroy() {
        if (receiverRegistered && btReceiver != null) {
            try { unregisterReceiver(btReceiver); } catch (Exception ignored) {}
            receiverRegistered = false;
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
