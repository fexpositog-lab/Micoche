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

import java.lang.reflect.Method;
import java.util.LinkedList;

public class CarBluetoothService extends Service {

    public static final String PREFS_NAME = "MiCocheBTPrefs";
    public static final String KEY_ENABLED = "bt_enabled";
    public static final String KEY_MAC = "bt_mac";
    public static final String KEY_NAME = "bt_name";
    public static final String KEY_CONNECTED = "bt_connected";
    public static final String KEY_LAST_CAR_LAT = "last_car_lat";
    public static final String KEY_LAST_CAR_LNG = "last_car_lng";
    public static final String KEY_LAST_CAR_TIME = "last_car_time";
    public static final String KEY_LAST_BT_EVENT_MS = "last_bt_event_ms";

    public static final String ACTION_AUTO_PARKED = "com.micoche.app.CAR_AUTO_PARKED";
    public static final String ACTION_AUTO_RECOVERED = "com.micoche.app.CAR_AUTO_RECOVERED";
    public static final String ACTION_BT_CONNECTION_STATE = "com.micoche.app.BT_CONNECTION_STATE";

    private static final String CHANNEL_MONITOR_ID = "micoche_bt_monitor";
    private static final String CHANNEL_ALERT_ID = "micoche_bt_alert";
    private static final int FOREGROUND_NOTIF_ID = 4001;
    private static final int PARKED_NOTIF_ID = 4002;
    private static final int RECOVERED_NOTIF_ID = 4003;

    private static final long EVENT_DEBOUNCE_MS = 5000L;
    private static final long CONNECTION_POLL_MS = 15000L;
    private static final int MAX_RECENT_LOCATIONS = 5;

    private BroadcastReceiver btReceiver;
    private boolean receiverRegistered = false;
    private boolean isTargetConnected = false;
    private long lastDisconnectHandledMs = 0L;
    private long lastConnectHandledMs = 0L;

    private final LinkedList<Location> recentCarLocations = new LinkedList<>();
    private LocationListener passiveGpsListener;
    private LocationListener passiveNetListener;
    private boolean trackingCarLocation = false;

    private final Handler pollHandler = new Handler(Looper.getMainLooper());
    private Runnable connectionPollRunnable;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(KEY_ENABLED, false);
        String targetMac = prefs.getString(KEY_MAC, "");
        String targetName = prefs.getString(KEY_NAME, "Coche");

        if (!enabled || targetMac.isEmpty()) {
            setConnectionState(false, targetName, false);
            stopCarLocationBuffer();
            stopConnectionPolling();
            stopSelf();
            return START_NOT_STICKY;
        }

        boolean currentlyConnected = isTargetDeviceConnected(targetMac);
        isTargetConnected = currentlyConnected;
        prefs.edit().putBoolean(KEY_CONNECTED, currentlyConnected).apply();

        Notification notif = buildMonitorNotification(targetName, currentlyConnected);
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
        broadcastConnectionState(currentlyConnected, targetName);

        if (currentlyConnected) {
            startCarLocationBuffer();
            startConnectionPolling();
        }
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

                if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                    int btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                    SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                    String targetName = prefs.getString(KEY_NAME, "tu coche");
                    if (btState == BluetoothAdapter.STATE_OFF) {
                        AppLogger.log(context, "CarBT", "Bluetooth del móvil apagado -> activando respaldo GPS");
                        setConnectionState(false, targetName, true);
                        stopConnectionPolling();
                        stopCarLocationBuffer();
                        ParkingMonitorService.startIfSpotActive(context);
                    } else if (btState == BluetoothAdapter.STATE_ON) {
                        AppLogger.log(context, "CarBT", "Bluetooth del móvil encendido -> cediendo control a BT");
                        if (prefs.getBoolean(KEY_ENABLED, false)) {
                            ParkingMonitorService.stopMonitoring(context);
                        }
                    }
                    return;
                }

                BluetoothDevice device = getDeviceFromIntent(intent);
                if (device == null) return;

                SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                String targetMac = prefs.getString(KEY_MAC, "");
                String targetName = prefs.getString(KEY_NAME, "tu coche");

                if (targetMac.isEmpty() || !targetMac.equalsIgnoreCase(device.getAddress())) {
                    return;
                }

                if (BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(action)
                    || BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
                    int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                    int prevState = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1);

                    if (state == BluetoothProfile.STATE_CONNECTED) {
                        onTargetConnected(targetName);
                    } else if (state == BluetoothProfile.STATE_DISCONNECTED
                        && (isTargetConnected
                            || prevState == BluetoothProfile.STATE_CONNECTED
                            || prevState == BluetoothProfile.STATE_DISCONNECTING)) {
                        onTargetDisconnected(targetName);
                    }
                    return;
                }

                if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
                    onTargetDisconnected(targetName);
                } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                    onTargetConnected(targetName);
                }
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        filter.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(btReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(btReceiver, filter);
        }
        receiverRegistered = true;
    }

    private void onTargetConnected(String targetName) {
        long now = System.currentTimeMillis();
        AppLogger.log(this, "CarBT", "BT conectado: " + targetName);
        setConnectionState(true, targetName, true);
        startCarLocationBuffer();
        startConnectionPolling();

        if (now - lastConnectHandledMs > EVENT_DEBOUNCE_MS) {
            lastConnectHandledMs = now;
            handleBluetoothReconnected(targetName);
        }
    }

    private void onTargetDisconnected(String targetName) {
        long now = System.currentTimeMillis();
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putLong(KEY_LAST_BT_EVENT_MS, now).apply();
        AppLogger.log(this, "CarBT", "BT desconectado: " + targetName);
        setConnectionState(false, targetName, true);
        stopConnectionPolling();
        stopCarLocationBuffer();

        if (now - lastDisconnectHandledMs > EVENT_DEBOUNCE_MS) {
            lastDisconnectHandledMs = now;
            captureAndSaveParkingLocation(targetName);
        }
    }

    private void setConnectionState(boolean connected, String deviceName, boolean updateNotif) {
        isTargetConnected = connected;
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_CONNECTED, connected).apply();
        broadcastConnectionState(connected, deviceName);

        if (updateNotif) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(FOREGROUND_NOTIF_ID, buildMonitorNotification(deviceName, connected));
            }
        }
    }

    private void broadcastConnectionState(boolean connected, String deviceName) {
        try {
            Intent intent = new Intent(ACTION_BT_CONNECTION_STATE);
            intent.setPackage(getPackageName());
            intent.putExtra("connected", connected);
            intent.putExtra("name", deviceName);
            sendBroadcast(intent);
        } catch (Exception ignored) {}
    }

    /**
     * Comprobación periódica de respaldo cada 15s mientras el manos libres está conectado,
     * por si la ROM del dispositivo retrasa o suprime el broadcast de desconexión.
     */
    private void startConnectionPolling() {
        stopConnectionPolling();
        connectionPollRunnable = new Runnable() {
            @Override
            public void run() {
                SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                boolean enabled = prefs.getBoolean(KEY_ENABLED, false);
                String targetMac = prefs.getString(KEY_MAC, "");
                String targetName = prefs.getString(KEY_NAME, "tu coche");

                if (!enabled || targetMac.isEmpty() || !isTargetConnected) {
                    return;
                }

                if (!isTargetDeviceConnected(targetMac)) {
                    AppLogger.log(CarBluetoothService.this, "CarBT", "Polling 15s detectó desconexión de " + targetName);
                    onTargetDisconnected(targetName);
                    return;
                }

                pollHandler.postDelayed(this, CONNECTION_POLL_MS);
            }
        };
        pollHandler.postDelayed(connectionPollRunnable, CONNECTION_POLL_MS);
    }

    private void stopConnectionPolling() {
        if (connectionPollRunnable != null) {
            pollHandler.removeCallbacks(connectionPollRunnable);
            connectionPollRunnable = null;
        }
    }

    public static boolean isEffective(Context context) {
        if (context == null) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_ENABLED, false)) return false;
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            return adapter != null && adapter.isEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isTargetDeviceConnected(Context context, String targetMac) {
        if (targetMac == null || targetMac.isEmpty()) return false;
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null || !adapter.isEnabled()) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            BluetoothDevice device = adapter.getRemoteDevice(targetMac);
            if (device != null) {
                Method isConnectedMethod = BluetoothDevice.class.getMethod("isConnected");
                Object res = isConnectedMethod.invoke(device);
                if (res instanceof Boolean) {
                    return (Boolean) res;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private boolean isTargetDeviceConnected(String targetMac) {
        return isTargetDeviceConnected(this, targetMac);
    }

    @SuppressWarnings("deprecation")
    private BluetoothDevice getDeviceFromIntent(Intent intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        }
        return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }

    private void startCarLocationBuffer() {
        if (trackingCarLocation) return;
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!hasFine && !hasCoarse) return;

        final LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;

        passiveGpsListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                recordBufferedCarLocation(location);
            }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(@NonNull String provider) {}
            @Override public void onProviderDisabled(@NonNull String provider) {}
        };

        passiveNetListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                recordBufferedCarLocation(location);
            }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(@NonNull String provider) {}
            @Override public void onProviderDisabled(@NonNull String provider) {}
        };

        try {
            if (hasFine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 10000L, 10f, passiveGpsListener, Looper.getMainLooper());
                trackingCarLocation = true;
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 20000L, 20f, passiveNetListener, Looper.getMainLooper());
                trackingCarLocation = true;
            }
        } catch (Exception ignored) {}
    }

    private void recordBufferedCarLocation(Location location) {
        if (location.hasAccuracy() && location.getAccuracy() > 65f) return;
        synchronized (recentCarLocations) {
            recentCarLocations.addLast(location);
            while (recentCarLocations.size() > MAX_RECENT_LOCATIONS) {
                recentCarLocations.removeFirst();
            }
        }
        // Respaldo persistente por si el buffer en memoria se pierde o entras bajo techo
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putString(KEY_LAST_CAR_LAT, String.valueOf(location.getLatitude()))
            .putString(KEY_LAST_CAR_LNG, String.valueOf(location.getLongitude()))
            .putLong(KEY_LAST_CAR_TIME, System.currentTimeMillis())
            .apply();
    }

    private void stopCarLocationBuffer() {
        if (!trackingCarLocation) return;
        try {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm != null) {
                if (passiveGpsListener != null) lm.removeUpdates(passiveGpsListener);
                if (passiveNetListener != null) lm.removeUpdates(passiveNetListener);
            }
        } catch (Exception ignored) {}
        trackingCarLocation = false;
    }

    private Location getLatestBufferedOrPersistedLocation(LocationManager lm) {
        synchronized (recentCarLocations) {
            if (!recentCarLocations.isEmpty()) {
                return recentCarLocations.getLast();
            }
        }
        Location sysLast = getBestLastKnownLocation(lm);
        if (sysLast != null) return sysLast;

        try {
            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            long savedTime = prefs.getLong(KEY_LAST_CAR_TIME, 0L);
            if (System.currentTimeMillis() - savedTime < 30 * 60 * 1000L) {
                double lat = Double.parseDouble(prefs.getString(KEY_LAST_CAR_LAT, "0"));
                double lng = Double.parseDouble(prefs.getString(KEY_LAST_CAR_LNG, "0"));
                if (lat != 0 || lng != 0) {
                    Location persisted = new Location("persisted_car");
                    persisted.setLatitude(lat);
                    persisted.setLongitude(lng);
                    persisted.setTime(savedTime);
                    return persisted;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * Al desconectar el Bluetooth: escucha GPS_PROVIDER y NETWORK_PROVIDER EN PARALELO.
     * Si llega GPS preciso (<= 22m) o paso humano sin alejarse >20m, guarda al instante.
     * Si el usuario entra bajo techo sin señal GPS, tras 8s usa la ubicación de red o el
     * último punto válido en ruta para garantizar el aparcamiento.
     */
    private void captureAndSaveParkingLocation(final String deviceName) {
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!hasFine && !hasCoarse) return;

        final LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;

        final Location fallbackLast = getLatestBufferedOrPersistedLocation(lm);
        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] handled = {false};
        final Location[] bestCandidate = {fallbackLast};

        final LocationListener[] listeners = new LocationListener[2];

        LocationListener sharedListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                if (handled[0]) return;
                float acc = location.hasAccuracy() ? location.getAccuracy() : 50f;
                if (acc > 70f) return;

                if (fallbackLast != null && location.distanceTo(fallbackLast) > 25f) {
                    handled[0] = true;
                    removeParallelListeners(lm, listeners);
                    persistSpotAndNotify(fallbackLast, deviceName);
                    return;
                }

                // Preferir GPS frente a Network si tiene mejor o igual precisión
                if (bestCandidate[0] == null
                    || LocationManager.GPS_PROVIDER.equals(location.getProvider())
                    || (bestCandidate[0].hasAccuracy() && acc < bestCandidate[0].getAccuracy())) {
                    bestCandidate[0] = location;
                }

                float speed = location.hasSpeed() ? location.getSpeed() : -1f;
                boolean isHumanWalk = (speed >= 0.8f && speed <= 2.4f);
                boolean isHighPrecisionGps = LocationManager.GPS_PROVIDER.equals(location.getProvider()) && acc <= 22f;

                if (isHumanWalk || isHighPrecisionGps) {
                    handled[0] = true;
                    removeParallelListeners(lm, listeners);
                    persistSpotAndNotify(location, deviceName);
                }
            }

            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(@NonNull String provider) {}
            @Override public void onProviderDisabled(@NonNull String provider) {}
        };

        listeners[0] = sharedListener;
        listeners[1] = new LocationListener() {
            @Override public void onLocationChanged(@NonNull Location location) { sharedListener.onLocationChanged(location); }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(@NonNull String provider) {}
            @Override public void onProviderDisabled(@NonNull String provider) {}
        };

        try {
            if (hasFine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listeners[0], Looper.getMainLooper());
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000L, 0f, listeners[1], Looper.getMainLooper());
            }
        } catch (Exception ignored) {}

        // Timeout de seguridad de 8 segundos: guarda el mejor candidato (GPS, Red o Buffer)
        handler.postDelayed(() -> {
            if (!handled[0]) {
                handled[0] = true;
                removeParallelListeners(lm, listeners);
                if (bestCandidate[0] != null) {
                    persistSpotAndNotify(bestCandidate[0], deviceName);
                }
            }
        }, 8000L);
    }

    private void removeParallelListeners(LocationManager lm, LocationListener[] listeners) {
        for (LocationListener l : listeners) {
            if (l != null) {
                try { lm.removeUpdates(l); } catch (Exception ignored) {}
            }
        }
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

            AppLogger.log(this, "CarBT", String.format(java.util.Locale.US,
                "Plaza guardada vía BT (%s) acc=%.0fm provider=%s",
                deviceName, loc.hasAccuracy() ? loc.getAccuracy() : -1f, String.valueOf(loc.getProvider())));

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
            AppLogger.log(this, "CarBT", "Plaza liberada por reconexión BT (" + deviceName + ")");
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

    private Notification buildMonitorNotification(String deviceName, boolean connected) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        String title = connected
            ? "MiCoche · BT-Conectado (" + deviceName + ")"
            : "MiCoche · BT-Desconectado";
        String body = connected
            ? "Manos libres enlazado. Guardará la plaza al apagar el coche."
            : "En espera de conexión con " + deviceName;

        return new NotificationCompat.Builder(this, CHANNEL_MONITOR_ID)
            .setContentTitle(title)
            .setContentText(body)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi)
            .setOngoing(true)
            .setSilent(true)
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
        stopConnectionPolling();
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
