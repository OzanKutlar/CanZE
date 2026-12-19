package lu.fisch.canze.classes;

import org.junit.Test;
import static org.junit.Assert.*;
import static lu.fisch.canze.classes.FluenceSignal.*;

public class FluenceLimitCheckTest {
    private final ChargeSession session=new ChargeSession(null);
    private final FluenceRun r=new FluenceRun(session,0,FluenceRun.Mode.CHECK);
    private long time;

    private String reply(FluenceSignal expected,String data,String error) {
        FluenceSignal p=r.next();
        assertEquals(expected,p);
        assertTrue(p.request.matches("22[0-9A-F]{4}"));
        time+=500L;
        String row=r.accept(p,data,error,time,time,300L);
        assertEquals(10,row.trim().split("\t",-1).length);
        return row;
    }

    @Test public void readsAreBoundToDifferentControllers() {
        assertEquals("792/793",BCB_AC_CFG.address());
        assertEquals("225070",BCB_AC_CFG.request);
        assertEquals("7E4/7EC",EVC_SLOW_READ.address());
        assertEquals("22310F",EVC_SLOW_READ.request);
        assertEquals("792/793",BCB_MAX.address());
        assertEquals(BCB_MAX.request,EVC_SLOW_READ.request);
        assertNull(BCB_AC_CFG.payload("625070"));
        assertNull(BCB_AC_CFG.payload("62310F10"));
        assertNull(EVC_SLOW_READ.payload("7F2212"));
        assertTrue(Double.isNaN(BCB_AC_CFG.value(BCB_AC_CFG.payload("62507010"))));
        assertTrue(Double.isNaN(EVC_SLOW_READ.value(EVC_SLOW_READ.payload("62310F5D"))));
        assertFalse(BCB_AC_CFG.describe(BCB_AC_CFG.payload("62507010")).contains("16 A"));
    }

    @Test public void onePassUsesSyntheticNewValuesWithoutInventingUnits() {
        reply(BCB_INPUT,"6231059B","");
        reply(BCB_AC_CFG,"6250700010","");
        reply(EVC_TYPE,"62310702","");
        r.mark("test");
        reply(BCB_POWER,"62310D24","");
        reply(PACK_V,"62320302FE","");
        reply(BCB_SLOW,"6231335D","");
        assertFalse(r.checkFinished());
        reply(EVC_SLOW_READ,"62310F5D","");
        assertTrue(r.checkFinished());
        assertNull(r.next());
        String report=r.totals(time);
        assertEquals(report,r.display(time));
        assertTrue(report.contains("BCB 5070   Read reply 0x0010"));
        assertTrue(report.contains("EVC 310F   Read reply 0x5D"));
        assertTrue(report.contains("15.50 A AC"));
        assertTrue(report.contains("7/7 attempted"));
        assertTrue(report.contains("No settings changed"));
        assertTrue(report.contains("meaning on this Fluence is unverified"));
        assertEquals(0,session.coverageMs());
    }

    @Test public void timeoutsAndRefusalsStayDistinctAndDoNotLoop() {
        reply(BCB_INPUT,"","Timeout");
        reply(BCB_AC_CFG,"7F2212","");
        reply(EVC_TYPE,"62310702","");
        assertTrue(r.display(time).contains("3/7 attempted"));
        assertTrue(r.display(time).contains("EVC 310F   No result"));
        reply(BCB_POWER,"","Timeout");
        reply(PACK_V,"","Timeout");
        reply(BCB_SLOW,"","Timeout");
        reply(EVC_SLOW_READ,"7F2222","");
        assertTrue(r.totals(time).contains("Read rejected here (NRC 12)"));
        assertTrue(r.totals(time).contains("Conditions not met (NRC 22)"));
        assertTrue(r.totals(time).contains("charger rejected the Zoe field"));
        assertTrue(r.totals(time).contains("AC input   Timeout"));
        assertTrue(r.checkFinished());
        assertNull(r.next());
    }

    @Test public void normalVisitsNeverRequestTheNewFields() {
        for (FluenceRun.Mode mode:FluenceRun.Mode.values()) {
            if (mode==FluenceRun.Mode.CHECK) continue;
            FluenceRun normal=new FluenceRun(session,0,mode);
            for (int i=0;i<400;i++) {
                FluenceSignal signal=normal.next();
                assertFalse(signal==BCB_AC_CFG || signal==EVC_SLOW_READ);
                assertFalse(normal.checkFinished());
            }
        }
    }
}
