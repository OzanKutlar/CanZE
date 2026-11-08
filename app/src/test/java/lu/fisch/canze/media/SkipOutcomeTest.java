package lu.fisch.canze.media;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SkipOutcomeTest {

    private static final String KEY = "Spotify|Song";

    @Test
    public void restartIsExpectedOnlyPastTheThreshold() {
        assertFalse(SkipOutcome.expectsRestart(0L));
        assertFalse(SkipOutcome.expectsRestart(3000L));
        assertTrue(SkipOutcome.expectsRestart(3001L));
        assertTrue(SkipOutcome.expectsRestart(60000L));
    }

    @Test
    public void sameSongBackAtTheStartIsARestart() {
        assertTrue(SkipOutcome.isRestart(KEY, 60000L, 1000L, KEY, 120L, 1050L));
    }

    @Test
    public void newSongIsNoRestart() {
        assertFalse(SkipOutcome.isRestart(KEY, 60000L, 1000L, "Spotify|Other", 0L, 1050L));
    }

    @Test
    public void reportFromBeforeTheCommandIsIgnored() {
        assertFalse(SkipOutcome.isRestart(KEY, 60000L, 1000L, KEY, 120L, 900L));
    }

    @Test
    public void positionStillMidSongIsNoRestart() {
        assertFalse(SkipOutcome.isRestart(KEY, 60000L, 1000L, KEY, 60400L, 1050L));
    }

    @Test
    public void commandNearTheStartNeverCountsAsRestart() {
        assertFalse(SkipOutcome.isRestart(KEY, 2000L, 1000L, KEY, 100L, 1050L));
    }

    @Test
    public void missingKeysNeverMatch() {
        assertFalse(SkipOutcome.isRestart(null, 60000L, 1000L, KEY, 0L, 1050L));
        assertFalse(SkipOutcome.isJumpBack(KEY, 60000L, 1000L, null, 0L, 1050L));
    }

    @Test
    public void jumpBackNeedsARealMove() {
        assertTrue(SkipOutcome.isJumpBack(KEY, 2000L, 1000L, KEY, 0L, 1050L));
        assertFalse(SkipOutcome.isJumpBack(KEY, 2000L, 1000L, KEY, 1500L, 1050L));
        assertFalse(SkipOutcome.isJumpBack(KEY, 2000L, 1000L, KEY, -1L, 1050L));
    }

    @Test
    public void rewindIsBackwardsAndBounded() {
        assertEquals(-360f, SkipOutcome.rewindDegrees(0L), 0.01f);
        assertEquals(-720f, SkipOutcome.rewindDegrees(60000L), 0.01f);
        assertEquals(-1080f, SkipOutcome.rewindDegrees(600000L), 0.01f);
        assertEquals(-360f, SkipOutcome.rewindDegrees(-5000L), 0.01f);
    }
}
