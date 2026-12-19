package lu.fisch.canze.classes;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.HashMap;
import org.junit.Test;
import static lu.fisch.canze.classes.FluenceSignal.*;
import static org.junit.Assert.*;

public class FluenceTimingTest {
    @Test public void recorderUsesFluenceFrameIntervals() throws Exception {
        File f=new File("src/main/assets/FFC_Frames.csv");
        if (!f.isFile()) f=new File("app",f.getPath());
        HashMap<Integer,Integer> periods=new HashMap<Integer,Integer>();
        BufferedReader input=new BufferedReader(new FileReader(f));
        try {
            String line;
            while ((line=input.readLine())!=null) {
                String[] col=line.split(",");
                if (col.length==4 && col[0].matches("[0-9A-Fa-f]+") && col[2].matches("[0-9]+"))
                    periods.put(Integer.parseInt(col[0],16),Integer.parseInt(col[2]));
            }
        } finally { input.close(); }
        for (FluenceSignal s:values()) {
            Integer expected=s.passive()?periods.get(s.rx):Integer.valueOf(0);
            assertEquals(s.name(),expected,Integer.valueOf(s.broadcastIntervalMs()));
        }
        assertEquals(500,PLUG.broadcastIntervalMs());
        assertEquals(500,MAINS.broadcastIntervalMs());
    }

    private FluenceRun visit() { return new FluenceRun(new ChargeSession(null),0); }

    @Test public void unsupportedIdentitiesBackOffForOnlyOneVisit() {
        FluenceRun r=visit();
        r.accept(BCB_PARTS,"7F2112","",100,100,10);
        r.accept(BCB_BOOT,"7F2212","",200,200,10);
        r.accept(BCB_INPUT,"6231059B","",150000,150000,10);
        for (int i=0;i<300;i++) {
            FluenceSignal s=r.next();
            assertFalse(s==BCB_PARTS || s==BCB_BOOT);
        }
        checkBothReturn(visit());
    }

    @Test public void transientLossStillRetriesBothIdentities() {
        FluenceRun r=visit();
        r.accept(BCB_PARTS,"","Timeout",100,100,10);
        r.accept(BCB_BOOT,"7F2222","",200,200,10);
        r.accept(BCB_INPUT,"6231059B","",6000,6000,10);
        checkBothReturn(r);
    }

    private void checkBothReturn(FluenceRun r) {
        boolean parts=false, boot=false;
        for (int i=0;i<150;i++) {
            FluenceSignal s=r.next();
            parts|=s==BCB_PARTS;
            boot|=s==BCB_BOOT;
        }
        assertTrue(parts && boot);
    }
}
