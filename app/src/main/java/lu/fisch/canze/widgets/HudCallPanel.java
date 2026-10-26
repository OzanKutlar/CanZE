package lu.fisch.canze.widgets;

import android.Manifest;
import android.annotation.TargetApi;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;

import lu.fisch.canze.R;
import lu.fisch.canze.activities.MainActivity;
import lu.fisch.canze.media.CallActionMatcher;
import lu.fisch.canze.media.CallTracker;
import lu.fisch.canze.media.IncomingCall;
import lu.fisch.canze.media.IncomingCallListener;
import lu.fisch.canze.media.MediaAccess;

/**
 * Car HUD incoming-call card. While a call rings, the speed band slowly fades into a card:
 * the caller's photo blurred and darkened as the background, their avatar and name in the
 * middle, a red decline half on the left (press and hold) and a green answer half on the
 * right (tap). Answering or declining fades straight back to the speed.
 * Main thread only; every animation is settled on pause. Below Android 5.0 it never appears.
 */
public final class HudCallPanel implements IncomingCallListener {

    private static final long FADE_IN_MS = 600L;
    private static final long FADE_OUT_MS = 400L;
    private static final long DECLINE_HOLD_MS = 500L;
    private static final int DECLINE_STROKE_COLOR = 0xFFFFFFFF;
    private static final String PREFS_NAME = "hud_calls";
    private static final String PREF_ASKED_ANSWER = "asked_answer_permission";
    private static final int REQUEST_ANSWER_PERMISSION = 4711;
    private static final Interpolator ACCELERATE = new AccelerateInterpolator();
    private static final Interpolator DECELERATE = new DecelerateInterpolator();

    private final Activity activity;
    private final CallTracker tracker;
    private final String unknownCaller;

    private View speedContent;
    private View panel;
    private CallBackdropView backdrop;
    private CallAvatarView avatar;
    private TextView sourceView;
    private TextView nameView;
    private HoldProgressFrame declineCell;
    private View declineButton;
    private View acceptCell;
    private View acceptButton;

    private boolean shown;
    private boolean resumed;
    private boolean actionSent;
    private String shownKey;

    public HudCallPanel(Activity activity) {
        if (activity == null) throw new IllegalArgumentException("activity is required");
        this.activity = activity;
        this.unknownCaller = activity.getString(R.string.hud_call_unknown_caller);
        this.tracker = CallTracker.isSupported() ? CallTracker.getInstance() : null;
        bindViews();
        wireControls();
        settle();
    }

    // ------------------------------------------------------------------ lifecycle

    /** Subscribing replays the current state, so a call that is already ringing appears. */
    public void onResume() {
        if (tracker == null || resumed) return;
        resumed = true;
        maybeRequestAnswerPermission();
        tracker.setListener(this);
    }

    public void onPause() {
        if (tracker == null || !resumed) return;
        resumed = false;
        tracker.clearListener(this);
        settle();
    }

    public void release() {
        onPause();
    }

    // ------------------------------------------------------------------ IncomingCallListener

    @Override
    public void onIncomingCall(IncomingCall call) {
        if (call == null) return;
        if (!call.key.equals(shownKey)) {
            shownKey = call.key;
            actionSent = false;
        }
        applyContent(call);
        show(true);
    }

    @Override
    public void onCallCleared() {
        // Dialers reuse notification keys, so the next call must start fresh.
        shownKey = null;
        show(false);
    }

    // ------------------------------------------------------------------ setup

    private void bindViews() {
        speedContent = find(R.id.hudSpeedContent);
        panel = find(R.id.hudCallPanel);
        backdrop = find(R.id.hudCallBackdrop);
        avatar = find(R.id.hudCallAvatar);
        sourceView = find(R.id.hudCallSource);
        nameView = find(R.id.hudCallName);
        declineCell = find(R.id.hudCallDecline);
        declineButton = find(R.id.hudCallDeclineButton);
        acceptCell = find(R.id.hudCallAccept);
        acceptButton = find(R.id.hudCallAcceptButton);
    }

    private <T extends View> T find(int id) {
        T view = activity.findViewById(id);
        if (view == null) {
            throw new IllegalStateException("activity_hud.xml lacks call view 0x" + Integer.toHexString(id));
        }
        return view;
    }

    private void wireControls() {
        declineCell.setHoldDurationMs(DECLINE_HOLD_MS);
        declineCell.setStrokeColor(DECLINE_STROKE_COLOR);
        declineCell.setOnHoldCompleteListener(new HoldProgressFrame.OnHoldCompleteListener() {
            @Override
            public void onHoldComplete() {
                onDeclineHeld();
            }
        });
        acceptCell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onAcceptTapped();
            }
        });
        PressFeedback.attach(declineCell, declineButton);
        PressFeedback.attach(acceptCell, acceptButton);
    }

    // ------------------------------------------------------------------ actions

    private void onAcceptTapped() {
        if (!canAct()) return;
        actionSent = true;
        if (!tracker.accept(activity)) reportActionFailure();
    }

    private void onDeclineHeld() {
        if (!canAct()) return;
        actionSent = true;
        if (!tracker.decline(activity)) reportActionFailure();
    }

    /** One action per call, and only while the card is (still) on screen. */
    private boolean canAct() {
        return tracker != null && shown && !actionSent;
    }

    private void reportActionFailure() {
        Toast.makeText(activity, R.string.hud_call_action_failed, Toast.LENGTH_LONG).show();
    }

    // ------------------------------------------------------------------ content

    private void applyContent(IncomingCall call) {
        boolean named = !TextUtils.isEmpty(call.callerName);
        setText(nameView, named ? call.callerName : unknownCaller);
        sourceView.setText(call.whatsApp ? R.string.hud_call_source_whatsapp : R.string.hud_call_source_phone);
        avatar.setCaller(call.photo, named ? CallActionMatcher.initials(call.callerName) : null);
        backdrop.setPhoto(call.photo);
    }

    // ------------------------------------------------------------------ fading

    private void show(boolean visible) {
        if (visible == shown) return;
        shown = visible;
        if (visible) {
            fade(panel, speedContent, FADE_IN_MS, View.INVISIBLE);
        } else {
            fade(speedContent, panel, FADE_OUT_MS, View.GONE);
        }
    }

    /** The speed is hidden with INVISIBLE, so it keeps its size and its fitted text. */
    private void fade(View incoming, final View outgoing, long durationMs, final int hiddenVisibility) {
        ViewCompat.animate(incoming).cancel();
        ViewCompat.animate(outgoing).cancel();
        if (incoming.getVisibility() != View.VISIBLE) {
            incoming.setAlpha(0f);
            incoming.setVisibility(View.VISIBLE);
        }
        ViewCompat.animate(incoming).alpha(1f)
                .setDuration(durationMs).setInterpolator(DECELERATE).start();
        ViewCompat.animate(outgoing).alpha(0f)
                .setDuration(durationMs).setInterpolator(ACCELERATE)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        outgoing.setVisibility(hiddenVisibility);
                    }
                }).start();
    }

    /** Jumps every animation to its end state, so nothing animates in the background. */
    private void settle() {
        ViewCompat.animate(panel).cancel();
        ViewCompat.animate(speedContent).cancel();
        panel.setAlpha(1f);
        speedContent.setAlpha(1f);
        panel.setVisibility(shown ? View.VISIBLE : View.GONE);
        speedContent.setVisibility(shown ? View.INVISIBLE : View.VISIBLE);
        settleScale(declineButton);
        settleScale(acceptButton);
    }

    private static void settleScale(View view) {
        ViewCompat.animate(view).cancel();
        view.setScaleX(1f);
        view.setScaleY(1f);
    }

    // ------------------------------------------------------------------ permission

    /**
     * Asks once for the direct-answer permission, the fallback for phone apps without
     * answer/decline buttons. Only once notification access is on, since calls stay
     * invisible without it.
     */
    private void maybeRequestAnswerPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        if (!MediaAccess.isGranted(activity) || hasAnswerPermission()) return;
        SharedPreferences prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (prefs.getBoolean(PREF_ASKED_ANSWER, false)) return;
        prefs.edit().putBoolean(PREF_ASKED_ANSWER, true).apply();
        requestAnswerPermission();
    }

    @TargetApi(Build.VERSION_CODES.O)
    private boolean hasAnswerPermission() {
        return ContextCompat.checkSelfPermission(activity, Manifest.permission.ANSWER_PHONE_CALLS)
                == PackageManager.PERMISSION_GRANTED;
    }

    @TargetApi(Build.VERSION_CODES.O)
    private void requestAnswerPermission() {
        try {
            ActivityCompat.requestPermissions(activity,
                    new String[]{Manifest.permission.ANSWER_PHONE_CALLS}, REQUEST_ANSWER_PERMISSION);
        } catch (RuntimeException e) {
            MainActivity.debug("HUD calls: cannot request the answer permission: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ helpers

    private static void setText(TextView view, CharSequence text) {
        if (!TextUtils.equals(view.getText(), text)) view.setText(text);
    }
}
