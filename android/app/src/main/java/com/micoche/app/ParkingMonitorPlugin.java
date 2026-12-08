package com.micoche.app;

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
}
