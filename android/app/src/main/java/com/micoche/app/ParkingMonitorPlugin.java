package com.micoche.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "ParkingMonitor")
public class ParkingMonitorPlugin extends Plugin {

    @Override
    public void load() {
        // Si la app arranca y hay un aparcamiento activo guardado, asegurar supervisión en segundo plano
        ParkingMonitorService.startIfSpotActive(getContext());
        NoBtAutoParkService.startIfEnabled(getContext());
    }

    @PluginMethod
    public void startMonitoring(PluginCall call) {
        ParkingMonitorService.startIfSpotActive(getContext());
        JSObject ret = new JSObject();
        ret.put("started", true);
        call.resolve(ret);
    }

    @PluginMethod
    public void stopMonitoring(PluginCall call) {
        ParkingMonitorService.stopMonitoring(getContext());
        JSObject ret = new JSObject();
        ret.put("stopped", true);
        call.resolve(ret);
    }

    @PluginMethod
    public void enableNoBtAutoPark(PluginCall call) {
        SharedPreferences prefs = getContext().getSharedPreferences(CarBluetoothService.PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(NoBtAutoParkService.KEY_NOBT_ENABLED, true).apply();
        NoBtAutoParkService.startIfEnabled(getContext());
        JSObject ret = new JSObject();
        ret.put("enabled", true);
        call.resolve(ret);
    }

    @PluginMethod
    public void disableNoBtAutoPark(PluginCall call) {
        SharedPreferences prefs = getContext().getSharedPreferences(CarBluetoothService.PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(NoBtAutoParkService.KEY_NOBT_ENABLED, false).apply();
        NoBtAutoParkService.stopService(getContext());
        JSObject ret = new JSObject();
        ret.put("enabled", false);
        call.resolve(ret);
    }

    @PluginMethod
    public void getNoBtAutoParkStatus(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("enabled", NoBtAutoParkService.isEnabled(getContext()));
        call.resolve(ret);
    }

    @PluginMethod
    public void getDiagnosticLog(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("nativeLogs", AppLogger.readLogs(getContext()));
        ret.put("sdkInt", android.os.Build.VERSION.SDK_INT);
        ret.put("deviceModel", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
        call.resolve(ret);
    }
}
