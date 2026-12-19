package lu.fisch.canze.classes;

import static lu.fisch.canze.classes.FluenceSignal.*;

/** Observations only. Agreement between two reads cannot identify a command source. */
final class ChargerLimits {
    private int stage, loaded, same, idle, attempts, ten, sixteen;
    private long start, powerAt, voltageAt, previous, firstLoad=-1;
    private double input, max, voltage=Double.NaN;
    private boolean closed;

    void clear() {
        stage=0;
        voltage=Double.NaN;
    }

    // Each comparison consumes a single uninterrupted group. No old values after
    // timeouts, interleaved polls, markers, unplugging or a skipped (backoff) read.
    String accept(FluenceSignal signal,double v,long now,long duration) {
        long began=now-duration;
        if (duration<0 || duration>5000 || Double.isNaN(v)) {
            clear();
            return "";
        }
        double priorV=voltage;
        voltage=Double.NaN;
        if (stage!=0 && (began<previous || now-start>15000)) stage=0;
        previous=now;
        if (signal==BCB_INPUT) {
            start=began;
            input=v;
            stage=1;
            return "";
        }
        if (stage==1 && signal==BCB_SWITCH) {
            closed=(((int)v)&4)!=0;
            stage=2;
            return "";
        }
        if (stage==2 && signal==BCB_POWER) {
            max=v;
            powerAt=now;
            stage=3;
            if (input>=1 && closed && max>0) {
                attempts++;
                if (firstLoad<0) firstLoad=now;
            }
            return "";
        }
        boolean pair=stage==3 && signal==EVC_BCB && began>=powerAt && now-powerAt<=5000;
        stage=0;
        if (pair) {
            boolean active=input>=1 && closed && max>0;
            if (active) {
                loaded++;
                if (Math.abs(max-v)<0.05) same++;
            } else if (!closed && input<=0.2 && max==0) idle++;
            return " / "+(active?"loaded":"other")+" / AC "+number(input)
                +" A / 310D minus 3443 "+number(max-v)+" kW (candidate) / skew "+(now-powerAt)+" ms";
        }
        if (signal==EVC_TYPE) {
            if (v==10) ten++;
            if (v==16) sixteen++;
        } else if (signal==PACK_V) {
            voltage=v;
            voltageAt=now;
        } else if (signal==BCB_SLOW && priorV>0 && v>0 && began>=voltageAt && now-voltageAt<=5000) {
            // Keep this hypothesis out of measured DC and all energy counters.
            return " / if HV-side, 3133 x pack V = "+number(priorV*v/1000)
                +" kW (hypothesis only) / skew "+(now-voltageAt)+" ms";
        }
        return "";
    }

    String progress(long now) {
        if (loaded>=3) return "3+ loaded comparisons saved • stop and export";
        if (firstLoad>=0 && now-firstLoad>=300000)
            return "Partial comparison • stop and export available readings";
        if (attempts>=3 && loaded==0) return "Missing fresh EVC pairs • export after 5 min of charging";
        return loaded+" of 3 loaded comparisons • export by 5 min of charging";
    }

    String totals() {
        return "310D vs 3443 under load • "+(loaded==0?"no pairs":same+"/"+loaded+" equal at 0.1 kW")+" / "
            +attempts+" loaded BCB groups / "+idle+" idle pairs / EVC 3107 all samples • 10 A type "
            +ten+" / 16 A type "+sixteen;
    }
}
