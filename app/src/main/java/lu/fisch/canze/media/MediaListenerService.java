package lu.fisch.canze.media;

import android.annotation.TargetApi;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import lu.fisch.canze.activities.MainActivity;

/**
 * Android only lets an app read other apps' media sessions when it owns an enabled
 * notification listener; for media, this service only has to exist. It also feeds the
 * Car HUD call card: ringing call notifications (phone app, WhatsApp, ...) are parsed on a
 * worker thread, since caller photos may need decoding, and handed to CallTracker.
 * Posts and removals share that thread, so they reach the HUD in order.
 */
@TargetApi(Build.VERSION_CODES.JELLY_BEAN_MR2)
public class MediaListenerService extends NotificationListenerService {

    private static final int MAX_SCANNED = 64;

    private HandlerThread callThread;
    private Handler callHandler;
    private CallNotificationParser parser;

    @Override
    public void onCreate() {
        super.onCreate();
        if (!CallTracker.isSupported()) return;
        parser = new CallNotificationParser(this);
        callThread = new HandlerThread("CanZE-calls");
        callThread.start();
        callHandler = new Handler(callThread.getLooper());
    }

    @Override
    public void onDestroy() {
        if (callThread != null) callThread.quit();
        callThread = null;
        callHandler = null;
        if (CallTracker.isSupported()) CallTracker.getInstance().postReset();
        super.onDestroy();
    }

    /** Picks up a call that was already ringing when the listener (re)connected. */
    @TargetApi(Build.VERSION_CODES.LOLLIPOP)
    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        runOnCallThread(new Runnable() {
            @Override
            public void run() {
                scanActive();
            }
        });
    }

    @TargetApi(Build.VERSION_CODES.N)
    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        if (CallTracker.isSupported()) CallTracker.getInstance().postReset();
    }

    @Override
    public void onNotificationPosted(final StatusBarNotification notification) {
        if (notification == null) return;
        runOnCallThread(new Runnable() {
            @Override
            public void run() {
                handlePosted(notification);
            }
        });
    }

    @Override
    public void onNotificationRemoved(final StatusBarNotification notification) {
        if (notification == null) return;
        runOnCallThread(new Runnable() {
            @Override
            public void run() {
                handleRemoved(notification);
            }
        });
    }

    // ------------------------------------------------------------------ worker thread

    @TargetApi(Build.VERSION_CODES.LOLLIPOP)
    private void handlePosted(StatusBarNotification notification) {
        CallNotificationParser current = parser;
        if (current == null) return;
        IncomingCall call;
        try {
            call = current.parse(notification);
        } catch (RuntimeException e) {
            // e.g. BadParcelableException from another app's custom extras
            MainActivity.debug("Calls: cannot read a notification from "
                    + notification.getPackageName() + ": " + e.getMessage());
            return;
        }
        CallTracker tracker = CallTracker.getInstance();
        if (call != null) {
            tracker.postRinging(call);
        } else {
            tracker.postEnded(notification.getKey());
        }
    }

    @TargetApi(Build.VERSION_CODES.LOLLIPOP)
    private void handleRemoved(StatusBarNotification notification) {
        CallTracker.getInstance().postEnded(notification.getKey());
    }

    @TargetApi(Build.VERSION_CODES.LOLLIPOP)
    private void scanActive() {
        StatusBarNotification[] active;
        try {
            active = getActiveNotifications();
        } catch (RuntimeException e) {
            MainActivity.debug("Calls: cannot list active notifications: " + e.getMessage());
            return;
        }
        if (active == null) return;
        int count = Math.min(active.length, MAX_SCANNED);
        for (int i = 0; i < count; i++) {
            if (active[i] != null) handlePosted(active[i]);
        }
    }

    /** No-op below Android 5.0, where the call card is not supported. */
    private void runOnCallThread(Runnable task) {
        Handler handler = callHandler;
        if (handler != null) handler.post(task);
    }
}
