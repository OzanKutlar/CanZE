package lu.fisch.canze.classes;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static lu.fisch.canze.classes.FluenceSignal.*;

public class Phase16Test {
    private final ChargeSession hud=new ChargeSession(null);
    private final FluenceRun run=new FluenceRun(hud,1000);
    private String put(FluenceSignal p,String raw,long now) {
        return run.accept(p,raw,"",now,now,100);
    }

    @Test public void chargerFirstAndEveryOptionalReadIsReachable() {
        assertEquals(BCB_INPUT,run.next());
        assertEquals(BCB_VOLTS,run.next());
        assertEquals(PACK_V,run.next());
        assertEquals(PACK_A,run.next());
        Set<FluenceSignal> seen=new HashSet<FluenceSignal>();
        for (int i=0;i<120;i++) seen.add(run.next());
        for (FluenceSignal p:new FluenceSignal[]{BCB_ID,BCB_BOOT,BCB_INPUT,BCB_LIMIT,BCB_POWER,
                BCB_MAX,BCB_MIN,BCB_SWITCH,CLUSTER,LBC,FAN_HZ}) assertTrue(seen.contains(p));
    }
    @Test public void decodesRealInputAndPairsOnce() {
        put(BCB_INPUT,"6231059B",1200);
        put(BCB_VOLTS,"62310BB2",1700);
        put(PACK_V,"62320302F3",2300);
        String r=put(PACK_A,"623204801D",2750);
        assertTrue(r.contains("3.38 kVA"));
        assertTrue(r.contains("2.74 kW"));
        assertTrue(run.display(3000).contains("218.00 V   15.50 A"));
        put(PACK_V,"62320302F3",3200);
        put(PACK_A,"623204801D",3500);
        assertTrue(run.totals(4000).contains("1 AC-DC pairs"));
        assertTrue(run.display(30000).contains("n/a kVA"));
    }

    @Test public void invalidOrStaleSamplesCannotCreateAnEfficiency() {
        assertTrue(Double.isNaN(BCB_INPUT.value(BCB_INPUT.payload("623105FF"))));
        put(PLUG,"2000000000000000",1000);
        put(BCB_INPUT,"6231059B",1200);
        put(BCB_VOLTS,"62310BB2",6000);
        put(PACK_V,"62320302F3",6300);
        put(PACK_A,"623204801D",6800);
        assertTrue(run.totals(7000).contains("0 AC-DC pairs"));
    }

    @Test public void coverageCountsLongerIntervalsSeparatelyAndCapsOutages() {
        hud.reset(1000);
        hud.visitPower(2,1000);
        hud.visitPower(3,3000);
        hud.visitPower(3,10500);
        hud.visitPower(3,30500);
        assertEquals(2000,hud.coverageMs());
        assertEquals(7500,hud.interpolatedMs());
        assertEquals(22.5/3600,hud.interpolatedKwh(),1e-10);
        assertEquals(27.5/3600,hud.getEnergyKwh(30500),1e-10);
        hud.reset(31500);
        assertEquals(0,hud.interpolatedMs());
        assertEquals(0,hud.getEnergyKwh(34000),0);
    }

    @Test public void fullIdAndShortIdAreDistinguished() {
        String raw="6180000102030405060708090A0B0C0D0E0F10111213";
        String result=put(BCB_ID,raw,2000);
        assertTrue(result.contains("software 0E0F / edition 1011 / calibration 1213"));
        assertNull(BCB_ID.payload("61800001"));
        assertTrue(put(BCB_BOOT,"62F180AABBCCDDEE",2700).contains("AABBCCDDEE"));
    }

    @Test public void thermalAndClimateModesFocusOnRequestedSignals() {
        FluenceRun thermal=new FluenceRun(hud,1000,FluenceRun.Mode.THERMAL);
        assertEquals(PLUG,thermal.next());
        assertEquals(TEMP,thermal.next());
        assertEquals(LBC,thermal.next());
        FluenceRun climate=new FluenceRun(hud,1000,FluenceRun.Mode.CLIMATE);
        for(int i=0;i<20;i++) assertTrue(climate.next().passive());
    }

    @Test public void negativeResponseCoolsDownAndTimeoutSlowsPolling() {
        put(BCB_ID,"7F2212",1000);
        for (int i=0;i<150;i++) assertNotEquals(BCB_ID,run.next());
        for(int i=0;i<4;i++) run.accept(PLUG,"","Timeout",3000+i,3000+i,500);
        assertTrue(run.backoffMs()>100);
        put(TEMP,"6220013E",5000);
        assertEquals(100,run.backoffMs());
    }

    @Test public void estimatesAreSeparateFromConfirmedChargeAndStopAtUnplug() {
        put(PLUG,"2000000000000000",1200);
        for(long t:new long[]{62000,70000}) {
            put(PACK_V,"62320302F3",t-200);
            put(PACK_A,"623204801D",t);
        }
        assertEquals(0,hud.getEnergyKwh(71000),0);
        assertTrue(run.totals(71000).contains("0.0061 kWh (8 s)"));
        put(PLUG,"0000000000000000",72000);
        put(PACK_V,"62320302F3",74000);
        put(PACK_A,"623204801D",74500);
        assertTrue(run.totals(75000).contains("0.0061 kWh (8 s)"));
    }

    @Test public void everyMinimumLengthResponseDecodesWithoutOverrun() {
        for (FluenceSignal p:values()) {
            String hex=p.prefix;
            while(hex.length()<180 && p.payload(hex)==null) hex+="00";
            assertNotNull(p.name(),p.payload(hex));
            assertNotNull(p.describe(p.payload(hex)));
            assertNull(p.payload(hex.substring(0,hex.length()-2)));
        }
    }
}
