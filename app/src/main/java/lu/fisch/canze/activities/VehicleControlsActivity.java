package lu.fisch.canze.activities;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.*;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import lu.fisch.canze.bluetooth.BluetoothManager;
import lu.fisch.canze.classes.FluenceCapture;
import lu.fisch.canze.classes.FluenceProbe;
import lu.fisch.canze.devices.Device;

/** User-paced reads only. A capture is committed only after the last result. */
public final class VehicleControlsActivity extends CanzeActivity {
    private static final int HISTORY=30;
    private final FluenceProbe[] probes=FluenceProbe.values();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private CheckBox demo;
    private Spinner steps;
    private Button scan, share;
    private TextView status, results;
    private Device device;
    private Device.ProbeJob pending;
    private FluenceCapture capture;
    private int index, step, generation;
    private SharedPreferences store;
    private int count;

    @Override protected void initListeners() { }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (isFinishing() || MainActivity.getInstance()==null) return;
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(16*getResources().getDisplayMetrics().density);
        panel.setPadding(pad,pad,pad,pad);
        TextView hint=new TextView(this);
        hint.setText("Fluence Z.E.  •  Read only\nPark first. Make the selected change in the car, then capture. ◆ marks changes since the last capture.");
        panel.addView(hint);
        demo=new CheckBox(this);
        demo.setText("Demo • simulated responses");
        demo.setChecked(MainActivity.device==null || BluetoothManager.getInstance().isDummyMode());
        panel.addView(demo);
        steps=new Spinner(this);
        ArrayAdapter<String> options=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,FluenceCapture.STEPS);
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        steps.setAdapter(options);
        panel.addView(steps);
        LinearLayout actions=new LinearLayout(this);
        scan=new Button(this);
        share=new Button(this);
        scan.setText("Capture");
        share.setText("Export TSV");
        actions.addView(scan,new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(share,new LinearLayout.LayoutParams(0,-2,1));
        panel.addView(actions);
        status=new TextView(this);
        status.setTextSize(15);
        panel.addView(status);
        results=new TextView(this);
        results.setTextSize(16);
        results.setTextIsSelectable(true);
        results.setPadding(0,pad,0,pad);
        panel.addView(results);
        ScrollView scroll=new ScrollView(this);
        scroll.addView(panel);
        setContentView(scroll);
        demo.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { loadHistory(); }
        });
        scan.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (capture==null) startCapture(); else cancel("Cancelled");
            }
        });
        share.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { export(); }
        });
        loadHistory();
    }

    private String row(int i) { return store.getString("scan"+(i%HISTORY),""); }

    private void loadHistory() {
        store=getSharedPreferences(demo.isChecked()?"fluenceDemo1":"fluenceLive1",MODE_PRIVATE);
        count=store.getInt("count",0);
        steps.setSelection(store.getInt("next",0));
        results.setText(count==0?"":FluenceCapture.summary(row(count-1)));
        status.setText(historyLabel());
        controls(false);
    }

    private String historyLabel() {
        return (demo.isChecked()?"DEMO":"LIVE")+"  •  "+Math.min(count,HISTORY)
                +" saved (latest "+HISTORY+")";
    }

    private void controls(boolean busy) {
        scan.setKeepScreenOn(busy);
        demo.setEnabled(!busy);
        steps.setEnabled(!busy);
        share.setEnabled(!busy && count>0);
        scan.setText(busy?"Cancel":"Capture");
    }

    private boolean ready() {
        BluetoothManager bt=BluetoothManager.getInstance();
        return device!=null && device==MainActivity.device && !bt.isDummyMode()
                && MainActivity.car==MainActivity.CAR_FLUENCE
                && bt.getConnectionState()==BluetoothManager.CONNECTION_READY;
    }

    private void startCapture() {
        if (!MainActivity.isSafe()) return;
        device=MainActivity.device;
        if (!demo.isChecked() && !ready()) {
            status.setText("Select Fluence and wait for the ELM327 to be ready, or choose Demo.");
            return;
        }
        step=steps.getSelectedItemPosition();
        if (step<0) return;
        capture=new FluenceCapture(demo.isChecked(),step,count==0?"":row(count-1));
        index=0;
        generation++;
        controls(true);
        results.setText("");
        next();
    }

    private final Runnable timeout=new Runnable() {
        public void run() { cancel("Poller timeout. Check Bluetooth and retry."); }
    };
    private final Runnable advance=new Runnable() {
        public void run() { next(); }
    };

    private void next() {
        if (capture==null) return;
        if (index==probes.length) {
            int following=Math.min(step+1,FluenceCapture.STEPS.length-1);
            store.edit().putString("scan"+(count%HISTORY),capture.rows())
                    .putInt("count",count+1).putInt("next",following).apply();
            capture=null;
            loadHistory();
            return;
        }
        final FluenceProbe probe=probes[index];
        status.setText((demo.isChecked()?"DEMO":"LIVE")+"  •  "+(index+1)+"/"+probes.length+"  "+probe.label);
        if (demo.isChecked()) {
            accept(probe,probe.demo(step),"",0);
            return;
        }
        if (!ready() || !MainActivity.isSafe()) {
            cancel("Connection or vehicle state changed");
            return;
        }
        final int token=generation;
        pending=new Device.ProbeJob(probe,new Device.ProbeListener() {
            public void result(final String raw,final String error,final long ms) {
                handler.post(new Runnable() {
                    public void run() {
                        if (token==generation && capture!=null) accept(probe,raw,error,ms);
                    }
                });
            }
        });
        if (!device.enqueueProbe(pending)) {
            cancel("Scanner busy. Retry shortly.");
            return;
        }
        handler.postDelayed(timeout,12000);
    }

    private void accept(FluenceProbe p,String raw,String error,long ms) {
        handler.removeCallbacks(timeout);
        pending=null;
        results.append(capture.add(p,System.currentTimeMillis()-ms,raw,error,ms));
        index++;
        handler.postDelayed(advance,demo.isChecked()?20:30);
    }

    private void cancel(String reason) {
        generation++;
        handler.removeCallbacksAndMessages(null);
        if (pending!=null) device.cancelProbe(pending);
        pending=null;
        capture=null;
        controls(false);
        status.setText(reason+" • Partial capture discarded. "+historyLabel());
        results.setText(count==0?"":FluenceCapture.summary(row(count-1)));
    }

    @Override protected void onPause() {
        if (capture!=null) cancel("Paused");
        super.onPause();
    }

    private void export() {
        final StringBuilder text=new StringBuilder(FluenceCapture.HEADER);
        for (int i=Math.max(count-HISTORY,0);i<count;i++) text.append(row(i));
        final String name=demo.isChecked()?"Fluence-DEMO.tsv":"Fluence-LIVE.tsv";
        share.setEnabled(false);
        new Thread(new Runnable() {
            public void run() {
                try {
                    File dir=new File(getCacheDir(),"fluence-reports");
                    if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create report directory");
                    File report=new File(dir,name);
                    FileOutputStream out=new FileOutputStream(report);
                    try { out.write(text.toString().getBytes("UTF-8")); }
                    finally { out.close(); }
                    final Uri uri=FileProvider.getUriForFile(VehicleControlsActivity.this,
                            getPackageName()+".fluence.reports",report);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (isFinishing() || capture!=null) return;
                            share.setEnabled(count>0);
                            Intent send=new Intent(Intent.ACTION_SEND).setType("text/tab-separated-values")
                                    .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            try { startActivity(Intent.createChooser(send,"Share "+name)); }
                            catch (RuntimeException ex) { status.setText("Cannot share report. "+ex.getMessage()); }
                        }
                    });
                } catch (final Exception ex) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (isFinishing() || capture!=null) return;
                            share.setEnabled(count>0);
                            status.setText("Export failed. "+ex.getMessage());
                        }
                    });
                }
            }
        },"Fluence-export").start();
    }
}
