package lu.fisch.canze.classes;

import android.content.Context;
import android.os.SystemClock;
import java.io.*;
import java.util.Locale;

/** Process-owned recorder, driven by Device's existing poller. No activity, socket or wake lock retained. */
public final class FluenceRecorder {
    private static final long LIMIT=30*60*1000L;
    private static final String FILE="fluence-visits-v1.tsv";
    private static ChargeSession energy;
    private static FluenceRun run;
    private static File log;
    private static long until, last;
    private static String note="";
    private static int generation;

    private FluenceRecorder() {}

    public static synchronized ChargeSession session(Context context) {
        if (energy==null) {
            energy=new ChargeSession(context.getApplicationContext()
                    .getSharedPreferences("lu.fisch.canze.charging_hud",Context.MODE_PRIVATE));
            energy.load(System.currentTimeMillis());
        }
        return energy;
    }

    public static synchronized long delayMs() { return run==null?100:run.backoffMs(); }
    public static synchronized int modeIndex() { return run==null?0:run.mode.ordinal(); }
    public static synchronized String charger() {
        return active()?run.charger(SystemClock.elapsedRealtime()):"";
    }
    public static synchronized String cooling() {
        return active()?run.cooling(SystemClock.elapsedRealtime()):"";
    }

    public static synchronized void start(Context context,FluenceRun.Mode mode) {
        if (run!=null) return;
        log=new File(context.getFilesDir(),FILE);
        try {
            if (log.length()>4*1024*1024) {
                File old=new File(context.getFilesDir(),FILE+".prev");
                if (!log.renameTo(old)) throw new IOException("Could not rotate report");
            }
            last=SystemClock.elapsedRealtime();
            until=last+(mode==FluenceRun.Mode.CHECK?45000L:LIMIT);
            generation++;
            run=new FluenceRun(session(context),last,mode);
            note="";
            write(run.event(System.currentTimeMillis(),"START v1.7.1 / "+mode+" / read start timestamps / candidate scaling / PF=1 estimates only"));
        } catch (IOException ex) {
            note="Cannot start recording. "+ex.getMessage();
            run=null;
        }
    }

    private static void write(String text) {
        try {
            FileOutputStream stream=new FileOutputStream(log,true);
            try { stream.write(text.getBytes("UTF-8")); }
            finally { stream.close(); }
        } catch (IOException ex) {
            note="Recording stopped. "+ex.getMessage();
            run=null;
            energy.breakSampling();
        }
    }

    public static synchronized void stop(String reason) {
        if (run==null) return;
        energy.breakSampling();
        energy.save();
        note=reason+" • "+(run.mode==FluenceRun.Mode.CHECK?"":run.mode+" • ")
                +run.totals(SystemClock.elapsedRealtime());
        write(run.event(System.currentTimeMillis(),note));
        run=null;
    }

    public static synchronized boolean active() {
        if (run!=null && SystemClock.elapsedRealtime()>=until)
            stop(run.mode==FluenceRun.Mode.CHECK?"Check timed out":"30 minute limit");
        return run!=null;
    }

    public static synchronized String summary() {
        if (!active()) return note;
        long now=SystemClock.elapsedRealtime();
        return (now-last>9000?"Waiting for data • ":"Recording • ")+run.display(now);
    }

    public static synchronized void mark(String stage) {
        if (!active()) return;
        generation++;
        run.mark(stage);
        write(run.event(System.currentTimeMillis(),"MARK"));
    }

    public static final class Sample {
        public final FluenceSignal signal;
        private final int token;
        private Sample(FluenceSignal signal,int token) {
            this.signal=signal;
            this.token=token;
        }
    }

    public static synchronized Sample next() {
        if (!active()) return null;
        FluenceSignal next=run.next();
        return next==null?null:new Sample(next,generation);
    }
    public static synchronized void accept(Sample ticket,String data,String problem,long duration) {
        if (!active() || generation!=ticket.token) return;
        last=SystemClock.elapsedRealtime();
        String raw=data==null?"":data.toUpperCase(Locale.US);
        write(run.accept(ticket.signal,raw,problem,last,System.currentTimeMillis(),duration));
        if (run!=null && run.checkFinished()) stop("Check ended");
    }

    public static boolean hasReport(Context context) {
        return new File(context.getFilesDir(),FILE).length()>0
                || new File(context.getFilesDir(),FILE+".prev").length()>0;
    }

    /** Called on the export worker. Rows share the original ten-column capture schema. */
    public static synchronized void copyReports(Context context,OutputStream out) throws IOException {
        byte[] buf=new byte[8192];
        for (String name:new String[]{FILE+".prev",FILE}) {
            File file=new File(context.getFilesDir(),name);
            if (!file.isFile()) continue;
            FileInputStream input=new FileInputStream(file);
            try {
                int length;
                while ((length=input.read(buf))!=-1) out.write(buf,0,length);
            } finally { input.close(); }
        }
    }
}
