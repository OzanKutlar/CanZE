package lu.fisch.canze.classes;

import java.util.EnumMap;
import java.util.Locale;
import static lu.fisch.canze.classes.FluenceSignal.*;

/** One visit. Times passed to this class are monotonic milliseconds, except epoch. */
public final class FluenceRun {
    public enum Mode {
        CHARGING("Charging priority"), THERMAL("Battery cooling"), CLIMATE("Climate schedules"), ALL("Comprehensive"),
        CHECK("AC limit check");
        private final String label;
        Mode(String label) { this.label=label; }
        public String toString() { return label; }
    }
    // Keep INPUT / SWITCH / POWER / EVC_BCB consecutive for ChargerLimits.
    private static final FluenceSignal[] CHARGE={
        BCB_INPUT,BCB_VOLTS,PACK_V,PACK_A,
        BCB_INPUT,BCB_SWITCH,BCB_POWER,EVC_BCB,EVC_TYPE,EVC_BATTERY,EVC_MAINS,EVC_MODE,
        PACK_V,BCB_SLOW,BCB_LIMIT,BCB_PWM,PLUG,PACK,
        BCB_INPUT,BCB_VOLTS,PACK_V,PACK_A,AUX_V,AUX_A,
        BCB_INPUT,BCB_VOLTS,PACK_V,PACK_A,PELTIER,FAN,TEMP,PLUG
    };
    private static final FluenceSignal[] THERMAL={
        PLUG, TEMP, LBC, PELTIER, FAN, FAN_HZ, PACK_V, PACK_A,
        AUX_V, AUX_A, COOLING_REQUEST, FAN_THRESHOLD, BATTERY_12V, PACK_V, PACK_A
    };
    private static final FluenceSignal[] CLIMATE={CLUSTER,SELECT,DISPLAY,PREHEAT,CLUSTER,SELECT,PROGRESS,TIMERS};
    private static final FluenceSignal[] EXTRA={BCB_ID,BCB_PARTS,EVC_ID,BCB_BOOT,
        BCB_MAX,BCB_MIN,LBC,FAN_HZ,CLUSTER,COOLING_REQUEST,BATTERY_12V,FAN_THRESHOLD,BCB_CURRENT};
    private static final FluenceSignal[] ALL={
        BCB_INPUT,BCB_VOLTS,PACK_V,PACK_A,PLUG,PACK,BCB_LIMIT,BCB_PWM,
        BCB_INPUT,BCB_SWITCH,BCB_POWER,EVC_BCB,EVC_TYPE,EVC_BATTERY,EVC_MAINS,EVC_MODE,
        PACK_V,BCB_SLOW,AUX_V,AUX_A,PACK_V,PACK_A,BCB_CURRENT,TEMP,LBC,
        BCB_INPUT,BCB_VOLTS,PACK_V,PACK_A,PELTIER,FAN,FAN_HZ,COOLING_REQUEST,
        CLUSTER,TIMERS,SELECT,DISPLAY,PACK_V,PACK_A,PREHEAT,PROGRESS,MAINS,PLUG,
        BCB_ID,BCB_PARTS,EVC_ID,BCB_BOOT,BCB_MAX,PACK_V,PACK_A,BCB_MIN,BATTERY_12V,FAN_THRESHOLD
    };
    // Single pass. No session switch, retries, actuation, writes or passive waits.
    // Keep EVC 310F and BCB 310F distinct. The latter is in the normal recorder.
    private static final FluenceSignal[] CHECKS={
        BCB_INPUT,BCB_AC_CFG,EVC_TYPE,BCB_POWER,PACK_V,BCB_SLOW,EVC_SLOW_READ
    };
    private final ChargerLimits limits=new ChargerLimits();
    private final FluenceSignal[] cycle;
    public final Mode mode;
    private final ChargeComparison comparison=new ChargeComparison();
    private final EnumMap<FluenceSignal,Long> retry=new EnumMap<FluenceSignal,Long>(FluenceSignal.class);
    private long latest, pilotAt=-100000;
    private int extra;
    private boolean inserted;
    private boolean pilot;
    private int failed;
    private final EnumMap<FluenceSignal,String> last=new EnumMap<FluenceSignal,String>(FluenceSignal.class);
    private final EnumMap<FluenceSignal,Long> seen=new EnumMap<FluenceSignal,Long>(FluenceSignal.class);
    private final ChargeSession hud;
    private final ChargeSession observed=new ChargeSession(null);
    private int pos, focus, received, attempts;
    // A bounded reconstruction of positive pack power, even when the ELM missed
    // plug confirmation. Independent of HUD energy, never added to its total.
    private double positiveKwh, previousPositive;
    private long positiveAt=-1, positiveTime;
    private int complete;
    private double volts=Double.NaN, lowV=Double.NaN, dc=Double.NaN, aux=Double.NaN;
    private long vAt, lowAt, dcAt, auxAt, pluggedAt=-60001;
    private boolean plugged;
    private String stage="Automatic";
    private final long start;

    public FluenceRun(ChargeSession session,long now) {
        this(session,now,Mode.CHARGING);
    }

    public FluenceRun(ChargeSession session,long now,Mode selected) {
        mode=selected;
        cycle=mode==Mode.CHECK?CHECKS:mode==Mode.THERMAL?THERMAL:mode==Mode.CLIMATE?CLIMATE:mode==Mode.ALL?ALL:CHARGE;
        latest=now;
        focus=FOCUS.length;
        hud=session;
        start=now;
        observed.reset(now);
        hud.breakSampling();
    }

    public boolean checkFinished() {
        return mode==Mode.CHECK && attempts>=CHECKS.length;
    }

    public void mark(String label) {
        if (mode==Mode.CHECK) return;
        stage=label;
        volts=lowV=Double.NaN;
        comparison.clearPairs();
        limits.clear();
        if (mode==Mode.CLIMATE || mode==Mode.ALL) focus=0;
        else pos=0;
    }

    private static final FluenceSignal[] FOCUS={CLUSTER,TIMERS,SELECT,DISPLAY};
    /** First reads after a marker prioritize the two candidate clock broadcasts. */
    public FluenceSignal next() {
        if (mode==Mode.CHECK) return checkFinished()?null:CHECKS[attempts];
        if (focus<FOCUS.length) return FOCUS[focus++];
        // Rotate extra diagnostics through short pauses between complete power pairs.
        for (int n=0;n<cycle.length+8;n++) {
            FluenceSignal p;
            if (mode==Mode.CHARGING && (pos==12 || pos==18 || pos==24 || pos==cycle.length) && !inserted) {
                p=EXTRA[extra%EXTRA.length];
                inserted=true;
                extra++;
            } else {
                if (pos==cycle.length) pos=0;
                p=cycle[pos++];
                inserted=false;
                if (pos==cycle.length) complete++;
            }
            Long until=retry.get(p);
            if (until==null || latest>=until) return p;
        }
        return mode==Mode.CLIMATE?CLUSTER:PLUG;
    }

    public String accept(FluenceSignal signal,String raw,String error,long now,long epoch,long duration) {
        attempts++;
        latest=now;
        byte[] bytes=error.length()==0?signal.payload(raw):null;
        String result;
        if (bytes!=null) {
            received++;
            result=signal.describe(bytes);
        } else if (error.length()>0) result=error;
        else if (!signal.passive() && raw!=null && raw.length()==6 && raw.startsWith("7F"+signal.request.substring(0,2)))
            result="ECU refusal NRC "+raw.substring(4);
        else result="Invalid or short reply";
        if (mode==Mode.CHECK && bytes==null && error.length()==0 && raw!=null) {
            if (raw.equalsIgnoreCase("7F2212") || raw.equalsIgnoreCase("7F2231"))
                result="Read rejected here (NRC "+raw.substring(4)+")";
            else if (raw.equalsIgnoreCase("7F2222")) result="Conditions not met (NRC 22)";
        }
        double value=signal.value(bytes);
        if (bytes!=null) {
            failed=0;
            retry.remove(signal);
            if (signal==BCB_ID || signal==BCB_BOOT || signal==BCB_PARTS || signal==EVC_ID) retry.put(signal,Long.MAX_VALUE);
        } else {
            failed++;
            // The charger repeatedly rejected these optional identity reads.
            // Only suppress explicit refusals for this visit. Retry timeouts as usual.
            if ((signal==BCB_PARTS || signal==BCB_BOOT)
                    && ("7F"+signal.request.substring(0,2)+"12").equalsIgnoreCase(raw)
                    && error.length()==0)
                retry.put(signal,Long.MAX_VALUE);
            else if (result.startsWith("ECU refusal NRC 12") || result.startsWith("ECU refusal NRC 31"))
                retry.put(signal,now+120000);
            else if (signal!=PLUG && signal!=PACK_V && signal!=PACK_A)
                retry.put(signal,now+5000);
        }
        String limitDetail=limits.accept(signal,value,now,duration);
        comparison.input(signal,value,now);
        switch (signal) {
            case PACK:
                if (!Double.isNaN(value)) {
                    pilot=value>0;
                    pilotAt=now;
                }
                break;
            case PACK_V: volts=value; vAt=now; break;
            case PACK_A:
                dc=now-vAt<=3000?volts*value/1000.0:Double.NaN;
                dcAt=now;
                volts=Double.NaN;
                boolean freshPlug=plugged && now-pluggedAt<=60000;
                boolean verified=freshPlug || comparison.acActive(now)
                        || (plugged && pilot && now-pilotAt<=45000 && now-pluggedAt<=150000);
                if (!Double.isNaN(dc)) {
                    if (dc>0 && dc<=5 && (plugged || comparison.acActive(now))) {
                        long gap=now-positiveAt;
                        if (positiveAt>=0 && gap>0 && gap<=18000) {
                            positiveKwh+=(dc+previousPositive)*gap/7200000.0;
                            positiveTime+=gap;
                        }
                        positiveAt=now;
                        previousPositive=dc;
                    } else positiveAt=-1;
                }
                boolean usable=verified && !Double.isNaN(dc) && dc>0 && dc<=5;
                if (usable) {
                    observed.visitPower(dc,now);
                    hud.visitPower(dc,epoch);
                    hud.save();
                } else if (!Double.isNaN(dc) || !verified || bytes!=null) {
                    observed.breakSampling();
                    hud.breakSampling();
                }
                result+=" / DC "+number(dc)+" kW"+(verified?"":" (plug unconfirmed)");
                result+=comparison.battery(dc,now,usable);
                break;
            case AUX_V: lowV=value; lowAt=now; break;
            case AUX_A:
                aux=now-lowAt<=6000?lowV*value:Double.NaN;
                lowV=Double.NaN;
                auxAt=now;
                comparison.auxiliary(aux,now);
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
                        comparison.clearPairs();
                        pilot=false;
                        positiveAt=-1;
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
                signal.name(),raw,result+limitDetail,duration,delta);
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

    private String checkField(FluenceSignal s) {
        return last.containsKey(s)?last.get(s):"No result";
    }

    private String checkConclusion() {
        String config=checkField(BCB_AC_CFG);
        if (config.startsWith("Read rejected")) return "The charger rejected the Zoe field in this session.";
        if (config.startsWith("Read reply") && !config.contains("unavailable"))
            return "The charger returned data. Its meaning on this Fluence is unverified.";
        return "The Zoe field check is inconclusive.";
    }

    // Also saved as the stop event so an interrupted pass cannot look successful.
    private String checkReport() {
        return "AC limit check  •  "+Math.min(attempts,CHECKS.length)+"/"+CHECKS.length+" attempted"
                +"\nBCB 5070   "+checkField(BCB_AC_CFG)
                +"\nEVC 310F   "+checkField(EVC_SLOW_READ)
                +"\nAC input   "+checkField(BCB_INPUT)
                +"\n3107   "+checkField(EVC_TYPE)
                +"\n310D   "+checkField(BCB_POWER)
                +"\nPack   "+checkField(PACK_V)
                +"\nBCB 3133   "+checkField(BCB_SLOW)
                +(checkFinished()?"\n"+checkConclusion():"")
                +"\nNo adjustable limit confirmed. No settings changed.";
    }

    public String totals(long now) {
        if (mode==Mode.CHECK) return checkReport();
        double total=observed.getEnergyKwh(now), gap=observed.interpolatedKwh();
        return String.format(Locale.US,"%d/%d replies • %.4f kWh charge estimate • %d s elapsed / %.4f kWh short intervals (%d s) + %.4f kWh interpolated (%d s)",
                received,attempts,total,(now-start)/1000,total-gap,observed.coverageMs()/1000,gap,
                observed.interpolatedMs()/1000)+" / "+comparison.summary()
                +String.format(Locale.US," / Separate pack estimate including unconfirmed intervals %.4f kWh (%d s)",
                    positiveKwh, positiveTime/1000)
                +(chargingView()?" / "+limits.totals():"");
    }

    private String field(FluenceSignal signal,long now) {
        if (!last.containsKey(signal)) return "waiting";
        long age=(now-seen.get(signal))/1000;
        return last.get(signal)+" ("+age+"s ago)";
    }

    private boolean chargingView() { return mode==Mode.CHARGING || mode==Mode.ALL; }

    public String charger(long now) {
        if (!chargingView()) return "";
        StringBuilder b=new StringBuilder("CHARGE LIMITS  •  Read only\n").append(limits.progress(now));
        b.append("\nAC input   ").append(field(BCB_INPUT,now));
        for (FluenceSignal p:new FluenceSignal[]{BCB_SWITCH,BCB_POWER,EVC_BCB,EVC_TYPE,
                EVC_BATTERY,EVC_MAINS,EVC_MODE,BCB_SLOW}) {
            b.append('\n').append(p.request.substring(2)).append("   ").append(field(p,now));
        }
        return b.append("\nMatching values do not establish control.").toString();
    }

    public String cooling(long now) {
        StringBuilder b=new StringBuilder();
        for (FluenceSignal p:new FluenceSignal[]{TEMP,PELTIER,FAN,FAN_HZ,COOLING_REQUEST,LBC}) {
            String value=field(p,now);
            if (p==LBC && value.contains(" / sensors")) value=value.substring(0,value.indexOf(" / sensors"));
            b.append(p.name().replace('_',' ')).append("   ").append(value).append('\n');
        }
        return b.toString().trim();
    }

    public String display(long now) {
        if (mode==Mode.CHECK) return checkReport();
        StringBuilder s=new StringBuilder();
        s.append(mode).append(" • rotations  ").append(complete);
        if (failed>=3) s.append("\nWaiting for ECU replies");
        if (mode==Mode.CHARGING || mode==Mode.ALL) {
            s.append(comparison.collectEnough()?"\nAC and DC readings paired":"\nCollecting paired AC and DC readings");
            s.append("\n").append(comparison.dashboard(now));
        }
        if (mode==Mode.CLIMATE || mode==Mode.ALL || last.containsKey(CLUSTER)) {
            s.append("\n").append(field(CLUSTER,now));
            if (mode!=Mode.CHARGING) s.append("\n").append(field(SELECT,now));
        }
        if (mode==Mode.CLIMATE) {
            for (FluenceSignal p:new FluenceSignal[]{DISPLAY,PREHEAT,PROGRESS,TIMERS})
                s.append("\n").append(p.name()).append("  ").append(field(p,now));
            return s.append("\n").append(received).append("/").append(attempts).append(" replies").toString();
        }
        s.append("\n").append(totals(now));
        for (FluenceSignal p:new FluenceSignal[]{BCB_ID,BCB_PARTS,EVC_ID,BCB_BOOT,BCB_MIN,BCB_MAX})
            if (last.containsKey(p)) s.append("\n").append(p.name()).append("  ").append(field(p,now));
        return s.toString();
    }

    public long backoffMs() { return failed>=4?900:100; }
}
