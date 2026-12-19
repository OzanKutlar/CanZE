package lu.fisch.canze.classes;

import org.junit.Test;
import java.util.*;
import lu.fisch.canze.actors.Frame;
import static lu.fisch.canze.classes.FluenceSignal.*;
import static org.junit.Assert.*;

public class FluenceRunTest {
    private ChargeSession hud=new ChargeSession(null);
    private FluenceRun run=new FluenceRun(hud,1000);

    private String sample(FluenceSignal p,String raw,long time) {
        String row=run.accept(p,raw,"",time,time,50);
        assertEquals(10,row.trim().split("\t",-1).length);
        return row;
    }

    @Test public void productionRequestsAreReceiveOnlyOrDiagnosticReads() {
        Set<String> unique=new HashSet<String>();
        for (FluenceSignal p:values()) {
            Frame f=new Frame(p.rx,0,null,p.prefix,null);
            assertTrue(unique.add(p.address()+p.request));
            if (p.passive()) {
                assertEquals(-1,p.tx);
                assertFalse(f.isIsoTp());
                assertEquals("",f.getRequestId());
            } else {
                assertTrue(p.request.matches("22[0-9A-F]{4}|2104|2180|21EF"));
                assertEquals(p.request,f.getRequestId());
            }
        }
    }

    @Test public void replaysObservedChargerFieldsWithoutBadUnits() {
        assertTrue(sample(BCB_LIMIT,"62310913",1100).contains("19.00 A advertised"));
        assertTrue(sample(BCB_PWM,"62313953",1200).contains("Raw 83"));
        assertTrue(sample(PELTIER,"7F2212",1300).contains("NRC 12"));
        assertTrue(sample(BCB_LIMIT,"62310900",1400).contains("Was 19.00 A advertised"));
    }

    @Test public void decodesBothScheduleLayoutsAndMarkers() {
        run=new FluenceRun(hud,1000,FluenceRun.Mode.CLIMATE);
        run.mark("07:00");
        assertEquals(CLUSTER,run.next());
        assertEquals(TIMERS,run.next());
        assertTrue(sample(CLUSTER,"000001A470800000",1100).contains("07:00 / 15:00"));
        assertTrue(sample(TIMERS,"3487080000000000",1200).contains("07:00 / 15:00"));
        run.mark("07:30");
        assertEquals(CLUSTER,run.next());
        String row=sample(CLUSTER,"000001C270800000",1300);
        assertTrue(row.contains("Was Schedule candidates 07:00"));
        assertTrue(row.contains("07:30 / 15:00"));
        assertTrue(sample(TIMERS,"FFFFFF",1400).contains("n/a"));
    }

    @Test public void temperatureCandidatesAndTruncation() {
        assertNull(LBC.payload("610400003F000041000041000042"));
        assertTrue(sample(LBC,"610408D53C08A23D08983D08913D08B13C08D83B08BF3C088F3D086C3E086D3E08883D08B83C086E3E083340082240081F4008314008673E086C3E083A3F08144008124108383F085C3F3B3E41",1200).contains("19 / 22 / 25 C / spread 6 C"));
        assertTrue(sample(TEMP,"62200141",1300).contains("25.00 C"));
        String pack=sample(PACK,"59EAD85E8530007B",1400);
        assertTrue(pack.contains("pilot 19.00 A"));
        assertFalse(pack.contains("-40") || pack.contains(" kW"));
        assertNull(PACK.payload("0012"));
        assertNull(PACK.payload("000102030405060708"));
        assertNull(LBC.payload("6104000000"));
        assertNull(PACK_A.payload("6232038001"));
        assertNull(PACK_A.payload("623204XXXX"));
        assertTrue(Double.isNaN(PACK_A.value(PACK_A.payload("623204ffff"))));
    }

    private void pair(long t) {
        sample(PACK_V,"62320302BC",t-150);
        assertTrue(sample(PACK_A,"6232048018",t).contains("DC 2.10 kW"));
    }

    @Test public void powerAndCoverageRequireFreshPlugAndPairs() {
        pair(1500);
        pair(2000);
        assertEquals(0,hud.coverageMs());
        sample(PLUG,"2000000000000000",2100);
        pair(2500);
        pair(4500);
        assertEquals(2000,hud.coverageMs());
        assertEquals(2.1*2/3600,hud.getEnergyKwh(4500),1e-10);
        assertTrue(sample(MAINS,"00000110",4700).contains("minus DC 1.30 kW / skew 200 ms"));
        sample(PLUG,"0000000000000000",4800);
        pair(5000);
        assertEquals(2000,hud.coverageMs());
    }

    @Test public void staleVoltageOrPlugCannotAddEnergy() {
        sample(PLUG,"2000000000000000",1100);
        pair(1400);
        sample(PACK_V,"62320302BC",1500);
        assertTrue(sample(PACK_A,"6232048018",4800).contains("DC n/a"));
        pair(5000);
        pair(70000);
        pair(71000);
        assertEquals(0,hud.coverageMs());
    }

    @Test public void auxiliaryEstimateUsesMatchedSamplesOnly() {
        sample(AUX_V,"6230246A",1200);
        assertTrue(sample(AUX_A,"6230250A",1600).contains("146.00 W"));
        assertTrue(sample(AUX_A,"6230250A",1800).contains("n/a W"));
        sample(AUX_V,"6230246A",2000);
        assertTrue(sample(AUX_A,"6230250A",9000).contains("n/a W"));
    }

    @Test public void rotationCoversAllSignalsAndPreservesTsvColumns() {
        Set<FluenceSignal> found=new HashSet<FluenceSignal>();
        run=new FluenceRun(hud,1000,FluenceRun.Mode.ALL);
        for (int i=0;i<53;i++) {
            FluenceSignal p=run.next();
            found.add(p);
            assertEquals(10,run.accept(p,"","Bad\nreply\tdata",1100+i*1000L,1100+i*1000L,1).trim().split("\t").length);
        }
        // Comprehensive still covers every regular signal. The two optional
        // reads must appear exclusively in the separate compatibility check.
        Set<FluenceSignal> regular=EnumSet.allOf(FluenceSignal.class);
        regular.remove(BCB_AC_CFG);
        regular.remove(EVC_SLOW_READ);
        assertEquals(regular,found);
        FluenceRun check=new FluenceRun(new ChargeSession(null),0,FluenceRun.Mode.CHECK);
        for (int i=0;i<7;i++) {
            FluenceSignal p=check.next();
            found.add(p);
            assertEquals(10,check.accept(p,"","Bad\nreply\tdata",1100+i*1000L,1100+i*1000L,1).trim().split("\t").length);
        }
        assertTrue(check.checkFinished());
        assertEquals(EnumSet.allOf(FluenceSignal.class),found);
        assertEquals(values().length,found.size());
        assertTrue(run.display(46000).contains("rotations  1"));
        assertEquals(10,run.event(5000,"STOP").split("\t",-1).length);
    }
}
