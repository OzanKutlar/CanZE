package lu.fisch.canze.activities;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import lu.fisch.canze.actors.Field;

/** Subscribe only to the last field of 6104. It follows all 24 decoded sensors. */
final class FluenceHeatmap extends LinearLayout {
    static final String LAST="7bb.6104.608";
    private final TextView header;
    private final TextView[] cells=new TextView[24];
    private final int dp;

    FluenceHeatmap(Context c) {
        super(c);
        dp=Math.max(1,Math.round(getResources().getDisplayMetrics().density));
        setOrientation(VERTICAL);
        setBackgroundColor(0xff111a28);
        setPadding(8*dp,8*dp,8*dp,8*dp);
        header=new TextView(c);
        header.setTextSize(15);
        header.setTextColor(Color.WHITE);
        header.setText("Waiting for 24 battery sensors…");
        header.setPadding(4*dp,4*dp,4*dp,10*dp);
        addView(header);
        for (int i=0;i<6;i++) {
            LinearLayout line=new LinearLayout(c);
            addView(line,new LayoutParams(-1,64*dp));
            for (int j=0;j<4;j++) {
                TextView tile=new TextView(c);
                cells[i*4+j]=tile;
                tile.setGravity(Gravity.CENTER);
                tile.setTextColor(Color.WHITE);
                tile.setTextSize(15);
                LayoutParams lp=new LayoutParams(0,-1,1);
                lp.setMargins(2*dp,2*dp,2*dp,2*dp);
                line.addView(tile,lp);
            }
        }
    }

    private static String degrees(double value) {
        return Double.isNaN(value)?"—":Math.round(value)+"°";
    }

    private static double read(int offset) {
        Field f=MainActivity.fields.getBySID("7bb.6104."+offset);
        return f==null?Double.NaN:f.getValue();
    }

    void update() {
        double low=read(592), avg=read(600), high=read(608);
        header.setText("Min "+degrees(low)+"   Mean "+degrees(avg)+"   Max "+degrees(high)
                +"   Δ "+degrees(high-low)+"\n°C  •  Sensor order  •  Color relative to mean");
        for (int i=0;i<24;i++) {
            double t=read(32+i*24);
            cells[i].setText((i+1)+"\n"+degrees(t));
            double delta=t-avg;
            int color=Double.isNaN(delta)?0xff354050:delta<=-2?0xff20589a:delta<0?0xff23667a:
                    delta>=2?0xffa24636:delta>0?0xff865824:0xff385462;
            cells[i].setBackgroundColor(color);
        }
    }
}
