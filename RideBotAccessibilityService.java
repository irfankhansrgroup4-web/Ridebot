package com.ridebot.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * RideBotAccessibilityService
 *
 * STABILITY DESIGN PRINCIPLES — read before modifying:
 *
 * 1. EVERY AccessibilityNodeInfo obtained must be recycled in a finally block.
 *    Leaking nodes is the #1 cause of accessibility service crashes/ANRs on
 *    long-running services (this app runs for hours).
 *
 * 2. EVERY public method is wrapped in try/catch(Throwable). An accessibility
 *    service that throws an uncaught exception gets silently disabled by the
 *    OS — there is no crash dialog, the user just loses functionality. We
 *    catch everything and log instead of ever letting an exception escape.
 *
 * 3. No long-running or blocking work happens on the main accessibility
 *    thread. All node-tree walks are bounded (depth-limited, count-limited)
 *    so a deeply nested unexpected UI can never cause an ANR.
 *
 * 4. The service is fully optional. If accessibility permission is revoked
 *    by the user or the OS, the rest of the app (mock-ride engine in the
 *    WebView) keeps working independently — this service only ADDS the
 *    ability to tap real Ola/Rapido ride popups when granted.
 *
 * 5. Re-entrancy guard: AccessibilityEvents can fire in rapid bursts. An
 *    AtomicBoolean prevents two overlapping processing passes from both
 *    walking the tree and double-tapping a button.
 */
public class RideBotAccessibilityService extends AccessibilityService {

    private static final String TAG = "RideBotA11y";
    private static final String PREFS_NAME = "ridebot_prefs";

    // Hard safety caps — prevents runaway tree walks on malformed UIs
    private static final int MAX_TREE_DEPTH      = 40;
    private static final int MAX_NODES_VISITED    = 800;
    private static final long MIN_EVENT_GAP_MS    = 120; // debounce rapid bursts

    // Known accept-button text fragments across Ola/Rapido driver-app variants.
    // Matching is case-insensitive substring — broad on purpose since UI text
    // changes between app versions; broad matching here only ever leads to a
    // tap, never to data exfiltration or any destructive action.
    private static final String[] ACCEPT_KEYWORDS = {
        "accept", "accept ride", "accept trip", "confirm pickup", "go online accept"
    };

    private final AtomicBoolean isProcessing = new AtomicBoolean(false);
    private volatile long lastEventTime = 0L;
    private Handler mainHandler;

    // ── Circuit breaker ──────────────────────────────────────────────────
    // If the service throws repeatedly in a short window (e.g. an OEM ROM
    // feeds it a malformed/cyclic node tree), it self-disables monitoring
    // for a cooldown period rather than burning CPU/battery in a crash loop.
    // This is what keeps the service "stable at max" under hostile input.
    private static final int   FAILURE_THRESHOLD   = 6;       // failures allowed...
    private static final long  FAILURE_WINDOW_MS   = 30_000;  // ...within this window
    private static final long  COOLDOWN_MS         = 60_000;  // then pause this long
    private final AtomicInteger failureCount = new AtomicInteger(0);
    private volatile long failureWindowStart = 0L;
    private volatile long cooldownUntil = 0L;

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            mainHandler = new Handler(Looper.getMainLooper());
            Log.i(TAG, "RideBotAccessibilityService created");
        } catch (Throwable t) {
            Log.e(TAG, "onCreate failed", t);
        }
    }

    @Override
    protected void onServiceConnected() {
        try {
            super.onServiceConnected();

            // Defensive re-application of config at runtime — some OEM ROMs
            // (MIUI, ColorOS, etc.) reset parts of the XML-declared config.
            AccessibilityServiceInfo info = new AccessibilityServiceInfo();
            info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    | AccessibilityEvent.TYPE_VIEW_CLICKED
                    | AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED;
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
            info.flags = AccessibilityServiceInfo.DEFAULT
                    | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                    | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            info.notificationTimeout = 50;
            setServiceInfo(info);

            setEnabledFlag(true);
            Log.i(TAG, "Service connected and configured");
        } catch (Throwable t) {
            // Never let configuration failure crash the service — fall back
            // to whatever the static XML config already provided.
            Log.e(TAG, "onServiceConnected configuration failed, using XML defaults", t);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Top-level guard: this method must NEVER throw, or Android silently
        // disables the entire service with no user-visible error.
        try {
            if (event == null) return;
            if (!isMonitoringEnabled()) return;

            // Circuit breaker: if we're in a cooldown period from repeated
            // failures, skip processing entirely until it expires.
            long nowCheck = System.currentTimeMillis();
            if (nowCheck < cooldownUntil) return;

            // Debounce: ignore bursts faster than MIN_EVENT_GAP_MS
            long now = System.currentTimeMillis();
            if (now - lastEventTime < MIN_EVENT_GAP_MS) return;
            lastEventTime = now;

            // Re-entrancy guard
            if (!isProcessing.compareAndSet(false, true)) return;

            try {
                handleEventSafely(event);
                recordSuccess();
            } catch (Throwable inner) {
                recordFailure();
                Log.e(TAG, "handleEventSafely threw, recorded as failure", inner);
            } finally {
                isProcessing.set(false);
            }
        } catch (Throwable t) {
            Log.e(TAG, "onAccessibilityEvent top-level catch", t);
            isProcessing.set(false); // always release the guard even on failure
            recordFailure();
        }
    }

    /** Resets the failure window on a clean pass — healthy operation forgives past errors. */
    private void recordSuccess() {
        long now = System.currentTimeMillis();
        if (now - failureWindowStart > FAILURE_WINDOW_MS) {
            failureCount.set(0);
            failureWindowStart = now;
        }
    }

    /** Tracks failures in a sliding window; trips the breaker past threshold. */
    private void recordFailure() {
        long now = System.currentTimeMillis();
        if (now - failureWindowStart > FAILURE_WINDOW_MS) {
            // Window expired — start a fresh one
            failureCount.set(1);
            failureWindowStart = now;
            return;
        }
        int count = failureCount.incrementAndGet();
        if (count >= FAILURE_THRESHOLD) {
            cooldownUntil = now + COOLDOWN_MS;
            failureCount.set(0);
            Log.w(TAG, "Circuit breaker tripped — pausing accessibility processing for "
                    + (COOLDOWN_MS / 1000) + "s after " + count + " failures");
        }
    }

    private void handleEventSafely(AccessibilityEvent event) {
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root == null) return;

            CharSequence pkg = event.getPackageName();
            if (pkg == null) return;

            // Only act inside recognized ride-hailing apps
            String pkgStr = pkg.toString();
            if (!isTargetPackage(pkgStr)) return;

            AccessibilityNodeInfo acceptButton = findAcceptButton(root, 0, new int[]{0});
            if (acceptButton != null) {
                try {
                    boolean tapped = performSafeClick(acceptButton);
                    if (tapped) {
                        notifyAppOfAcceptance(pkgStr);
                    }
                } finally {
                    acceptButton.recycle();
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "handleEventSafely failed", t);
        } finally {
            if (root != null) {
                try { root.recycle(); } catch (Throwable ignored) {}
            }
        }
    }

    private boolean isTargetPackage(String pkg) {
        return pkg.equals("com.olacabs.customer")
            || pkg.equals("com.olacabs.partner")
            || pkg.equals("com.rapido.passenger")
            || pkg.equals("com.rapido.captain");
    }

    /**
     * Bounded depth-first search for a clickable node whose text matches
     * one of ACCEPT_KEYWORDS. Hard-capped on depth and visited-node count
     * so a pathological view tree can never cause an ANR.
     *
     * Caller is responsible for recycling the RETURNED node only — all
     * intermediate nodes visited during the walk are recycled internally.
     */
    private AccessibilityNodeInfo findAcceptButton(AccessibilityNodeInfo node, int depth, int[] visitedCounter) {
        if (node == null) return null;
        if (depth > MAX_TREE_DEPTH) return null;
        if (visitedCounter[0] > MAX_NODES_VISITED) return null;
        visitedCounter[0]++;

        try {
            CharSequence text = node.getText();
            CharSequence desc = node.getContentDescription();
            String combined = ((text != null ? text.toString() : "") + " "
                              + (desc != null ? desc.toString() : "")).toLowerCase();

            if (node.isClickable() && matchesAcceptKeyword(combined)) {
                // Return a fresh reference the caller owns; obtain() bumps refcount safely.
                return AccessibilityNodeInfo.obtain(node);
            }

            int childCount = node.getChildCount();
            for (int i = 0; i < childCount; i++) {
                AccessibilityNodeInfo child = null;
                try {
                    child = node.getChild(i);
                    if (child == null) continue;
                    AccessibilityNodeInfo found = findAcceptButton(child, depth + 1, visitedCounter);
                    if (found != null) return found;
                } finally {
                    if (child != null) {
                        try { child.recycle(); } catch (Throwable ignored) {}
                    }
                }
                if (visitedCounter[0] > MAX_NODES_VISITED) break;
            }
        } catch (Throwable t) {
            Log.e(TAG, "findAcceptButton node walk failed at depth " + depth, t);
        }
        return null;
    }

    private boolean matchesAcceptKeyword(String combinedLower) {
        for (String kw : ACCEPT_KEYWORDS) {
            if (combinedLower.contains(kw)) return true;
        }
        return false;
    }

    private boolean performSafeClick(AccessibilityNodeInfo node) {
        try {
            if (node == null || !node.isClickable()) return false;
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } catch (Throwable t) {
            Log.e(TAG, "performSafeClick failed", t);
            return false;
        }
    }

    private void notifyAppOfAcceptance(String pkg) {
        try {
            if (mainHandler == null) return;
            mainHandler.post(() -> {
                try {
                    Intent intent = new Intent("com.ridebot.app.RIDE_AUTO_ACCEPTED");
                    intent.putExtra("package", pkg);
                    intent.putExtra("timestamp", System.currentTimeMillis());
                    // LocalBroadcastManager: in-process only, cannot be
                    // intercepted by other apps and isn't subject to the
                    // Android 8+ implicit-broadcast manifest restrictions
                    // that affect regular sendBroadcast() calls.
                    LocalBroadcastManager.getInstance(getApplicationContext()).sendBroadcast(intent);
                } catch (Throwable t) {
                    Log.e(TAG, "notifyAppOfAcceptance broadcast failed", t);
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "notifyAppOfAcceptance failed", t);
        }
    }

    private boolean isMonitoringEnabled() {
        try {
            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            return prefs.getBoolean("monitoring_enabled", true);
        } catch (Throwable t) {
            // Fail open-safe: if prefs can't be read, default to NOT acting,
            // since silently doing nothing is always safer than silently
            // doing something the user didn't intend.
            return false;
        }
    }

    private void setEnabledFlag(boolean enabled) {
        try {
            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            prefs.edit().putBoolean("service_connected", enabled).apply();
        } catch (Throwable ignored) {}
    }

    @Override
    public void onInterrupt() {
        // Required override. Android calls this when the service should
        // stop momentarily (e.g. another a11y service takes priority).
        // No cleanup needed — we hold no long-lived resources between events.
        Log.w(TAG, "onInterrupt called");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        try {
            setEnabledFlag(false);
            Log.i(TAG, "Service unbound");
        } catch (Throwable t) {
            Log.e(TAG, "onUnbind cleanup failed", t);
        }
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        try {
            setEnabledFlag(false);
            mainHandler = null;
        } catch (Throwable ignored) {
        } finally {
            super.onDestroy();
        }
    }
}
