/*
    CanZE
    Take a peek into your car's inner workings

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.
*/

package lu.fisch.canze.classes;

import android.content.SharedPreferences;

/** Accumulates observed DC energy only. Never bridge a stale gap or process restart. */
public final class ChargeSession {

    private static final double MAX_POWER_KW = 400.0;
    private static final double MS_PER_HOUR = 3600000.0;

    private static final String KEY_START = "chargeSession.startMs";
    private static final String KEY_ENERGY = "chargeSession.integratedKwh";
    private static final long MAX_GAP_MS = 6000L;

    /** Keys written by the previous integrating implementation; removed on save. */
    private static final String[] OBSOLETE_KEYS = {
            "chargeSession.powerKw", "chargeSession.energyKwh",
            "chargeSession.liveKwh",
            "chargeSession.liveSocRise",
            "chargeSession.lastSoc",
            "chargeSession.lastSocMs",
            "chargeSession.estimated"
    };

    private final SharedPreferences prefs;

    private long startMs;
    private double powerKw;
    private double energyKwh;
    private long lastMs = -1;
    private long covered, interpolatedMs;
    private double interpolatedKwh;
    private long cadence=4000;
    public synchronized long interpolatedMs() { return interpolatedMs; }
    public synchronized double interpolatedKwh() { return interpolatedKwh; }
    public synchronized long coverageMs() { return covered; }

    public ChargeSession(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    /** Restores the stored session, or starts a new one at nowMs if there is none. */
    public synchronized void load(long nowMs) {
        if (prefs == null || !prefs.contains(KEY_START) || !prefs.contains(KEY_ENERGY)) {
            reset(nowMs);
            return;
        }
        try {
            startMs = prefs.getLong(KEY_START, nowMs);
            interpolatedMs=prefs.getLong("chargeSession.interpolatedMs",0);
            interpolatedKwh=readDouble("chargeSession.interpolatedKwh",0);
            cadence=4000;
            covered = prefs.getLong("chargeSession.coverage",0);
            energyKwh = readDouble(KEY_ENERGY, 0.0);
            lastMs = -1;
        } catch (ClassCastException e) {
            // Stored with another type: start over rather than guess.
            reset(nowMs);
            return;
        }
        sanitise(nowMs);
    }

    private void sanitise(long nowMs) {
        if (interpolatedMs<0 || covered<0 || Double.isNaN(interpolatedKwh)
                || Double.isInfinite(interpolatedKwh) || interpolatedKwh<0 || startMs <= 0L || startMs > nowMs || Double.isNaN(energyKwh)
                || Double.isInfinite(energyKwh) || energyKwh < 0) reset(nowMs);
    }

    /** Starts a fresh session at nowMs and persists it. */
    public synchronized void reset(long nowMs) {
        startMs = nowMs;
        covered = interpolatedMs = 0;
        interpolatedKwh = 0;
        cadence = 4000;
        energyKwh = 0;
        lastMs = -1;
        save();
    }

    public synchronized void onPower(double kw) {
        onPower(kw, System.currentTimeMillis());
    }

    /** Hold the previous sample until the next fresh observation. */
    public synchronized void onPower(double kw, long nowMs) {
        if (nowMs < startMs || !isValidPower(kw)) {
            breakSampling();
            return;
        }
        long elapsed = nowMs - lastMs;
        if (lastMs >= 0 && elapsed > 0 && elapsed <= MAX_GAP_MS) {
            energyKwh += powerKw * elapsed / MS_PER_HOUR;
            covered += elapsed;
        }
        lastMs = nowMs;
        powerKw = kw;
    }

    /** Recorder only. Integrate between two valid observations. Keep longer
     * intervals separate and cap the adaptive window even on a very slow link. */
    public synchronized void visitPower(double kw,long nowMs) {
        if (nowMs<startMs || !isValidPower(kw)) { breakSampling(); return; }
        long gap=nowMs-lastMs;
        long maxGap=Math.min(18000,Math.max(10000,3*cadence));
        if (lastMs>=0 && gap>0 && gap<=maxGap) {
            double kwh=(powerKw+kw)*0.5*gap/MS_PER_HOUR;
            if (gap<=MAX_GAP_MS) {
                energyKwh+=kwh;
                covered+=gap;
            } else {
                interpolatedKwh+=kwh;
                interpolatedMs+=gap;
            }
            cadence=(3*cadence+gap)/4;
        }
        lastMs=nowMs;
        powerKw=kw;
    }

    public synchronized void breakSampling() {
        lastMs = -1;
    }

    public synchronized long getElapsedMs(long nowMs) {
        return Math.max(0L, nowMs - startMs);
    }

    /** No extrapolation beyond the last observed sample. */
    public synchronized double getEnergyKwh(long nowMs) {
        return energyKwh+interpolatedKwh;
    }

    /** Persists the session; a no-op for in-memory sessions. */
    public synchronized void save() {
        if (prefs == null) return;
        SharedPreferences.Editor editor = prefs.edit()
                .putLong("chargeSession.interpolatedMs",interpolatedMs)
                .putLong("chargeSession.interpolatedKwh",Double.doubleToRawLongBits(interpolatedKwh))
                .putLong("chargeSession.coverage",covered)
                .putLong(KEY_START, startMs)
                .putLong(KEY_ENERGY, Double.doubleToRawLongBits(energyKwh));
        for (String key : OBSOLETE_KEYS) editor.remove(key);
        editor.apply();
    }

    private double readDouble(String key, double fallback) {
        return Double.longBitsToDouble(prefs.getLong(key, Double.doubleToRawLongBits(fallback)));
    }

    private static boolean isValidPower(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v) && v >= 0.0 && v <= MAX_POWER_KW;
    }
}

