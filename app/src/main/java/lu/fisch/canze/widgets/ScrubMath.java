package lu.fisch.canze.widgets;

/**
 * Pure math for turning the vinyl to seek: angle unwrapping, degrees to time and clamping.
 * Kept free of Android types so it can be unit tested on the JVM.
 */
public final class ScrubMath {

    /** One full turn of the record moves playback by this much. */
    public static final long MS_PER_TURN = 30000L;

    private static final float DEGREES_PER_TURN = 360f;
    private static final float HALF_TURN = 180f;

    private ScrubMath() {
    }

    /**
     * Shortest signed rotation from {@code prevDeg} to {@code currDeg}, in (-180, 180].
     * Inputs are atan2 angles; non-finite input counts as no movement.
     */
    public static float unwrapDelta(float prevDeg, float currDeg) {
        if (!isFinite(prevDeg) || !isFinite(currDeg)) return 0f;
        float delta = (currDeg - prevDeg) % DEGREES_PER_TURN;
        if (delta > HALF_TURN) {
            delta -= DEGREES_PER_TURN;
        } else if (delta <= -HALF_TURN) {
            delta += DEGREES_PER_TURN;
        }
        return delta;
    }

    /** Playback time covered by a rotation; positive (clockwise) is forward. */
    public static long degreesToMs(float degrees) {
        if (!isFinite(degrees)) return 0L;
        return Math.round((double) degrees * MS_PER_TURN / DEGREES_PER_TURN);
    }

    /** Rotation that covers the given playback time. */
    public static float msToDegrees(long ms) {
        return (float) ((double) ms * DEGREES_PER_TURN / MS_PER_TURN);
    }

    /**
     * Bounds an accumulated rotation so that {@code baseMs} plus the rotation stays within
     * [0, duration]. Without a known duration no scrubbing is possible, so the result is 0.
     */
    public static float clampDegrees(long baseMs, float degrees, long durationMs) {
        if (durationMs <= 0L || !isFinite(degrees)) return 0f;
        long base = clampPosition(baseMs, durationMs);
        float min = msToDegrees(-base);
        float max = msToDegrees(durationMs - base);
        return Math.max(min, Math.min(max, degrees));
    }

    /** Position reached by turning {@code degrees} from {@code baseMs}, clamped to the track. */
    public static long target(long baseMs, float degrees, long durationMs) {
        if (durationMs <= 0L) return Math.max(0L, baseMs);
        long moved = clampPosition(baseMs, durationMs) + degreesToMs(degrees);
        return clampPosition(moved, durationMs);
    }

    /** Index of the step a position falls in; a change means a haptic detent was crossed. */
    public static long detent(long positionMs, long stepMs) {
        if (stepMs <= 0L) return 0L;
        return Math.max(0L, positionMs) / stepMs;
    }

    private static long clampPosition(long positionMs, long durationMs) {
        if (positionMs < 0L) return 0L;
        if (durationMs > 0L && positionMs > durationMs) return durationMs;
        return positionMs;
    }

    private static boolean isFinite(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }
}
