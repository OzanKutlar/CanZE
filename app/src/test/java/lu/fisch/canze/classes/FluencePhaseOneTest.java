package lu.fisch.canze.classes;

import android.content.SharedPreferences;
import java.lang.reflect.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static lu.fisch.canze.classes.FluenceProbe.*;

public class FluencePhaseOneTest {
    @Test public void verifiesPositiveHeaderAndLength() {
        assertTrue(FIRST.decode("6234c301a4","").contains("07:00"));
        assertTrue(SECOND.decode("6234C40384","").contains("15:00"));
        for (String bad:new String[]{"6234C401A4","6234C301","6234C3zzxx","6234C301a",""})
            assertTrue(FIRST.decode(bad,"").startsWith("Inconclusive"));
        assertTrue(FIRST.decode("6234c3ffff","").contains("unavailable"));
        assertTrue(FIRST.decode("6234c305a0","").contains("out of range"));
    }

    @Test public void distinguishesRefusals() {
        assertTrue(FIRST.decode("7f2231","").startsWith("Unsupported"));
        for (String other:new String[]{"7f2278","7f2222","7f2131","7f2233","7f2211ff"})
            assertTrue(FIRST.decode(other,"").startsWith("Inconclusive"));
        assertTrue(FIRST.decode("","No reply").contains("No reply"));
        assertTrue(FIRST.decode("","Transport error").contains("Transport error"));
    }

    @Test public void scalingAndBits() {
        assertTrue(PHASE.decode("62503c0d80","").endsWith("16 A"));
        assertTrue(EVSE.decode("62310913","").contains("19 A advertised"));
        assertTrue(PWM.decode("62313953","").contains("Raw 83"));
        assertTrue(INPUT.decode("62fff10c","").endsWith("16 A"));
        assertTrue(HEAT.decode("6234a8fa","").contains("3 relays"));
        assertTrue(COOL.decode("6234a700","").endsWith("None"));
        assertTrue(PANEL.decode("6234c182","").endsWith("Program 2"));
        assertTrue(DISPLAY.decode(DISPLAY.demo(4),"").endsWith("Program 1"));
    }

    @Test public void everyDemoStepUsesTheDecoder() {
        Set<String> keys=new HashSet<String>();
        for (FluenceProbe p:values()) {
            assertEquals(p.request,new lu.fisch.canze.actors.Frame(p.rx,0,null,p.prefix(),null).getRequestId());
            assertTrue(keys.add(p.address()+p.request));
            assertTrue(p.request.matches("22[0-9A-F]{4}|21[0-9A-F]{2}"));
            for (int i=0;i<FluenceCapture.STEPS.length;i++)
                assertTrue(p.decode(p.demo(i),"").startsWith(p==INPUT?"Unsupported":"Supported"));
        }
    }

    @Test public void snapshotComparisonIsIsolatedAndIgnoresTiming() {
        FluenceCapture a=new FluenceCapture(true,1,"");
        a.add(FIRST,1,FIRST.demo(1),"",1);
        a.add(SECOND,2,SECOND.demo(1),"",1);
        FluenceCapture b=new FluenceCapture(true,2,a.rows());
        assertTrue(b.add(FIRST,5,FIRST.demo(2),"",50).contains("Was Supported · 07:00"));
        assertFalse(b.add(SECOND,6,SECOND.demo(2),"",99).contains("Was"));
        assertTrue(FluenceCapture.summary(b.rows()).contains("07:30"));
        FluenceCapture live=new FluenceCapture(false,1,b.rows());
        live.add(FIRST,7,"","Error\tline\nnext",1);
        assertTrue(live.rows().endsWith("Baseline\n"));
        assertEquals(10,live.rows().trim().split("\t").length);
    }

    @Test public void changingPowerAccumulatesAndSurvivesZero() {
        ChargeSession s=new ChargeSession(null);
        s.reset(1000);
        for (int i=0;i<=7200;i++)
            s.onPower(i<3600?3.6:i<7200?1.4:0,1000+i*2000L);
        assertEquals(10,s.getEnergyKwh(20000000),1e-8);
        s.reset(20000000);
        assertEquals(0,s.getEnergyKwh(20000000),0);
    }

    @Test public void noIntegrationAcrossMissingData() {
        ChargeSession s=new ChargeSession(null);
        s.reset(1);
        s.onPower(3.6,1);
        s.onPower(3.6,6002);
        s.onPower(Double.NaN,7000);
        s.onPower(3.6,8000);
        s.breakSampling();
        s.onPower(3.6,10000);
        s.onPower(3.6,11000);
        assertEquals(0.001,s.getEnergyKwh(90000),1e-10);
    }

    @Test public void restoreKeepsTotalWithoutFillingOfflineTime() {
        final Map<String,Long> data=new HashMap<String,Long>();
        InvocationHandler fake=new InvocationHandler() {
            public Object invoke(Object proxy,Method method,Object[] args) {
                String name=method.getName();
                if ("contains".equals(name)) return data.containsKey(args[0]);
                if ("getLong".equals(name)) return data.containsKey(args[0])?data.get(args[0]):args[1];
                if ("putLong".equals(name)) data.put((String)args[0],(Long)args[1]);
                if ("remove".equals(name)) data.remove(args[0]);
                return proxy;
            }
        };
        SharedPreferences prefs=(SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SharedPreferences.class,SharedPreferences.Editor.class},fake);
        ChargeSession a=new ChargeSession(prefs);
        a.reset(1);
        a.onPower(3.6,1);
        a.onPower(3.6,2001);
        a.save();
        ChargeSession b=new ChargeSession(prefs);
        b.load(3001);
        b.onPower(1.8,4001);
        b.onPower(0,6001);
        assertEquals(0.003,b.getEnergyKwh(6001),1e-10);
    }
}
