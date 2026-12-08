package com.micoche.app;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import java.util.ArrayList;
import java.util.List;

@CapacitorPlugin(
    name = "AppPermissions",
    permissions = {
        @Permission(strings = { Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION }, alias = "location"),
        @Permission(strings = { Manifest.permission.ACCESS_BACKGROUND_LOCATION }, alias = "backgroundLocation"),
        @Permission(strings = { Manifest.permission.POST_NOTIFICATIONS }, alias = "notifications"),
        @Permission(strings = { Manifest.permission.BLUETOOTH_CONNECT }, alias = "bluetooth"),
        @Permission(strings = { Manifest.permission.RECORD_AUDIO }, alias = "microphone"),
        @Permission(strings = { Manifest.permission.CAMERA }, alias = "camera")
    }
)
public class AppPermissionsPlugin extends Plugin {

    private static final int REQ_CODE_BATCH = 9001;
    private static final int REQ_CODE_BG_LOCATION = 9002;

    @PluginMethod
    public void checkAllPermissions(PluginCall call) {
        call.resolve(buildStatusObject());
    }

    @PluginMethod
    public void requestMissingPermissions(PluginCall call) {
        List<String> missing = new ArrayList<>();

        if (!hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
            missing.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPerm(Manifest.permission.POST_NOTIFICATIONS)) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasPerm(Manifest.permission.BLUETOOTH_CONNECT)) {
            missing.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (!hasPerm(Manifest.permission.RECORD_AUDIO)) {
            missing.add(Manifest.permission.RECORD_AUDIO);
        }
        if (!hasPerm(Manifest.permission.CAMERA)) {
            missing.add(Manifest.permission.CAMERA);
        }

        if (!missing.isEmpty()) {
            saveCall(call);
            ActivityCompat.requestPermissions(getActivity(), missing.toArray(new String[0]), REQ_CODE_BATCH);
            return;
        }

        // Si ya tiene ubicación en primer plano, comprobar ubicación en segundo plano (Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !hasPerm(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
            saveCall(call);
            ActivityCompat.requestPermissions(
                getActivity(),
                new String[]{ Manifest.permission.ACCESS_BACKGROUND_LOCATION },
                REQ_CODE_BG_LOCATION
            );
            return;
        }

        call.resolve(buildStatusObject());
    }

    @PluginMethod
    public void requestBackgroundLocation(PluginCall call) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || hasPerm(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
            call.resolve(buildStatusObject());
            return;
        }
        if (!hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)) {
            call.reject("Primero debe concederse la ubicación en primer plano.");
            return;
        }
        saveCall(call);
        ActivityCompat.requestPermissions(
            getActivity(),
            new String[]{ Manifest.permission.ACCESS_BACKGROUND_LOCATION },
            REQ_CODE_BG_LOCATION
        );
    }

    @Override
    protected void handleRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.handleRequestPermissionsResult(requestCode, permissions, grantResults);
        PluginCall savedCall = getSavedCall();
        if (savedCall == null) return;

        if (requestCode == REQ_CODE_BATCH) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)
                && !hasPerm(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
                // Pedir background location en el paso inmediatamente posterior (obligatorio en Android 10+)
                ActivityCompat.requestPermissions(
                    getActivity(),
                    new String[]{ Manifest.permission.ACCESS_BACKGROUND_LOCATION },
                    REQ_CODE_BG_LOCATION
                );
                return;
            }
        }

        savedCall.resolve(buildStatusObject());
    }

    @PermissionCallback
    private void noopCallback(PluginCall call) {
        call.resolve(buildStatusObject());
    }

    private boolean hasPerm(String permission) {
        return ContextCompat.checkSelfPermission(getContext(), permission) == PackageManager.PERMISSION_GRANTED;
    }

    private JSObject buildStatusObject() {
        boolean loc = hasPerm(Manifest.permission.ACCESS_FINE_LOCATION);
        boolean bgLoc = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || hasPerm(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
        boolean notif = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || hasPerm(Manifest.permission.POST_NOTIFICATIONS);
        boolean bt = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || hasPerm(Manifest.permission.BLUETOOTH_CONNECT);
        boolean mic = hasPerm(Manifest.permission.RECORD_AUDIO);
        boolean cam = hasPerm(Manifest.permission.CAMERA);

        JSObject ret = new JSObject();
        ret.put("location", loc);
        ret.put("backgroundLocation", bgLoc);
        ret.put("notifications", notif);
        ret.put("bluetooth", bt);
        ret.put("microphone", mic);
        ret.put("camera", cam);
        ret.put("allGranted", loc && bgLoc && notif && bt && mic && cam);
        return ret;
    }
}
