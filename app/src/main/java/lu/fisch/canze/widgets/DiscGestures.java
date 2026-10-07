package lu.fisch.canze.widgets;

import android.annotation.SuppressLint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;

import androidx.core.view.ViewCompat;

/**
 * Touch handling for the vinyl. A tap clicks (play/pause through the view's own click
 * listener); a horizontal drag is reported as an offset, then as a release that either
 * commits (far enough, or a quick flick) or not. Holding the disc still for the long-press
 * timeout starts scrubbing: finger rotation around the centre is reported in degrees
 * (positive = clockwise) until the finger lifts. The disc squeezes while pressed and ticks
 * once when a drag is far enough to count. Moving or seeking the record is up to the callback.
 */
public final class DiscGestures implements View.OnTouchListener {

    public interface Callback {
        /** Horizontal finger travel since touch-down, in px (positive = right). */
        void onDrag(float offsetPx);

        /** End of a drag; {@code commit} is true for a long enough drag or a flick. */
        void onRelease(float offsetPx, boolean commit);

        /**
         * The finger was held still for the long-press timeout.
         *
         * @return true to start scrubbing, false when seeking is not possible right now
         */
        boolean onScrubStart();

        /** Finger rotation around the disc centre since the last report; positive is clockwise. */
        void onScrub(float deltaDegrees);

        /** End of scrubbing; {@code commit} is false when the system cancelled the gesture. */
        void onScrubEnd(boolean commit);
    }

    private static final int STATE_IDLE = 0;
    private static final int STATE_PRESSED = 1;
    private static final int STATE_SWIPING = 2;
    private static final int STATE_SCROLLED = 3;
    private static final int STATE_SCRUBBING = 4;
    /** Long press reached but refused: the rest of the gesture is ignored (and is no tap). */
    private static final int STATE_HELD = 5;

    private static final float PRESSED_SCALE = 0.95f;
    private static final long PRESS_MS = 90L;
    private static final long RELEASE_MS = 260L;
    private static final float COMMIT_FRACTION = 0.22f;
    private static final float MIN_COMMIT_DP = 48f;
    private static final float FLING_DP_PER_SECOND = 700f;
    private static final int VELOCITY_UNITS_MS = 1000;
    /** Near the spindle the finger angle is meaningless; ignore that spot while scrubbing. */
    private static final float SCRUB_DEAD_ZONE_FRACTION = 0.15f;
    private static final Interpolator PRESS_INTERPOLATOR = new DecelerateInterpolator();
    private static final Interpolator RELEASE_INTERPOLATOR = new OvershootInterpolator(2.5f);

    private final View view;
    private final Callback callback;
    private final float touchSlop;
    private final float density;
    private final long longPressMs;
    private final int[] screenLocation = new int[2];
    private final Runnable longPressTask = new Runnable() {
        @Override
        public void run() {
            onLongPress();
        }
    };

    private VelocityTracker velocity;
    private int state = STATE_IDLE;
    private float downX;
    private float downY;
    private boolean armed;
    private float lastAngle;
    private boolean hasAngle;

    private DiscGestures(View view, Callback callback) {
        this.view = view;
        this.callback = callback;
        this.touchSlop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
        this.density = view.getResources().getDisplayMetrics().density;
        this.longPressMs = ViewConfiguration.getLongPressTimeout();
    }

    @SuppressLint("ClickableViewAccessibility")
    public static void attach(View view, Callback callback) {
        if (view == null || callback == null) {
            throw new IllegalArgumentException("view and callback are required");
        }
        view.setOnTouchListener(new DiscGestures(view, callback));
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        if (!view.isEnabled()) return false;
        track(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                onDown(view, event);
                break;
            case MotionEvent.ACTION_MOVE:
                onMove(view, event);
                break;
            case MotionEvent.ACTION_UP:
                onUp(view, event);
                break;
            case MotionEvent.ACTION_CANCEL:
                onCancel(view);
                break;
            default:
                break;
        }
        return true;
    }

    // ------------------------------------------------------------------ phases

    private void onDown(View view, MotionEvent event) {
        downX = event.getRawX();
        downY = event.getRawY();
        state = STATE_PRESSED;
        armed = false;
        hasAngle = false;
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        ViewCompat.animate(view).cancel();
        animateScale(view, PRESSED_SCALE, PRESS_MS, PRESS_INTERPOLATOR);
        cancelLongPress();
        view.postDelayed(longPressTask, longPressMs);
    }

    private void onMove(View view, MotionEvent event) {
        if (state == STATE_SCRUBBING) {
            scrub(view, event);
            return;
        }
        float dx = event.getRawX() - downX;
        float dy = event.getRawY() - downY;
        if (state == STATE_PRESSED) classify(view, dx, dy);
        if (state == STATE_SWIPING) drag(view, dx);
    }

    private void onUp(View view, MotionEvent event) {
        if (state == STATE_SCRUBBING) {
            finish();
            callback.onScrubEnd(true);
            return;
        }
        if (state == STATE_SWIPING) {
            float dx = event.getRawX() - downX;
            boolean commit = Math.abs(dx) >= commitDistance(view) || isFling(dx);
            finish();
            callback.onRelease(dx, commit);
            return;
        }
        boolean tap = state == STATE_PRESSED && isInside(view, event);
        animateScale(view, 1f, RELEASE_MS, RELEASE_INTERPOLATOR);
        finish();
        if (tap) view.performClick();
    }

    /** Decides once per gesture: horizontal beyond the slop is a swipe, vertical is not ours. */
    private void classify(View view, float dx, float dy) {
        if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
            state = STATE_SWIPING;
            cancelLongPress();
            disallowParentIntercept(view);
            animateScale(view, 1f, RELEASE_MS, RELEASE_INTERPOLATOR);
        } else if (Math.abs(dy) > touchSlop) {
            state = STATE_SCROLLED;
            cancelLongPress();
            animateScale(view, 1f, RELEASE_MS, RELEASE_INTERPOLATOR);
        }
    }

    private void drag(View view, float dx) {
        callback.onDrag(dx);
        boolean reached = Math.abs(dx) >= commitDistance(view);
        if (reached == armed) return;
        armed = reached;
        if (reached) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    // ------------------------------------------------------------------ scrubbing

    /** The finger stayed put for the long-press timeout: start scrubbing if the callback agrees. */
    private void onLongPress() {
        if (state != STATE_PRESSED) return;
        animateScale(view, 1f, RELEASE_MS, RELEASE_INTERPOLATOR);
        if (!callback.onScrubStart()) {
            state = STATE_HELD;
            return;
        }
        state = STATE_SCRUBBING;
        hasAngle = false;
        disallowParentIntercept(view);
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private void scrub(View view, MotionEvent event) {
        float angle = fingerAngle(view, event);
        if (Float.isNaN(angle)) {
            hasAngle = false;
            return;
        }
        if (hasAngle) {
            float delta = ScrubMath.unwrapDelta(lastAngle, angle);
            if (delta != 0f) callback.onScrub(delta);
        }
        lastAngle = angle;
        hasAngle = true;
    }

    /**
     * Finger angle around the disc centre in screen degrees (grows clockwise, as screen y
     * points down), or NaN inside the dead zone around the spindle.
     */
    private float fingerAngle(View view, MotionEvent event) {
        view.getLocationOnScreen(screenLocation);
        float halfWidth = view.getWidth() * view.getScaleX() / 2f;
        float halfHeight = view.getHeight() * view.getScaleY() / 2f;
        float rx = event.getRawX() - (screenLocation[0] + halfWidth);
        float ry = event.getRawY() - (screenLocation[1] + halfHeight);
        float deadZone = Math.min(halfWidth, halfHeight) * SCRUB_DEAD_ZONE_FRACTION;
        if (rx * rx + ry * ry < deadZone * deadZone) return Float.NaN;
        return (float) Math.toDegrees(Math.atan2(ry, rx));
    }

    // ------------------------------------------------------------------ helpers

    private float commitDistance(View view) {
        return Math.max(MIN_COMMIT_DP * density, view.getWidth() * COMMIT_FRACTION);
    }

    private boolean isFling(float dx) {
        if (velocity == null || dx == 0f) return false;
        velocity.computeCurrentVelocity(VELOCITY_UNITS_MS);
        float vx = velocity.getXVelocity();
        return Math.abs(vx) >= FLING_DP_PER_SECOND * density && (vx > 0f) == (dx > 0f);
    }

    private static boolean isInside(View view, MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        return x >= 0f && y >= 0f && x <= view.getWidth() && y <= view.getHeight();
    }

    private static void disallowParentIntercept(View view) {
        ViewParent parent = view.getParent();
        if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
    }

    /** Tracks in screen coordinates: the disc itself moves under the finger. */
    private void track(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            recycleVelocity();
            velocity = VelocityTracker.obtain();
        }
        if (velocity == null) return;
        MotionEvent screen = MotionEvent.obtain(event);
        screen.setLocation(event.getRawX(), event.getRawY());
        velocity.addMovement(screen);
        screen.recycle();
    }

    private static void animateScale(View view, float scale, long duration, Interpolator interpolator) {
        ViewCompat.animate(view).scaleX(scale).scaleY(scale)
                .setDuration(duration).setInterpolator(interpolator).start();
    }

    private void onCancel(View view) {
        boolean wasSwiping = state == STATE_SWIPING;
        boolean wasScrubbing = state == STATE_SCRUBBING;
        animateScale(view, 1f, RELEASE_MS, RELEASE_INTERPOLATOR);
        finish();
        if (wasSwiping) callback.onRelease(0f, false);
        if (wasScrubbing) callback.onScrubEnd(false);
    }

    private void cancelLongPress() {
        view.removeCallbacks(longPressTask);
    }

    private void finish() {
        cancelLongPress();
        state = STATE_IDLE;
        armed = false;
        hasAngle = false;
        recycleVelocity();
    }

    private void recycleVelocity() {
        if (velocity == null) return;
        velocity.recycle();
        velocity = null;
    }
}
