package com.micoche.app;

import android.content.Intent;
import android.os.Bundle;

import androidx.activity.OnBackPressedCallback;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    public static final String ACTION_PARK_NOW = "com.micoche.app.ACTION_PARK_NOW";
    public static final String ACTION_NAVIGATE_CAR = "com.micoche.app.ACTION_NAVIGATE_CAR";

    private static String pendingShortcutAction = null;

    public static String consumePendingShortcut() {
        String action = pendingShortcutAction;
        pendingShortcutAction = null;
        return action;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(CarBluetoothPlugin.class);
        registerPlugin(NativeSharePlugin.class);
        registerPlugin(NativeSpeechPlugin.class);
        registerPlugin(ParkingMonitorPlugin.class);
        registerPlugin(AppPermissionsPlugin.class);
        super.onCreate(savedInstanceState);
        handleShortcutIntent(getIntent(), false);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (getBridge() != null && getBridge().getWebView() != null) {
                    getBridge().getWebView().evaluateJavascript(
                        "(function(){ return window.MiCocheHandleBack ? window.MiCocheHandleBack() : false; })()",
                        value -> {
                            if (!"true".equals(value)) {
                                moveTaskToBack(true);
                            }
                        }
                    );
                } else {
                    moveTaskToBack(true);
                }
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShortcutIntent(intent, true);
    }

    private void handleShortcutIntent(Intent intent, boolean dispatchImmediately) {
        if (intent == null) return;
        String action = intent.getAction();
        if (ACTION_PARK_NOW.equals(action) || ACTION_NAVIGATE_CAR.equals(action)) {
            pendingShortcutAction = action;
            if (dispatchImmediately && getBridge() != null) {
                getBridge().triggerWindowJSEvent("appShortcut", "{\"action\":\"" + action + "\"}");
            }
        }
    }
}
