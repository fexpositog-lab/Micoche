package com.micoche.app;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.content.ContextCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import java.util.Set;

@CapacitorPlugin(
    name = "CarBluetooth",
    permissions = {
        @Permission(
            strings = { Manifest.permission.BLUETOOTH_CONNECT },
            alias = "bluetooth"
        ),
        @Permission(
            strings = { Manifest.permission.ACCESS_FINE_LOCATION },
            alias = "location"
        ),
        @Permission(
            strings = { Manifest.permission.POST_NOTIFICATIONS },
            alias = "notifications"
        )
    }
)
public class CarBluetoothPlugin extends Plugin {

    private BroadcastReceiver autoParkedReceiver;
    private BroadcastReceiver autoRecoveredReceiver;

    @Override
    public void load() {
        autoParkedReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                String spotJson = intent.getStringExtra("spotJson");
                if (spotJson != null) {
                    try {
                        JSObject ret = new JSObject(spotJson);
                        notifyListeners("carAutoParked", ret);
                    } catch (Exception ignored) {}
                }
            }
        };

        autoRecoveredReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                String reason = intent.getStringExtra("reason");
                JSObject ret = new JSObject();
                ret.put("reason", reason != null ? reason : "bluetooth_reconnected");
                notifyListeners("carAutoRecovered", ret);
            }
        };

        IntentFilter filterParked = new IntentFilter(CarBluetoothService.ACTION_AUTO_PARKED);
        IntentFilter filterRecovered = new IntentFilter(CarBluetoothService.ACTION_AUTO_RECOVERED);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getContext().registerReceiver(autoParkedReceiver, filterParked, Context.RECEIVER_NOT_EXPORTED);
            getContext().registerReceiver(autoRecoveredReceiver, filterRecovered, Context.RECEIVER_NOT_EXPORTED);
        } else {
            getContext().registerReceiver(autoParkedReceiver, filterParked);
            getContext().registerReceiver(autoRecoveredReceiver, filterRecovered);
        }
    }

    @Override
    protected void handleOnDestroy() {
        if (autoParkedReceiver != null) {
            try { getContext().unregisterReceiver(autoParkedReceiver); } catch (Exception ignored) {}
            autoParkedReceiver = null;
        }
        if (autoRecoveredReceiver != null) {
            try { getContext().unregisterReceiver(autoRecoveredReceiver); } catch (Exception ignored) {}
            autoRecoveredReceiver = null;
        }
    }

    @PluginMethod
    public void requestBluetoothPermissions(PluginCall call) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (getPermissionState("bluetooth") != PermissionState.GRANTED) {
                requestPermissionForAlias("bluetooth", call, "btPermCallback");
                return;
            }
        }
        JSObject ret = new JSObject();
        ret.put("granted", true);
        call.resolve(ret);
    }

    @PermissionCallback
    private void btPermCallback(PluginCall call) {
        boolean granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
            || getPermissionState("bluetooth") == PermissionState.GRANTED;
        JSObject ret = new JSObject();
        ret.put("granted", granted);
        call.resolve(ret);
    }

    @PluginMethod
    public void getPairedDevices(PluginCall call) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(getContext(), Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                call.reject("Permiso BLUETOOTH_CONNECT requerido");
                return;
            }
        }

        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            call.reject("Bluetooth no disponible en este dispositivo");
            return;
        }

        JSArray devicesArray = new JSArray();
        Set<BluetoothDevice> paired = adapter.getBondedDevices();
        if (paired != null) {
            for (BluetoothDevice device : paired) {
                JSObject obj = new JSObject();
                obj.put("name", device.getName() != null ? device.getName() : "Dispositivo Bluetooth");
                obj.put("address", device.getAddress());
                devicesArray.put(obj);
            }
        }

        JSObject ret = new JSObject();
        ret.put("devices", devicesArray);
        call.resolve(ret);
    }

    @PluginMethod
    public void enableAutoParking(PluginCall call) {
        String address = call.getString("address", "");
        String name = call.getString("name", "Coche");
        if (address == null || address.isEmpty()) {
            call.reject("Dirección MAC requerida");
            return;
        }

        SharedPreferences prefs = getContext().getSharedPreferences(CarBluetoothService.PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
            .putBoolean(CarBluetoothService.KEY_ENABLED, true)
            .putString(CarBluetoothService.KEY_MAC, address)
            .putString(CarBluetoothService.KEY_NAME, name)
            .apply();

        Intent serviceIntent = new Intent(getContext(), CarBluetoothService.class);
        ContextCompat.startForegroundService(getContext(), serviceIntent);

        JSObject ret = new JSObject();
        ret.put("enabled", true);
        ret.put("address", address);
        ret.put("name", name);
        call.resolve(ret);
    }

    @PluginMethod
    public void disableAutoParking(PluginCall call) {
        SharedPreferences prefs = getContext().getSharedPreferences(CarBluetoothService.PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
            .putBoolean(CarBluetoothService.KEY_ENABLED, false)
            .apply();

        Intent serviceIntent = new Intent(getContext(), CarBluetoothService.class);
        getContext().stopService(serviceIntent);

        JSObject ret = new JSObject();
        ret.put("enabled", false);
        call.resolve(ret);
    }

    @PluginMethod
    public void getStatus(PluginCall call) {
        SharedPreferences prefs = getContext().getSharedPreferences(CarBluetoothService.PREFS_NAME, Context.MODE_PRIVATE);
        JSObject ret = new JSObject();
        ret.put("enabled", prefs.getBoolean(CarBluetoothService.KEY_ENABLED, false));
        ret.put("address", prefs.getString(CarBluetoothService.KEY_MAC, ""));
        ret.put("name", prefs.getString(CarBluetoothService.KEY_NAME, ""));
        call.resolve(ret);
    }

    @PluginMethod
    public void getPendingShortcut(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("action", MainActivity.consumePendingShortcut());
        call.resolve(ret);
    }

    @PluginMethod
    public void exitApp(PluginCall call) {
        call.resolve();
        if (getActivity() != null) {
            getActivity().finishAffinity();
        }
    }
}
