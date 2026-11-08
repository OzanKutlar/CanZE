package lu.fisch.canze.media;

/**
 * Pure decisions around "previous". Most players restart the current song when it has
 * played for more than a few seconds and only go back a track near its start.
 * No Android dependencies, so it is unit tested.
 */
public final class SkipOutcome {

    /** Past this position most players restart the song on "previous". */
    public static final long RESTART_THRESHOLD_MS = 3000L;
    /** A same-song report below this position after "previous" counts as a restart. */
    public static final long RESTART_DETECT_MS = 2500L;
    /** A jump back must cover at least this much to count (filters ordinary updates). */
    public static final long MIN_JUMP_BACK_MS = 1000L;
    /** One record turn per 30 s of rewound playback, as with scrubbing. */
    public static final float DEGREES_PER_MS = 360f / 30000f;
    public static final float MIN_REWIND_DEGREES = 360f;
    public static final float MAX_REWIND_DEGREES = 1080f;

    private SkipOutcome() {
    }

    /** True when "previous" at this position will most likely restart the song. */
    public static boolean expectsRestart(long positionMs) {
        return positionMs > RESTART_THRESHOLD_MS;
    }

    /**
     * True when a player report, measured after a command, shows the same song at least
     * {@link #MIN_JUMP_BACK_MS} earlier than when the command was sent.
     *
     * @param sentKey track key when the command was sent
     * @param sentPositionMs position when the command was sent
     * @param sentAtMs when the command was sent (elapsedRealtime)
     * @param nextKey track key in the new report
     * @param positionMs reported position
     * @param updatedAtMs when the player measured that position (elapsedRealtime)
     */
    public static boolean isJumpBack(String sentKey, long sentPositionMs, long sentAtMs,
                                     String nextKey, long positionMs, long updatedAtMs) {
        if (sentKey == null || !sentKey.equals(nextKey)) return false;
        if (updatedAtMs < sentAtMs || positionMs < 0L) return false;
        return positionMs + MIN_JUMP_BACK_MS <= sentPositionMs;
    }

    /** A mid-song "previous" answered with the same song back at its very start. */
    public static boolean isRestart(String sentKey, long sentPositionMs, long sentAtMs,
                                    String nextKey, long positionMs, long updatedAtMs) {
        return expectsRestart(sentPositionMs)
                && positionMs < RESTART_DETECT_MS
                && isJumpBack(sentKey, sentPositionMs, sentAtMs, nextKey, positionMs, updatedAtMs);
    }

    /** How far the record spins back (negative = counter-clockwise) for a rewind of this length. */
    public static float rewindDegrees(long rewoundMs) {
        long safe = Math.max(0L, rewoundMs);
        float raw = safe * DEGREES_PER_MS;
        return -Math.max(MIN_REWIND_DEGREES, Math.min(MAX_REWIND_DEGREES, raw));
    }
}
