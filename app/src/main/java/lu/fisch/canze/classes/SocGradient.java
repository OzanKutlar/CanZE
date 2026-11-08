package lu.fisch.canze.classes;

/**
 * State of charge colour for dark backgrounds: green at 100 %, yellow at 40 %, red at 20 %
 * and grey at 0 %, interpolated linearly in RGB between those anchors.
 * No Android dependencies, so it is unit tested.
 */
public final class SocGradient {

    public static final int COLOR_FULL = 0xFF00C800;
    public static final int COLOR_MID = 0xFFC8C800;
    public static final int COLOR_LOW = 0xFFC80000;
    public static final int COLOR_EMPTY = 0xFF5A5A5A;

    private static final int FULL_HUNDREDTHS = 10000;
    private static final int MID_HUNDREDTHS = 4000;
    private static final int LOW_HUNDREDTHS = 2000;

    private SocGradient() {
    }

    /** @param hundredths state of charge in 0.01 % steps; out-of-range values are clamped */
    public static int colorFor(int hundredths) {
        int soc = Math.max(0, Math.min(FULL_HUNDREDTHS, hundredths));
        if (soc >= MID_HUNDREDTHS) {
            return lerp(COLOR_MID, COLOR_FULL, soc - MID_HUNDREDTHS, FULL_HUNDREDTHS - MID_HUNDREDTHS);
        }
        if (soc >= LOW_HUNDREDTHS) {
            return lerp(COLOR_LOW, COLOR_MID, soc - LOW_HUNDREDTHS, MID_HUNDREDTHS - LOW_HUNDREDTHS);
        }
        return lerp(COLOR_EMPTY, COLOR_LOW, soc, LOW_HUNDREDTHS);
    }

    private static int lerp(int from, int to, int step, int steps) {
        return 0xFF000000
                | (channel(from, to, 16, step, steps) << 16)
                | (channel(from, to, 8, step, steps) << 8)
                | channel(from, to, 0, step, steps);
    }

    private static int channel(int from, int to, int shift, int step, int steps) {
        int a = (from >> shift) & 0xFF;
        int b = (to >> shift) & 0xFF;
        if (steps <= 0) return b;
        return a + Math.round((b - a) * (step / (float) steps));
    }
}
