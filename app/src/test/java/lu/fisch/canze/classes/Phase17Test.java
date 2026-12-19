package lu.fisch.canze.classes;

import org.junit.Test;
import static org.junit.Assert.*;
import static lu.fisch.canze.classes.FluenceSignal.*;

public class Phase17Test {
    private FluenceRun run=new FluenceRun(new ChargeSession(null),0);
    private long t;
    private String read(FluenceSignal signal,String raw) {
        t+=750;
        String row=run.accept(signal,raw,"",t,t,420);
        String[] fields=row.split("\t",-1);
        assertEquals(10,fields.length);
        assertEquals(raw,fields[6]);
        return fields[7];
    }

    private void bcb() {
        read(BCB_INPUT,"6231059B");
        read(BCB_SWITCH,"62310C05");
        read(BCB_POWER,"62310D24");
    }

    @Test public void recordedChargerIdentityAndSwitch() {
        String id=read(BCB_ID,"61803834323052044A46323833333252D3003069000A02010088");
        assertTrue(id.contains("8420R / hardware suffix 8332R / supplier JF2 / diag 04"));
        assertTrue(id.contains("software D300 / edition 3069 / calibration 000A"));
        assertTrue(id.contains("prefix codes 02 and 01"));
        assertTrue(read(BCB_SWITCH,"62310C01").contains("open / limit button released / LED on"));
        assertTrue(read(BCB_SWITCH,"62310C05").contains("closed / limit button released / LED on"));
        assertTrue(read(BCB_SWITCH,"62310C02").contains("open / limit button pressed / LED off"));
        assertFalse(read(BCB_SWITCH,"62310CFF").contains("pressed"));
        assertTrue(read(BCB_POWER,"62310D24").contains("3.60 kW candidate / 0x24"));
        assertTrue(read(BCB_POWER,"62310DA4").contains("3.60 kW"));
        assertFalse(read(BCB_MIN,"6231143F").contains("63 A"));
    }

    @Test public void fixedReadAddressesAndPartStrings() {
        for (FluenceSignal s:new FluenceSignal[]{EVC_BCB,EVC_BATTERY,EVC_MAINS,EVC_TYPE,EVC_MODE,EVC_ID})
            assertEquals("7E4/7EC",s.address());
        assertEquals("792/793",BCB_PARTS.address());
        assertEquals("21EF",BCB_PARTS.request);
        assertNull(BCB_PARTS.payload("61EF3031"));
        assertEquals("Hardware 0123456789 / software ABCDEFGHIJ",
            read(BCB_PARTS,"61EF303132333435363738394142434445464748494A"));
        assertEquals("223443",EVC_BCB.request);
        assertEquals("22310D",BCB_POWER.request);
        assertEquals("792/793",BCB_POWER.address());
        assertNull(EVC_BCB.payload("62310D24"));
        assertNull(EVC_BCB.payload("6234432400"));
        assertNull(EVC_MAINS.payload("62344523"));
        assertTrue(read(EVC_MAINS,"6234450023").contains("3.50 kW"));
        assertTrue(read(EVC_BATTERY,"62344414").contains("6.00 kW"));
        assertTrue(read(EVC_TYPE,"62310701").contains("10 A type"));
        assertTrue(read(EVC_TYPE,"62310702").contains("16 A type"));
        assertTrue(read(EVC_MODE,"6233EC06").contains("zero amp"));
        assertTrue(read(EVC_MODE,"6233EC03").contains("slow charge"));
        for(FluenceSignal s:new FluenceSignal[]{EVC_TYPE,EVC_BCB,EVC_BATTERY,EVC_MODE,BCB_SWITCH,
                BCB_POWER,BCB_SLOW}) assertTrue(Double.isNaN(s.value(s.payload(s.prefix+"FF"))));
        assertTrue(Double.isNaN(BCB_POWER.value(BCB_POWER.payload("62310D7F"))));
        assertTrue(Double.isNaN(EVC_MAINS.value(EVC_MAINS.payload("623445FFFF"))));
    }

    @Test public void groupsCountAgreementsAndDifferencesOnce() {
        for (int i=0;i<3;i++) {
            bcb();
            String detail=read(EVC_BCB,i==2?"62344320":"62344324");
            assertTrue(detail.contains(i==2?"minus 3443 0.40":"minus 3443 0.00"));
            assertFalse(read(EVC_BCB,"62344324").contains("minus"));
            read(EVC_TYPE,"62310702");
        }
        assertTrue(run.totals(t).contains("2/3 equal"));
        assertTrue(run.totals(t).contains("16 A type 3"));
        assertTrue(run.charger(t).contains("stop and export"));
        assertTrue(run.charger(t).contains("310D   BCB max   3.60 kW candidate"));
    }

    @Test public void idleAndOpenControlNeverCountAsLoaded() {
        read(BCB_INPUT,"62310501");
        read(BCB_SWITCH,"62310C01");
        read(BCB_POWER,"62310D00");
        read(EVC_BCB,"62344300");
        read(BCB_INPUT,"6231059B");
        read(BCB_SWITCH,"62310C01");
        read(BCB_POWER,"62310D24");
        read(EVC_BCB,"62344324");
        assertTrue(run.totals(t).contains("1 idle pairs"));
        assertTrue(run.totals(t).contains("0 loaded BCB groups"));
    }

    @Test public void failedOrSeparatedGroupsDoNotCarryOver() {
        bcb(); t+=5000; read(EVC_BCB,"62344324");
        bcb(); run.mark("change"); read(EVC_BCB,"62344324");
        bcb(); read(PLUG,"0000000000000000"); read(EVC_BCB,"62344324");
        bcb(); read(EVC_BCB,"7F2212"); read(EVC_BCB,"62344324");
        bcb(); read(EVC_BCB,"623443FF");
        bcb(); read(EVC_BCB,""); read(EVC_BCB,"62344324");
        assertTrue(run.totals(t).contains("no pairs"));
        assertTrue(run.charger(t).contains("Missing fresh EVC pairs"));
    }

    @Test public void hypothesisIsFreshAndDoesNotCreateEnergy() {
        read(PACK_V,"62320302EA");
        assertTrue(read(BCB_SLOW,"62313360").contains("3.58 kW (hypothesis only)"));
        assertFalse(read(BCB_SLOW,"62313360").contains("hypothesis"));
        read(PACK_V,"62320302EA"); t+=6000;
        assertFalse(read(BCB_SLOW,"62313360").contains("hypothesis"));
        assertTrue(run.totals(t).contains("0.0000 kWh charge estimate"));
    }

    @Test public void partialEvidenceIsEnoughToReturnAfterFiveMinutes() {
        bcb(); read(EVC_BCB,"7F2212");
        assertTrue(run.charger(t+300000).contains("Partial comparison"));
        assertFalse(run.charger(t+300000).contains("3+ loaded"));
    }

    @Test public void supportedIdentityReadsAreNotRepeated() {
        String id="61803834323052044A46323833333252D3003069000A02010088";
        read(BCB_ID,id);
        read(EVC_ID,id);
        read(BCB_PARTS,"61EF303132333435363738394142434445464748494A");
        for (int i=0;i<205;i++) {
            FluenceSignal p=run.next();
            assertFalse(p==BCB_ID || p==EVC_ID || p==BCB_PARTS);
        }
    }

    @Test public void bothSchedulesKeepTheComparisonTogether() {
        for (FluenceRun.Mode m:new FluenceRun.Mode[]{FluenceRun.Mode.CHARGING,FluenceRun.Mode.ALL}) {
            run=new FluenceRun(new ChargeSession(null),0,m);
            int groups=0;
            for (int i=0;i<165;i++) {
                FluenceSignal s=run.next();
                if (s==BCB_SWITCH) {
                    assertEquals(BCB_POWER,run.next());
                    assertEquals(EVC_BCB,run.next());
                    assertEquals(EVC_TYPE,run.next());
                    groups++;
                }
            }
            assertTrue(groups>=3);
        }
        for (FluenceRun.Mode m:new FluenceRun.Mode[]{FluenceRun.Mode.CLIMATE,FluenceRun.Mode.THERMAL})
            assertEquals("",new FluenceRun(new ChargeSession(null),0,m).charger(0));
    }
}
