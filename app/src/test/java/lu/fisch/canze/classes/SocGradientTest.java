package lu.fisch.canze.classes;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SocGradientTest {

    @Test
    public void anchorsAreExact() {
        assertEquals(SocGradient.COLOR_FULL, SocGradient.colorFor(10000));
        assertEquals(SocGradient.COLOR_MID, SocGradient.colorFor(4000));
        assertEquals(SocGradient.COLOR_LOW, SocGradient.colorFor(2000));
        assertEquals(SocGradient.COLOR_EMPTY, SocGradient.colorFor(0));
    }

    @Test
    public void greenToYellowAddsRed() {
        int c = SocGradient.colorFor(7000);
        assertEquals(100, red(c));
        assertEquals(200, green(c));
        assertEquals(0, blue(c));
    }

    @Test
    public void yellowToRedRemovesGreen() {
        int c = SocGradient.colorFor(3000);
        assertEquals(200, red(c));
        assertEquals(100, green(c));
        assertEquals(0, blue(c));
    }

    @Test
    public void redToGreyMeetsHalfway() {
        int c = SocGradient.colorFor(1000);
        assertEquals(145, red(c));
        assertEquals(45, green(c));
        assertEquals(45, blue(c));
    }

    @Test
    public void outOfRangeIsClamped() {
        assertEquals(SocGradient.COLOR_FULL, SocGradient.colorFor(12000));
        assertEquals(SocGradient.COLOR_EMPTY, SocGradient.colorFor(-5));
    }

    @Test
    public void alwaysOpaque() {
        for (int soc = 0; soc <= 10000; soc += 50) {
            assertEquals(0xFF, SocGradient.colorFor(soc) >>> 24);
        }
    }

    @Test
    public void redRisesSteadilyFromFullToForty() {
        int previous = -1;
        for (int soc = 10000; soc >= 4000; soc -= 100) {
            int r = red(SocGradient.colorFor(soc));
            assertTrue(r >= previous);
            previous = r;
        }
    }

    private static int red(int c) {
        return (c >> 16) & 0xFF;
    }

    private static int green(int c) {
        return (c >> 8) & 0xFF;
    }

    private static int blue(int c) {
        return c & 0xFF;
    }
}
