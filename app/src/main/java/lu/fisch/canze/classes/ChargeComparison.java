package lu.fisch.canze.classes;

import static lu.fisch.canze.classes.FluenceSignal.*;

/** Compare adjacent samples, never a network screenshot with an unrelated reading. */
final class ChargeComparison {
    private long iAt, acAt, dcAt, auxAt, limitAt, pairedAt=-1;
    private double amps=Double.NaN, volts=Double.NaN, ac=Double.NaN, dc=Double.NaN;
    private double aux=Double.NaN, limit=Double.NaN;
    private double idleSum, activeSum, inputSum, pairedSum;
    private int idle, active, pairs;
    private String comparison="";

    void clearPairs() {
        amps=volts=ac=dc=aux=limit=Double.NaN;
        comparison="";
    }

    void input(FluenceSignal p,double value,long now) {
        if (p==BCB_INPUT) {
            amps=value;
            iAt=now;
            ac=volts=Double.NaN;
            comparison="";
        } else if (p==BCB_VOLTS) {
            volts=value;
            acAt=now;
            ac=now-iAt<=4000 && volts>0 && amps>0.2?volts*amps/1000:Double.NaN;
        } else if (p==BCB_LIMIT) {
            limit=value;
            limitAt=now;
        }
    }

    void auxiliary(double watts,long now) {
        aux=watts;
        auxAt=now;
    }

    String battery(double kw,long now,boolean charging) {
        dc=kw;
        dcAt=now;
        if (Double.isNaN(kw)) return "";
        if (kw<=0) { idleSum+=kw; idle++; }
        if (!charging || kw<=0) return "";
        activeSum+=kw;
        active++;
        if (Double.isNaN(ac) || now-acAt>6000 || now-iAt>8500 || acAt==pairedAt) return "";
        pairedAt=acAt;
        inputSum+=ac;
        pairedSum+=dc;
        pairs++;
        comparison="Assuming power factor 1 • "+number(100*dc/ac)+"% to battery / gap "+number(ac-dc)+" kW";
        if (!Double.isNaN(aux) && now-auxAt<=15000)
            comparison+=" / unaccounted after DC-DC "+number(ac-dc-aux/1000)+" kW";
        return " / "+number(ac)+" kVA / "+comparison+" / AC-DC skew "+(now-acAt)+" ms";
    }

    boolean acActive(long now) { return ac>0.2 && now-acAt<=15000; }
    boolean collectEnough() { return pairs>=2 && active>=3; }

    String dashboard(long now) {
        StringBuilder b=new StringBuilder();
        b.append("AC estimate   ").append(number(now-acAt<=20000?volts:Double.NaN)).append(" V   ")
                .append(number(now-iAt<=20000?amps:Double.NaN)).append(" A   ")
                .append(number(now-acAt<=20000?ac:Double.NaN)).append(" kVA");
        b.append("\nPilot candidate   ").append(number(now-limitAt<=45000?limit:Double.NaN))
                .append(" A   •   Battery   ").append(number(now-dcAt<=15000?dc:Double.NaN)).append(" kW");
        b.append("\nDC-DC output estimate   ").append(number(now-auxAt<=30000?aux:Double.NaN)).append(" W");
        if (comparison.length()>0 && now-pairedAt<=15000) b.append('\n').append(comparison);
        return b.toString();
    }

    String summary() {
        return "Idle DC "+number(idle==0?Double.NaN:idleSum/idle)+" kW ("+idle+") / charging DC "
                +number(active==0?Double.NaN:activeSum/active)+" kW ("+active+") / "+pairs
                +" AC-DC pairs"+(pairs==0?"":" / mean "+number(inputSum/pairs)+" kVA / "
                +number(100*pairedSum/inputSum)+"% estimated at PF=1");
    }
}
