package com.ridebot.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.WindowManager;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    private BroadcastReceiver accessibilityEventReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Register the bridge plugin that exposes accessibility status/launch
        // to the React app via window.Capacitor.Plugins.RideBotAccessibility
        registerPlugin(RideBotAccessibilityPlugin.class);

        // Keep screen and CPU on while app is running
        getWindow().addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        );

        // Start foreground service so the WebView JS Worker
        // keeps running when user locks screen or switches apps
        startForegroundService();

        // Bridge accessibility-driven ride acceptances into the WebView.
        // RideBotAccessibilityService broadcasts locally when it taps a
        // real Accept button in Ola/Rapido; we forward that into JS so
        // the in-app fare/target logic can record it just like a
        // simulated ride.
        registerAccessibilityBridge();
    }

    private void registerAccessibilityBridge() {
        accessibilityEventReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                try {
                    String pkg = intent.getStringExtra("package");
                    long ts = intent.getLongExtra("timestamp", System.currentTimeMillis());
                    if (pkg == null) return;

                    // Build a small JS snippet and evaluate it in the WebView.
                    // Escaping is minimal-but-sufficient since pkg values are
                    // restricted to the fixed allow-list inside the
                    // accessibility service (never arbitrary user/network input).
                    String safePkg = pkg.replace("\"", "");
                    String js = "window.dispatchEvent(new CustomEvent('ridebot-accessibility-accept',"
                              + "{ detail: { package: \"" + safePkg + "\", timestamp: " + ts + " } }));";

                    if (getBridge() != null && getBridge().getWebView() != null) {
                        runOnUiThread(() ->
                            getBridge().getWebView().evaluateJavascript(js, null)
                        );
                    }
                } catch (Throwable t) {
                    // Never let a malformed broadcast crash the host activity
                }
            }
        };

        IntentFilter filter = new IntentFilter("com.ridebot.app.RIDE_AUTO_ACCEPTED");
        LocalBroadcastManager.getInstance(this)
            .registerReceiver(accessibilityEventReceiver, filter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (accessibilityEventReceiver != null) {
            try {
                LocalBroadcastManager.getInstance(this).unregisterReceiver(accessibilityEventReceiver);
            } catch (Throwable ignored) {
                // Receiver may already be unregistered — safe to ignore
            }
        }
        Intent serviceIntent = new Intent(this, RideBotForegroundService.class);
        stopService(serviceIntent);
    }

    private void startForegroundService() {
        Intent serviceIntent = new Intent(this, RideBotForegroundService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }

    /**
     * True if RideBotAccessibilityService is currently enabled in
     * system Settings → Accessibility for this app. Used by the JS
     * settings screen to show live ON/OFF status rather than guessing.
     */
    static boolean isAccessibilityServiceEnabled(Context context) {
        try {
            String expectedComponent = context.getPackageName() + "/" + RideBotAccessibilityService.class.getName();
            String enabledServices = Settings.Secure.getString(
                context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            );
            if (TextUtils.isEmpty(enabledServices)) return false;

            // ENABLED_ACCESSIBILITY_SERVICES is a ':'-separated list of
            // "pkg/Service" component strings — exact match avoids false
            // positives from services with similar names.
            for (String component : enabledServices.split(":")) {
                if (component.equalsIgnoreCase(expectedComponent)) return true;
            }
            return false;
        } catch (Throwable t) {
            // Fail-safe: report disabled if we can't read settings rather
            // than risk showing a false "enabled" status to the user.
            return false;
        }
    }
}
