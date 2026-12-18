package lu.fisch.canze.classes;

import java.util.Locale;
import lu.fisch.canze.actors.BitReader;

/** Phase 1.6 allowlist. Broadcast IDs are receive filters only, never request headers. */
public enum FluenceSignal {
    PACK_V("3203", 2), PACK_A("3204", 2), TEMP("2001", 1),
    AUX_V("3024", 1), AUX_A("3025", 1), BATTERY_12V("2005", 2),
    PELTIER("33FD", 1), FAN("33FE", 1), FAN_HZ("341E", 2),
    FAN_THRESHOLD("3421", 1), COOLING_REQUEST("3392", 1),
    LBC(0x7BB,0x79B,"04",75),
    BCB_ID(0x793,0x792,"80",20), BCB_BOOT(0x793,0x792,"F180",5),
    BCB_MIN(0x793,0x792,"3114",1), BCB_MAX(0x793,0x792,"310F",1),
    BCB_POWER(0x793,0x792,"310D",1), BCB_SWITCH(0x793,0x792,"310C",1),
    BCB_INPUT(0x793,0x792,"3105",1), BCB_VOLTS(0x793,0x792,"310B",1),
    BCB_CURRENT(0x793,0x792,"310E",1), BCB_LIMIT(0x793,0x792,"3109",1),
    BCB_PWM(0x793,0x792,"3139",1), BCB_SLOW(0x793,0x792,"3133",1),
    PACK(0x42E,8), PLUG(0x654,8), MAINS(0x62D,4),
    CLUSTER(0x656,6), TIMERS(0x65B,3), SELECT(0x657,2),
    DISPLAY(0x650,6), PREHEAT(0x1FD,6), PROGRESS(0x427,4);

    public final int rx, tx;
    public final String request, prefix;
    private final int bytes;

    FluenceSignal(int rx,int size) { this(rx,-1,"",size); }
    FluenceSignal(String did,int size) { this(0x7EC,0x7E4,did,size); }
    FluenceSignal(int rx,int tx,String did,int size) {
        this.rx=rx;
        this.tx=tx;
        request=tx<0?"":(did.length()==2?"21":"22")+did;
        prefix=tx<0?"":"6"+request.substring(1);
        bytes=size;
    }

    public boolean passive() { return tx<0; }

    public String address() {
        return passive()?String.format(Locale.US,"CAN %03X",rx)
                :String.format(Locale.US,"%03X/%03X",tx,rx);
    }

    /** Only the bytes after a matching positive response are interpreted. */
    public byte[] payload(String raw) {
        if (raw==null || raw.length()%2!=0 || !raw.matches("[a-fA-F0-9]+")
                || !raw.regionMatches(true,0,prefix,0,prefix.length())) return null;
        int n=(raw.length()-prefix.length())/2;
        if (n<bytes || (passive() && n>8)) return null;
        return BitReader.decodeHex(raw.substring(prefix.length()));
    }

    private static int bits(byte[] b,int start,int end) {
        return (int)BitReader.read(b,start,end);
    }

    /** Returns NaN for uncalibrated signals, unavailable codes or implausible ranges. */
    public double value(byte[] b) {
        if (b==null) return Double.NaN;
        int x=bits(b,0,bytes==2?15:7);
        if (!passive() && bytes<=2 && x==(bytes==2?65535:255)) return Double.NaN;
        switch (this) {
            case PACK_V: return range(x*0.5,200,500);
            case PACK_A: return range((x-32768)*0.25,-300,300);
            case AUX_V: return range((x+40)*0.1,8,17);
            case AUX_A: return x;
            case BATTERY_12V: return x*0.01;
            case TEMP: case FAN_THRESHOLD: return x-40;
            case FAN_HZ: return x;
            case PELTIER: case FAN: case COOLING_REQUEST: return x&1;
            case MAINS: return range(bits(b,20,28)*0.1,0,51);
            case PACK: return range(bits(b,38,43),0,62);
            case BCB_INPUT: return x/10.0;
            case BCB_VOLTS: return x==0?0:range(x+40,80,280);
            case BCB_LIMIT: return range(x,0,63);
            case BCB_CURRENT: return x;
            case LBC: return (b[73]&255)==255?Double.NaN:(b[73]&255)-40;
            case PLUG: return bits(b,2,2);
            default: return Double.NaN;
        }
    }

    private static double range(double v,double low,double high) {
        return v>=low && v<=high?v:Double.NaN;
    }

    static String number(double v) {
        return Double.isNaN(v)?"n/a":String.format(Locale.US,"%.2f",v);
    }

    private static String time(int minutes) {
        return minutes>=1440?"n/a ("+minutes+")":String.format(Locale.US,"%02d:%02d",minutes/60,minutes%60);
    }

    private static String scaled(int n,int invalid,double scale) {
        return n==invalid?"n/a":number(n*scale);
    }

    private static String hex(byte[] data,int start,int end) {
        StringBuilder out=new StringBuilder();
        for (int i=start;i<end;i++) out.append(String.format(Locale.US,"%02X",data[i]&255));
        return out.toString();
    }

    public static String temperatureSummary(byte[] body) {
        StringBuilder out=new StringBuilder("Min / mean / max ");
        for (int i=72;i<75;i++) {
            int v=body[i]&255;
            out.append(v==255?"n/a":String.valueOf(v-40)).append(i==74?" C":" / ");
        }
        if ((body[72]&255)!=255 && (body[74]&255)!=255)
            out.append(" / spread ").append((body[74]&255)-(body[72]&255)).append(" C");
        out.append(" / sensors");
        for (int i=2;i<72;i+=3) {
            int v=body[i]&255;
            out.append(' ').append(v==255?"n/a":String.valueOf(v-40));
        }
        return out.toString();
    }

    public String describe(byte[] b) {
        if (b==null) return "No valid sample";
        double v=value(b);
        switch(this) {
            case PACK_V: case BATTERY_12V: return number(v)+" V";
            case PACK_A: return number(v)+" A";
            case AUX_V: return "DC/DC candidate "+number(v)+" V";
            case AUX_A: return "DC/DC candidate "+number(v)+" A";
            case TEMP: case FAN_THRESHOLD: return number(v)+" C";
            case FAN_HZ: return number(v)+" Hz (candidate)";
            case FAN: case PELTIER: case COOLING_REQUEST: return Double.isNaN(v)?"Unavailable":v==1?"Requested":"Off";
            case MAINS: return "AC candidate "+number(v)+" kW";
            case PLUG: return v==1?"Connected":"Disconnected";
            case PACK: return "SOC "+scaled(bits(b,0,12),8191,0.02)+"% / pilot "+number(v)+" A";
            case BCB_INPUT: return number(v)+" A AC (estimated)";
            case BCB_VOLTS: return number(v)+" V AC (estimated)";
            case BCB_LIMIT: return number(v)+" A advertised (candidate)";
            case BCB_CURRENT: return Double.isNaN(v)?"Unavailable":"Raw "+(b[0]&255);
            case BCB_MIN: return "Min current code "+(b[0]&63);
            case BCB_MAX: return (b[0]&127)==127?"Unavailable":"Max current code "+(b[0]&127);
            case BCB_POWER: return "Slow power code "+(b[0]&127);
            case BCB_SWITCH: return "Limit switch bit "+bits(b,6,6)+" / LED "+bits(b,7,7);
            case BCB_ID: return "Hardware "+hex(b,9,14)+" / software "+hex(b,14,16)
                    +" / edition "+hex(b,16,18)+" / calibration "+hex(b,18,20);
            case BCB_BOOT: return "Boot software "+hex(b,0,5);
            case LBC: return temperatureSummary(b);
            case CLUSTER: return "Schedule candidates "+time(bits(b,21,31))+" / "+time(bits(b,32,42));
            case TIMERS: return "Timer candidates "+time(bits(b,0,10))+" / "+time(bits(b,12,22));
            case SELECT: return "Selection code "+bits(b,0,1)+" / key "+bits(b,8,9);
            case DISPLAY: return "Display code "+bits(b,40,41)+" / state "+bits(b,42,44);
            case PREHEAT: return "Activation bit "+bits(b,32,32)+" / remaining field "+bits(b,33,39);
            case PROGRESS: return "Progress code "+bits(b,26,28);
            default: return "Raw "+(b[0]&255)+" (scale unverified)";
        }
    }
}
