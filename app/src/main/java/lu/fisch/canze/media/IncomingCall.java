package lu.fisch.canze.media;

import android.app.PendingIntent;
import android.graphics.Bitmap;

/**
 * Immutable snapshot of one ringing call, as announced by the calling app's notification.
 * Name, photo and both intents are optional; key and package are always present.
 */
public final class IncomingCall {

    /** StatusBarNotification key: identifies the call across notification updates. */
    public final String key;
    public final String packageName;
    /** Display name, or null when the notification does not carry one. */
    public final String callerName;
    /** Downscaled caller photo, or null. Owned by this snapshot and never recycled. */
    public final Bitmap photo;
    public final PendingIntent acceptIntent;
    public final PendingIntent declineIntent;
    public final boolean whatsApp;
    /** True for the phone app: TelecomManager may stand in for a missing action. */
    public final boolean systemCall;

    public IncomingCall(String key, String packageName, String callerName, Bitmap photo,
                        PendingIntent acceptIntent, PendingIntent declineIntent,
                        boolean whatsApp, boolean systemCall) {
        if (key == null || packageName == null) {
            throw new IllegalArgumentException("key and packageName are required");
        }
        this.key = key;
        this.packageName = packageName;
        this.callerName = callerName;
        this.photo = photo;
        this.acceptIntent = acceptIntent;
        this.declineIntent = declineIntent;
        this.whatsApp = whatsApp;
        this.systemCall = systemCall;
    }
}
