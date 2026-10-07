package lu.fisch.canze.widgets;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ScrubMathTest {

    private static final float EPS = 1e-3f;
    private static final long DURATION = 200000L;

    @Test
    public void unwrapsAcrossTheSeam() {
        assertEquals(20f, ScrubMath.unwrapDelta(170f, -170f), EPS);
        assertEquals(-20f, ScrubMath.unwrapDelta(-170f, 170f), EPS);
        assertEquals(10f, ScrubMath.unwrapDelta(0f, 10f), EPS);
        assertEquals(-10f, ScrubMath.unwrapDelta(10f, 0f), EPS);
    }

    @Test
    public void invalidAnglesGiveNoMovement() {
        assertEquals(0f, ScrubMath.unwrapDelta(Float.NaN, 10f), 0f);
        assertEquals(0f, ScrubMath.unwrapDelta(0f, Float.POSITIVE_INFINITY), 0f);
        assertEquals(0L, ScrubMath.degreesToMs(Float.NaN));
    }

    @Test
    public void oneTurnIsThirtySeconds() {
        assertEquals(30000L, ScrubMath.degreesToMs(360f));
        assertEquals(-15000L, ScrubMath.degreesToMs(-180f));
        assertEquals(360f, ScrubMath.msToDegrees(30000L), EPS);
    }

    @Test
    public void targetIsClampedToTheTrack() {
        assertEquals(90000L, ScrubMath.target(60000L, 360f, DURATION));
        assertEquals(0L, ScrubMath.target(10000L, -720f, DURATION));
        assertEquals(DURATION, ScrubMath.target(190000L, 720f, DURATION));
    }

    @Test
    public void accumulatorStaysBoundedAndReversesAtOnce() {
        float degrees = 0f;
        for (int i = 0; i < 10000; i++) {
            degrees = ScrubMath.clampDegrees(60000L, degrees + 90f, DURATION);
        }
        assertEquals(ScrubMath.msToDegrees(140000L), degrees, EPS);
        assertEquals(DURATION, ScrubMath.target(60000L, degrees, DURATION));
        degrees = ScrubMath.clampDegrees(60000L, degrees - 36f, DURATION);
        assertEquals(197000L, ScrubMath.target(60000L, degrees, DURATION));
    }

    @Test
    public void unknownDurationDisablesScrubbing() {
        assertEquals(0f, ScrubMath.clampDegrees(1000L, 90f, 0L), 0f);
        assertEquals(1000L, ScrubMath.target(1000L, 90f, 0L));
    }

    @Test
    public void detentsAreFiveSecondSteps() {
        assertEquals(0L, ScrubMath.detent(-5L, 5000L));
        assertEquals(2L, ScrubMath.detent(14999L, 5000L));
        assertEquals(3L, ScrubMath.detent(15000L, 5000L));
        assertEquals(0L, ScrubMath.detent(15000L, 0L));
    }
}
