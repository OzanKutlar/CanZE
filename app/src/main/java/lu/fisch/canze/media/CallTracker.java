package lu.fisch.canze.media;

import android.Manifest;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.PendingIntent;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.telecom.TelecomManager;

import androidx.core.content.ContextCompat;

import lu.fisch.canze.activities.MainActivity;

/**
 * Hand-off between MediaListenerService, which sees call notifications, and the HUD, which
 * shows them. A process-wide singleton because the service and the activity share no
 * other channel. All state is confined to the main thread; only the post* methods may be
 * called from other threads.
 */
public final class CallTracker {

    /** After an answer or decline, re-posts of that call are ignored for this long. */
    private static final long HANDLED_GUARD_MS = 2000L;

    private static CallTracker instance;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // Main thread only.
    private IncomingCall current;
    private IncomingCallListener listener;
    private String handledKey;
    private long handledAtMs;

    private CallTracker() {
    }

    public static synchronized CallTracker getInstance() {
        if (instance == null) instance = new CallTracker();
        return instance;
    }

    /** Call notifications are only read from Android 5.0 on, like the media player. */
    public static boolean isSupported() {
        return MediaAccess.isSupported();
    }

    // ------------------------------------------------------------------ listener service side

    /** Any thread: a call is ringing. */
    public void postRinging(final IncomingCall call) {
        if (call == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                onRinging(call);
            }
        });
    }

    /** Any thread: the notification with this key is gone or no longer rings. */
    public void postEnded(final String key) {
        if (key == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                onEnded(key);
            }
        });
    }

    /** Any thread: the listener lost access, so nothing it reported can be trusted any more. */
    public void postReset() {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                clearCurrent();
            }
        });
    }

    // ------------------------------------------------------------------ HUD side (main thread)

    /** Replays the current state at once, so a call that is already ringing appears. */
    public void setListener(IncomingCallListener next) {
        listener = next;
        if (next == null) return;
        if (current != null) {
            next.onIncomingCall(current);
        } else {
            next.onCallCleared();
        }
    }

    public void clearListener(IncomingCallListener old) {
        if (listener == old) listener = null;
    }

    public IncomingCall getCurrent() {
        return current;
    }

    /** @return false when nothing could answer the call, so the user must use the phone */
    public boolean accept(Context context) {
        if (context == null) return false;
        IncomingCall call = takeCurrent();
        if (call == null) return false;
        if (send(call.acceptIntent, "answer")) return true;
        return call.systemCall && telecomAccept(context);
    }

    /** @return false when nothing could decline the call, so the user must use the phone */
    public boolean decline(Context context) {
        if (context == null) return false;
        IncomingCall call = takeCurrent();
        if (call == null) return false;
        if (send(call.declineIntent, "decline")) return true;
        return call.systemCall && telecomEnd(context);
    }

    // ------------------------------------------------------------------ state

    private void onRinging(IncomingCall call) {
        if (isRecentlyHandled(call.key)) return;
        current = call;
        IncomingCallListener l = listener;
        if (l != null) l.onIncomingCall(call);
    }

    private void onEnded(String key) {
        IncomingCall call = current;
        if (call == null || !call.key.equals(key)) return;
        clearCurrent();
    }

    /** Removes the call from the HUD and remembers it, so a late re-post does not bring it back. */
    private IncomingCall takeCurrent() {
        IncomingCall call = current;
        if (call == null) return null;
        handledKey = call.key;
        handledAtMs = SystemClock.elapsedRealtime();
        clearCurrent();
        return call;
    }

    private void clearCurrent() {
        if (current == null) return;
        current = null;
        IncomingCallListener l = listener;
        if (l != null) l.onCallCleared();
    }

    private boolean isRecentlyHandled(String key) {
        return key.equals(handledKey)
                && SystemClock.elapsedRealtime() - handledAtMs < HANDLED_GUARD_MS;
    }

    // ------------------------------------------------------------------ actions

    private static boolean send(PendingIntent intent, String what) {
        if (intent == null) return false;
        try {
            intent.send();
            return true;
        } catch (PendingIntent.CanceledException e) {
            debug(what + " action was cancelled by the calling app");
            return false;
        } catch (RuntimeException e) {
            debug(what + " action failed: " + e.getMessage());
            return false;
        }
    }

    @SuppressLint("MissingPermission")
    @TargetApi(Build.VERSION_CODES.O)
    private static boolean telecomAccept(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        TelecomManager telecom = telecomOf(context);
        if (telecom == null) return false;
        try {
            telecom.acceptRingingCall();
            return true;
        } catch (SecurityException e) {
            debug("telecom answer refused: " + e.getMessage());
            return false;
        }
    }

    @SuppressLint("MissingPermission")
    @TargetApi(Build.VERSION_CODES.P)
    private static boolean telecomEnd(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false;
        TelecomManager telecom = telecomOf(context);
        if (telecom == null) return false;
        try {
            return telecom.endCall();
        } catch (SecurityException e) {
            debug("telecom hang-up refused: " + e.getMessage());
            return false;
        }
    }

    /** TelecomManager, but only once the user granted the answer permission. */
    @TargetApi(Build.VERSION_CODES.O)
    private static TelecomManager telecomOf(Context context) {
        int granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS);
        if (granted != PackageManager.PERMISSION_GRANTED) {
            debug("no permission to answer calls directly");
            return null;
        }
        Object service = context.getSystemService(Context.TELECOM_SERVICE);
        return service instanceof TelecomManager ? (TelecomManager) service : null;
    }

    private static void debug(String message) {
        MainActivity.debug("Calls: " + message);
    }
}
