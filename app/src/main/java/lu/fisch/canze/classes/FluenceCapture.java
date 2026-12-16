package lu.fisch.canze.classes;

import java.util.HashMap;
import java.util.Map;

/** A single TSV snapshot. Compare decoded fields, ignoring changing timing and padding. */
public final class FluenceCapture {
    public static final String[] STEPS = {
        "Record current settings", "Set schedule 1 to 07:00", "Change schedule 1 to 07:30",
        "Set schedule 2 to 15:00", "Select program 1", "Select program 2",
        "Switch scheduling off", "Connect the cable", "While charging", "After charge completes"
    };
    public static final String HEADER =
        "source\tstep\tstarted_epoch_ms\tecu_tx_rx\trequest\tfield\tpayload\tresult\tresponse_ms\tchange\n";
    private final StringBuilder report = new StringBuilder();
    private final Map<String,String> previous = new HashMap<String,String>();
    private final String source, step;

    public FluenceCapture(boolean demo,int index,String prior) {
        source=demo?"DEMO":"LIVE";
        step=STEPS[index];
        for (String row:prior.split("\n")) {
            String[] cells=row.split("\t",-1);
            if (cells.length==10 && source.equals(cells[0])) previous.put(cells[5],cells[7]);
        }
    }

    public String add(FluenceProbe p,long timestamp,String raw,String problem,long ms) {
        String result=clean(p.decode(raw,problem));
        String before=previous.get(p.name());
        String change=before==null?"Baseline":before.equals(result)?"Same":"Was "+before;
        report.append(source).append('\t').append(step).append('\t').append(timestamp)
            .append('\t').append(p.address()).append('\t').append(p.request).append('\t')
            .append(p.name()).append('\t').append(clean(raw)).append('\t').append(result)
            .append('\t').append(ms).append('\t').append(change).append('\n');
        return describe(p,result,change);
    }

    private static String clean(String text) {
        return text==null?"":text.replace('\t',' ').replace('\r',' ').replace('\n',' ');
    }

    private static String describe(FluenceProbe p,String result,String change) {
        boolean changed=change.startsWith("Was ");
        return (changed?"◆ ":"")+p.label+"  ·  "+p.address()+"  "+p.request+"\n"
                +result+(changed?"\n"+change:"")+"\n\n";
    }

    public static String summary(String saved) {
        StringBuilder out=new StringBuilder();
        int supported=0, total=0;
        for (String row:saved.split("\n")) {
            String[] cells=row.split("\t",-1);
            if (cells.length!=10) continue;
            if (out.length()==0) out.append(cells[0]).append("  ·  ").append(cells[1]).append("\n\n");
            total++;
            if (cells[7].startsWith("Supported")) supported++;
            out.append(describe(FluenceProbe.valueOf(cells[5]),cells[7],cells[9]));
        }
        return supported+"/"+total+" fields answered  •  Verify values against the car.\n"+out;
    }

    public String rows() { return report.toString(); }
}
