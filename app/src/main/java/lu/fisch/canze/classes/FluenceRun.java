package lu.fisch.canze.classes;

import java.util.EnumMap;
import java.util.Locale;
import static lu.fisch.canze.classes.FluenceSignal.*;

/** One visit. Times passed to this class are monotonic milliseconds, except epoch. */
public final class FluenceRun {
    private static final FluenceSignal[] CYCLE={
        PLUG, PACK, CLUSTER, TIMERS, MAINS, AUX_V, AUX_A, TEMP, LBC, PELTIER,
        FAN, FAN_HZ, SELECT, DISPLAY, PLUG, PACK, BCB_INPUT, BCB_VOLTS,
        BCB_LIMIT, BCB_PWM, BCB_CURRENT, BCB_SLOW, BATTERY_12V, PREHEAT,
        PROGRESS, COOLING_REQUEST, FAN_THRESHOLD, MAINS
    };
    private final EnumMap<FluenceSignal,String> last=new EnumMap<FluenceSignal,String>(FluenceSignal.class);
    private final EnumMap<FluenceSignal,Long> seen=new EnumMap<FluenceSignal,Long>(FluenceSignal.class);
    private final ChargeSession hud;
    private final ChargeSession observed=new ChargeSession(null);
    private int pos, focus, index, received, attempts;
    private int complete;
    private double volts=Double.NaN, lowV=Double.NaN, dc=Double.NaN, aux=Double.NaN;
    private long vAt, lowAt, dcAt, auxAt, pluggedAt=-60001;
    private boolean plugged;
    private String stage="Automatic";
    private final long start;

    public FluenceRun(ChargeSession session,long now) {
        hud=session;
        start=now;
        observed.reset(now);
        hud.breakSampling();
    }

    public void mark(String label) {
        stage=label;
        volts=lowV=Double.NaN;
        focus=0;
        index=0;
    }

    private static final FluenceSignal[] FOCUS={CLUSTER,TIMERS,SELECT,DISPLAY};
    /** First reads after a marker prioritize the two candidate clock broadcasts. */
    public FluenceSignal next() {
        if (focus<FOCUS.length) return FOCUS[focus++];
        int part=index++%4;
        if (part==0) return PACK_V;
        if (part==1) return PACK_A;
        return CYCLE[pos++%CYCLE.length];
    }

    public String accept(FluenceSignal signal,String raw,String error,long now,long epoch,long duration) {
        attempts++;
        complete=pos/CYCLE.length;
        byte[] bytes=error.length()==0?signal.payload(raw):null;
        String result;
        if (bytes!=null) {
            received++;
            result=signal.describe(bytes);
        } else if (error.length()>0) result=error;
        else if (!signal.passive() && raw!=null && raw.length()==6 && raw.startsWith("7F"+signal.request.substring(0,2)))
            result="ECU refusal NRC "+raw.substring(4);
        else result="Invalid or short reply";
        double value=signal.value(bytes);
        switch (signal) {
            case PACK_V: volts=value; vAt=now; break;
            case PACK_A:
                dc=now-vAt<=3000?volts*value/1000.0:Double.NaN;
                dcAt=now;
                volts=Double.NaN;
                boolean freshPlug=plugged && now-pluggedAt<=60000;
                if (freshPlug && !Double.isNaN(dc) && dc>=0 && dc<=5) {
                    observed.onPower(dc,now);
                    hud.onPower(dc,epoch);
                    hud.save();
                } else {
                    observed.breakSampling();
                    hud.breakSampling();
                }
                result+=" / DC "+number(dc)+" kW"+(freshPlug?"":" (plug unconfirmed)");
                break;
            case AUX_V: lowV=value; lowAt=now; break;
            case AUX_A:
                aux=now-lowAt<=6000?lowV*value:Double.NaN;
                lowV=Double.NaN;
                auxAt=now;
                result+=" / DC/DC output candidate "+number(aux)+" W";
                break;
            case MAINS:
                if (!Double.isNaN(value) && !Double.isNaN(dc) && dc>=0 && now-dcAt<=3000)
                    result+=" / AC candidate minus DC "+number(value-dc)+" kW / skew "+(now-dcAt)+" ms";
                break;
            case PLUG:
                if (!Double.isNaN(value)) {
                    if (value==1 && !plugged && pluggedAt>=0) hud.reset(epoch);
                    plugged=value==1;
                    pluggedAt=now;
                    if (!plugged) {
                        observed.breakSampling();
                        hud.breakSampling();
                    }
                }
                break;
            default: break;
        }
        String old=last.put(signal,result);
        seen.put(signal,now);
        String delta=old==null?"Baseline":result.equals(old)?"Same":"Was "+old;
        return row(stage,epoch-duration,signal.address(),signal.passive()?"RX":signal.request,
                signal.name(),raw,result,duration,delta);
    }

    private static String clean(String value) {
        return value==null?"":value.replace('\t',' ').replace('\n',' ').replace('\r',' ');
    }
    private static String row(String stage,long epoch,String addr,String request,String field,
                              String raw,String result,long ms,String change) {
        return "RUN\t"+clean(stage)+"\t"+epoch+"\t"+addr+"\t"+request+"\t"+field+"\t"
            +clean(raw)+"\t"+clean(result)+"\t"+ms+"\t"+clean(change)+"\n";
    }
    public String event(long epoch,String label) {
        return row(stage,epoch,"","","EVENT","",label,0,"");
    }

    public String totals(long now) {
        return String.format(Locale.US,"%d/%d replies · %.4f kWh · %d s sampled / %d s elapsed",
                received,attempts,observed.getEnergyKwh(now),observed.coverageMs()/1000,(now-start)/1000);
    }
    public String display(long now) {
        StringBuilder s=new StringBuilder(totals(now));
        s.append("\nFull scan cycles completed  ").append(complete);
        s.append("\nBattery ").append(number(now-dcAt<=6000?dc:Double.NaN)).append(" kW  •  DC/DC estimate ")
                .append(number(now-auxAt<=60000?aux:Double.NaN)).append(" W");
        for (FluenceSignal signal:new FluenceSignal[]{PLUG,PACK,MAINS,TEMP,LBC,PELTIER,FAN,CLUSTER,TIMERS,SELECT,DISPLAY}) {
            if (last.containsKey(signal)) s.append("\n").append(signal.name()).append(" (")
                    .append((now-seen.get(signal))/1000).append("s ago)  ").append(last.get(signal));
        }
        return s.toString();
    }
}
