package lu.fisch.canze.media;

import android.annotation.TargetApi;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Person;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

import lu.fisch.canze.activities.MainActivity;

/**
 * Reads a ringing call out of another app's notification. Works for the phone app and
 * WhatsApp alike: Android 12+ CallStyle extras are read by their literal keys (this app
 * compiles against API 28), older notifications by their category and action labels.
 * Runs on the listener's worker thread, because loading a photo may touch storage.
 */
@TargetApi(Build.VERSION_CODES.LOLLIPOP)
public final class CallNotificationParser {

    // Notification.CallStyle extras (API 31), by value.
    private static final String EXTRA_CALL_TYPE = "android.callType";
    private static final String EXTRA_CALL_PERSON = "android.callPerson";
    private static final String EXTRA_ANSWER_INTENT = "android.answerIntent";
    private static final String EXTRA_DECLINE_INTENT = "android.declineIntent";

    private static final int MAX_ACTIONS = 8;
    private static final int PHOTO_MAX_PX = 256;

    private final Context context;
    private final String ownPackage;

    public CallNotificationParser(Context context) {
        if (context == null) throw new IllegalArgumentException("context is required");
        this.context = context.getApplicationContext();
        this.ownPackage = this.context.getPackageName();
    }

    /**
     * @return the call this notification rings for, or null when it is not a ringing call
     * @throws RuntimeException when another app's extras cannot be unparcelled
     */
    public IncomingCall parse(StatusBarNotification sbn) {
        if (sbn == null) return null;
        String pkg = sbn.getPackageName();
        String key = sbn.getKey();
        Notification notification = sbn.getNotification();
        if (pkg == null || key == null || notification == null || pkg.equals(ownPackage)) return null;
        if (!looksLikeCall(notification, pkg)) return null;
        Bundle extras = notification.extras != null ? notification.extras : new Bundle();
        PendingIntent accept = intentExtra(extras, EXTRA_ANSWER_INTENT);
        PendingIntent decline = intentExtra(extras, EXTRA_DECLINE_INTENT);
        if (accept == null) accept = findAction(notification, CallActionMatcher.ROLE_ACCEPT);
        if (decline == null) decline = findAction(notification, CallActionMatcher.ROLE_DECLINE);
        if (!CallActionMatcher.isRinging(callTypeOf(extras), accept != null, decline != null)) return null;
        return new IncomingCall(key, pkg, callerName(extras), callerPhoto(notification, extras),
                accept, decline,
                CallActionMatcher.isWhatsAppPackage(pkg), CallActionMatcher.isDialerPackage(pkg));
    }

    // ------------------------------------------------------------------ classification

    private static boolean looksLikeCall(Notification notification, String pkg) {
        return Notification.CATEGORY_CALL.equals(notification.category)
                || CallActionMatcher.isCallPackage(pkg);
    }

    private static int callTypeOf(Bundle extras) {
        Object value = extras.get(EXTRA_CALL_TYPE);
        return value instanceof Integer ? (Integer) value : CallActionMatcher.CALL_TYPE_UNKNOWN;
    }

    private static PendingIntent intentExtra(Bundle extras, String key) {
        Object value = extras.get(key);
        return value instanceof PendingIntent ? (PendingIntent) value : null;
    }

    private static PendingIntent findAction(Notification notification, int role) {
        Notification.Action[] actions = notification.actions;
        if (actions == null) return null;
        int count = Math.min(actions.length, MAX_ACTIONS);
        for (int i = 0; i < count; i++) {
            Notification.Action action = actions[i];
            if (action == null || action.actionIntent == null || action.title == null) continue;
            if (CallActionMatcher.roleOf(action.title.toString()) == role) return action.actionIntent;
        }
        return null;
    }

    // ------------------------------------------------------------------ caller name

    private static String callerName(Bundle extras) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            String fromPerson = PersonApi28.nameOf(extras.get(EXTRA_CALL_PERSON));
            if (fromPerson != null) return fromPerson;
        }
        String big = trimToNull(extras.getCharSequence(Notification.EXTRA_TITLE_BIG));
        return big != null ? big : trimToNull(extras.getCharSequence(Notification.EXTRA_TITLE));
    }

    private static String trimToNull(CharSequence text) {
        if (text == null) return null;
        String trimmed = text.toString().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    // ------------------------------------------------------------------ caller photo

    private Bitmap callerPhoto(Notification notification, Bundle extras) {
        Drawable drawable = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            drawable = PersonApi28.iconOf(context, extras.get(EXTRA_CALL_PERSON));
        }
        if (drawable == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            drawable = loadLargeIcon(context, notification);
        }
        Bitmap photo = drawable != null ? toBitmap(drawable) : null;
        return photo != null ? photo : legacyLargeIcon(notification, extras);
    }

    @TargetApi(Build.VERSION_CODES.M)
    private static Drawable loadLargeIcon(Context context, Notification notification) {
        return loadIcon(context, notification.getLargeIcon());
    }

    @TargetApi(Build.VERSION_CODES.M)
    private static Drawable loadIcon(Context context, Icon icon) {
        if (icon == null) return null;
        try {
            return icon.loadDrawable(context);
        } catch (RuntimeException e) {
            debug("cannot load caller photo: " + e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static Bitmap legacyLargeIcon(Notification notification, Bundle extras) {
        Object value = extras.get(Notification.EXTRA_LARGE_ICON);
        if (value instanceof Bitmap) return scaleDown((Bitmap) value);
        return notification.largeIcon != null ? scaleDown(notification.largeIcon) : null;
    }

    private static Bitmap toBitmap(Drawable drawable) {
        if (drawable instanceof BitmapDrawable) {
            Bitmap bitmap = ((BitmapDrawable) drawable).getBitmap();
            return bitmap != null ? scaleDown(bitmap) : null;
        }
        int width = drawable.getIntrinsicWidth();
        int height = drawable.getIntrinsicHeight();
        if (width <= 0 || height <= 0) {
            width = PHOTO_MAX_PX;
            height = PHOTO_MAX_PX;
        }
        float scale = Math.min(1f, PHOTO_MAX_PX / (float) Math.max(width, height));
        int w = Math.max(1, Math.round(width * scale));
        int h = Math.max(1, Math.round(height * scale));
        try {
            Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            drawable.setBounds(0, 0, w, h);
            drawable.draw(new Canvas(bitmap));
            return bitmap;
        } catch (RuntimeException e) {
            debug("cannot draw caller photo: " + e.getMessage());
            return null;
        }
    }

    private static Bitmap scaleDown(Bitmap bitmap) {
        if (bitmap.isRecycled()) return null;
        int largest = Math.max(bitmap.getWidth(), bitmap.getHeight());
        if (largest <= 0) return null;
        if (largest <= PHOTO_MAX_PX) return bitmap;
        float scale = PHOTO_MAX_PX / (float) largest;
        try {
            return Bitmap.createScaledBitmap(bitmap,
                    Math.max(1, Math.round(bitmap.getWidth() * scale)),
                    Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
        } catch (RuntimeException e) {
            debug("cannot scale caller photo: " + e.getMessage());
            return null;
        }
    }

    private static void debug(String message) {
        MainActivity.debug("Calls: " + message);
    }

    /** android.app.Person only exists from API 28; kept apart so older devices never load it. */
    @TargetApi(Build.VERSION_CODES.P)
    private static final class PersonApi28 {

        private PersonApi28() {
        }

        static String nameOf(Object value) {
            if (!(value instanceof Person)) return null;
            return trimToNull(((Person) value).getName());
        }

        static Drawable iconOf(Context context, Object value) {
            if (!(value instanceof Person)) return null;
            return loadIcon(context, ((Person) value).getIcon());
        }
    }
}
