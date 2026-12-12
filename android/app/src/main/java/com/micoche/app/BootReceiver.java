package com.micoche.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
            && !"android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            return;
        }

        try {
            SharedPreferences btPrefs = context.getSharedPreferences(CarBluetoothService.PREFS_NAME, Context.MODE_PRIVATE);
            if (btPrefs.getBoolean(CarBluetoothService.KEY_ENABLED, false)) {
                Intent serviceIntent = new Intent(context, CarBluetoothService.class);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent);
                } else {
                    context.startService(serviceIntent);
                }
            }
        } catch (Exception ignored) {}

        AppLogger.log(context, "BootReceiver", "Dispositivo arrancado (" + action + "), restaurando servicios");
        ParkingMonitorService.startIfSpotActive(context);
        NoBtAutoParkService.startIfEnabled(context);
    }
}
