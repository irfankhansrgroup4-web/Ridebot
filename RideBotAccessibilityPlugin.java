package com.ridebot.app;

import android.content.Intent;
import android.provider.Settings;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * RideBotAccessibilityPlugin
 *
 * Exposes a small, stable JS API to the React app:
 *
 *   const { RideBotAccessibility } = Capacitor.Plugins;
 *
 *   const { enabled } = await RideBotAccessibility.isEnabled();
 *   await RideBotAccessibility.openSettings();
 *
 * Design notes for stability:
 *  - Every method wraps its logic in try/catch and always resolves the
 *    PluginCall (never leaves a pending Promise hanging in JS on error).
 *  - openSettings() never throws even if no Settings activity exists on
 *    a heavily customized OEM ROM — it falls back to the general
 *    Accessibility settings screen, and if even that's unavailable,
 *    rejects the call cleanly so the UI can show a message instead of
 *    silently doing nothing.
 */
@CapacitorPlugin(name = "RideBotAccessibility")
public class RideBotAccessibilityPlugin extends Plugin {

    @PluginMethod
    public void isEnabled(PluginCall call) {
        try {
            boolean enabled = MainActivity.isAccessibilityServiceEnabled(getContext());
            JSObject ret = new JSObject();
            ret.put("enabled", enabled);
            call.resolve(ret);
        } catch (Throwable t) {
            // Resolve (not reject) with enabled:false — a status check
            // failing should never look like a hard error to the user,
            // it should just read as "not enabled".
            JSObject ret = new JSObject();
            ret.put("enabled", false);
            ret.put("error", String.valueOf(t.getMessage()));
            call.resolve(ret);
        }
    }

    @PluginMethod
    public void openSettings(PluginCall call) {
        try {
            // Preferred: deep-link straight to Android's Accessibility
            // settings list, where RideBot will appear as a toggle.
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            call.resolve();
        } catch (Throwable t) {
            try {
                // Fallback for OEM ROMs that don't support the direct
                // intent (rare, but seen on some heavily skinned devices).
                Intent fallback = new Intent(Settings.ACTION_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(fallback);
                call.resolve();
            } catch (Throwable t2) {
                call.reject("Could not open system settings", t2);
            }
        }
    }
}
