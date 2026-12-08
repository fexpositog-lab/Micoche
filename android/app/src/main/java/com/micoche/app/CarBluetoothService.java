package com.micoche.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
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

import java.util.LinkedList;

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

    private static final long EVENT_DEBOUNCE_MS = 5000L;
    private static final int MAX_RECENT_LOCATIONS = 5;

    private BroadcastReceiver btReceiver;
    private boolean receiverRegistered = false;
    private long lastDisconnectHandledMs = 0L;
    private long lastConnectHandledMs = 0L;

    // Buffer de últimas ubicaciones válidas mientras el coche está conectado
    private final LinkedList<Location> recentCarLocations = new LinkedList<>();
    private LocationListener passiveCarListener;
    private boolean trackingCarLocation = false;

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
            stopCarLocationBuffer();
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
        startCarLocationBufferIfConnected();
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

                BluetoothDevice device = getDeviceFromIntent(intent);
                if (device == null) return;

                SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                String targetMac = prefs.getString(KEY_MAC, "");
                String targetName = prefs.getString(KEY_NAME, "tu coche");

                if (targetMac.isEmpty() || !targetMac.equalsIgnoreCase(device.getAddress())) {
                    return;
                }

                long now = System.currentTimeMillis();

                if (BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(action)
                    || BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
                    int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                    int prevState = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1);

                    if (state == BluetoothProfile.STATE_CONNECTED) {
                        if (now - lastConnectHandledMs > EVENT_DEBOUNCE_MS) {
                            lastConnectHandledMs = now;
                            startCarLocationBuffer();
                            handleBluetoothReconnected(targetName);
                        }
                    } else if (state == BluetoothProfile.STATE_DISCONNECTED && prevState == BluetoothProfile.STATE_CONNECTED) {
                        if (now - lastDisconnectHandledMs > EVENT_DEBOUNCE_MS) {
                            lastDisconnectHandledMs = now;
                            stopCarLocationBuffer();
                            captureAndSaveParkingLocation(targetName);
                        }
                    }
                    return;
                }

                if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
                    if (now - lastDisconnectHandledMs > EVENT_DEBOUNCE_MS) {
                        lastDisconnectHandledMs = now;
                        stopCarLocationBuffer();
                        captureAndSaveParkingLocation(targetName);
                    }
                } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                    if (now - lastConnectHandledMs > EVENT_DEBOUNCE_MS) {
                        lastConnectHandledMs = now;
                        startCarLocationBuffer();
                        handleBluetoothReconnected(targetName);
                    }
                }
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        filter.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(btReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(btReceiver, filter);
        }
        receiverRegistered = true;
    }

    @SuppressWarnings("deprecation")
    private BluetoothDevice getDeviceFromIntent(Intent intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        }
        return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }

    private void startCarLocationBufferIfConnected() {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null || !adapter.isEnabled()) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            int headsetState = adapter.getProfileConnectionState(BluetoothProfile.HEADSET);
            int a2dpState = adapter.getProfileConnectionState(BluetoothProfile.A2DP);
            if (headsetState == BluetoothProfile.STATE_CONNECTED || a2dpState == BluetoothProfile.STATE_CONNECTED) {
                startCarLocationBuffer();
            }
        } catch (Exception ignored) {}
    }

    private void startCarLocationBuffer() {
        if (trackingCarLocation) return;
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!hasFine) return;

        final LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;

        passiveCarListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                if (location.hasAccuracy() && location.getAccuracy() > 50f) return;
                synchronized (recentCarLocations) {
                    recentCarLocations.addLast(location);
                    while (recentCarLocations.size() > MAX_RECENT_LOCATIONS) {
                        recentCarLocations.removeFirst();
                    }
                }
            }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(@NonNull String provider) {}
            @Override public void onProviderDisabled(@NonNull String provider) {}
        };

        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 12000L, 15f, passiveCarListener, Looper.getMainLooper());
                trackingCarLocation = true;
            }
        } catch (Exception ignored) {}
    }

    private void stopCarLocationBuffer() {
        if (!trackingCarLocation || passiveCarListener == null) return;
        try {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm != null) lm.removeUpdates(passiveCarListener);
        } catch (Exception ignored) {}
        trackingCarLocation = false;
    }

    private Location getLatestBufferedLocation() {
        synchronized (recentCarLocations) {
            if (!recentCarLocations.isEmpty()) {
                return recentCarLocations.getLast();
            }
        }
        return null;
    }

    /**
     * Al desconectarse el Bluetooth: intenta fijar una posición precisa o detectar el inicio
     * del paso humano (1.0 - 2.3 m/s) sin alejarse >20m del coche. Si el usuario está en un
     * garaje sin señal GPS, cae al buffer de última ubicación válida en ruta.
     */
    private void captureAndSaveParkingLocation(final String deviceName) {
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!hasFine && !hasCoarse) return;

        final LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;

        final Location buffered = getLatestBufferedLocation();
        final Location fallbackLast = buffered != null ? buffered : getBestLastKnownLocation(lm);
        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] handled = {false};
        final Location[] bestCandidate = {fallbackLast};

        final LocationListener walkRefinerListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                if (handled[0]) return;
                if (location.hasAccuracy() && location.getAccuracy() > 45f) return;

                // Si ya teníamos referencia y se ha alejado >20m, nos quedamos con la referencia del coche
                if (fallbackLast != null && location.distanceTo(fallbackLast) > 20f) {
                    handled[0] = true;
                    try { lm.removeUpdates(this); } catch (Exception ignored) {}
                    persistSpotAndNotify(fallbackLast, deviceName);
                    return;
                }

                bestCandidate[0] = location;
                float speed = location.hasSpeed() ? location.getSpeed() : -1f;
                // Paso humano detectado (0.8 - 2.4 m/s) o buena precisión <= 18m
                if ((speed >= 0.8f && speed <= 2.4f) || (location.hasAccuracy() && location.getAccuracy() <= 18f)) {
                    handled[0] = true;
                    try { lm.removeUpdates(this); } catch (Exception ignored) {}
                    persistSpotAndNotify(location, deviceName);
                }
            }

            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(@NonNull String provider) {}
            @Override public void onProviderDisabled(@NonNull String provider) {}
        };

        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1500L, 2f, walkRefinerListener, Looper.getMainLooper());
            } else if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1500L, 2f, walkRefinerListener, Looper.getMainLooper());
            }
        } catch (Exception ignored) {}

        // Timeout de seguridad de 8 segundos: guarda el mejor candidato obtenido
        handler.postDelayed(() -> {
            if (!handled[0]) {
                handled[0] = true;
                try { lm.removeUpdates(walkRefinerListener); } catch (Exception ignored) {}
                if (bestCandidate[0] != null) {
                    persistSpotAndNotify(bestCandidate[0], deviceName);
                }
            }
        }, 8000L);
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
            ParkingMonitorService.startIfSpotActive(this);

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
                return;
            }

            JSONObject spot = new JSONObject(spotJsonStr);
            archiveSpotInCapacitorStorage(capPrefs, spot);
            capPrefs.edit().remove("micoche_active_spot").apply();

            ParkingMonitorService.stopMonitoring(this);
            showRecoveredNotification("Bluetooth reconectado (" + deviceName + ")");

            Intent broadcast = new Intent(ACTION_AUTO_RECOVERED);
            broadcast.setPackage(getPackageName());
            broadcast.putExtra("reason", "bluetooth_reconnected");
            sendBroadcast(broadcast);
        } catch (Exception ignored) {}
    }

    public static void archiveSpotInCapacitorStorage(SharedPreferences capPrefs, JSONObject spot) {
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
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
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
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
            this, 1, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification notif = new NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
            .setContentTitle("🚗 MiCoche - ¡Ubicación guardada!")
            .setContentText("Aparcamiento registrado al desconectarse de " + deviceName)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build();
        nm.notify(PARKED_NOTIF_ID, notif);
    }

    private void showRecoveredNotification(String reason) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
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
        stopCarLocationBuffer();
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
