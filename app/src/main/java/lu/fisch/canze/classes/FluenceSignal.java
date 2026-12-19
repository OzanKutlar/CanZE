package lu.fisch.canze.classes;

import java.util.Locale;
import lu.fisch.canze.actors.BitReader;

/** Phase 1.7.1 allowlist. Broadcast IDs are receive filters only, never request headers. */
public enum FluenceSignal {
    PACK_V("3203", 2), PACK_A("3204", 2), TEMP("2001", 1),
    AUX_V("3024", 1), AUX_A("3025", 1), BATTERY_12V("2005", 2),
    PELTIER("33FD", 1), FAN("33FE", 1), FAN_HZ("341E", 2),
    FAN_THRESHOLD("3421", 1), COOLING_REQUEST("3392", 1),
    LBC(0x7BB,0x79B,"04",75),
    EVC_TYPE("3107",1), EVC_BCB("3443",1), EVC_BATTERY("3444",1),
    EVC_MAINS("3445",2), EVC_MODE("33EC",1), EVC_ID("80",20),
    // Only in the optional compatibility check. These fields have no verified
    // scale or write semantics on the Fluence D300 / 0202 pair.
    BCB_AC_CFG(0x793,0x792,"5070",1), EVC_SLOW_READ("310F",1),
    BCB_PARTS(0x793,0x792,"EF",20),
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

    // Fluence column in FFC_Frames.csv. The ELM uses this to size its
    // passive receive window. Standalone recorder frames bypass Frames.load.
    public int broadcastIntervalMs() {
        switch (this) {
            case PLUG: case MAINS: return 500;
            case DISPLAY: return 300;
            default: return passive()?100:0;
        }
    }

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
        if ((this==BCB_AC_CFG || this==EVC_SLOW_READ) && n>16) return null;
        // The compared DIDs have fixed widths. An unexpected layout is evidence
        // to preserve in the raw log, never a number for the comparison.
        switch (this) {
            case BCB_SWITCH: case BCB_POWER: case BCB_INPUT: case BCB_SLOW:
            case EVC_BCB: case EVC_TYPE: case EVC_BATTERY: case EVC_MAINS: case EVC_MODE:
                if (n!=bytes) return null;
                break;
            default: break;
        }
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
            // Bit offsets in *_Fields.csv include a 3-byte positive-response header.
            case BCB_SWITCH: return x & 7;
            case BCB_POWER: return (x & 127)==127?Double.NaN:(x & 127)/10.0;
            case BCB_SLOW: return x/10.0;
            case EVC_TYPE: return (x&3)==1?10:(x&3)==2?16:Double.NaN;
            case EVC_BCB: return x/10.0;
            case EVC_BATTERY: return x*0.3;
            case EVC_MAINS: return range(x/10.0,0,51); // 100 W per count
            case EVC_MODE: return range(x&7,0,6);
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

    private static String identifier(byte[] b,int start,int end) {
        StringBuilder text=new StringBuilder();
        for (int i=start;i<end;i++) {
            int ch=b[i]&255;
            if (ch<32 || ch>126) return "hex "+hex(b,start,end);
            text.append((char)ch);
        }
        return text.toString().trim();
    }

    // 2180 has a five-character suffix for each of the two part numbers.
    // Multiple vehicle families share prefix codes. Report the codes separately.
    private static String identity(byte[] b) {
        String codes=b.length>=22?" / prefix codes "+hex(b,20,21)+" and "+hex(b,21,22):"";
        return "Part suffix "+identifier(b,0,5)+" / hardware suffix "+identifier(b,9,14)
            +" / supplier "+identifier(b,6,9)+" / diag "+hex(b,5,6)
            +" / software "+hex(b,14,16)+" / edition "+hex(b,16,18)
            +" / calibration "+hex(b,18,20)+codes;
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
            case BCB_MIN: return (b[0]&63)==63?"Reserved candidate 0x3F":"Min current code "+(b[0]&63);
            case BCB_MAX: return (b[0]&127)==127?"Unavailable":"Max current code "+(b[0]&127);
            case BCB_POWER: return "BCB max   "+number(v)+" kW candidate / 0x"+hex(b,0,1);
            case BCB_SLOW: return "Slow current   "+number(v)+" A candidate / side unknown";
            case BCB_SWITCH:
                if (Double.isNaN(v)) return "Switch unavailable";
                return "J1772 "+((b[0]&4)!=0?"closed":"open")
                    +" / limit button "+((b[0]&2)!=0?"pressed":"released")
                    +" / LED "+((b[0]&1)!=0?"on":"off")+" / 0x"+hex(b,0,1);
            case BCB_AC_CFG: case EVC_SLOW_READ:
                String body=hex(b,0,b.length);
                return "Read reply 0x"+body+(body.matches("F+")?" (possible unavailable value)":" (unverified)");
            case BCB_ID: case EVC_ID: return identity(b);
            case BCB_PARTS: return "Hardware "+identifier(b,0,10)+" / software "+identifier(b,10,20);
            case EVC_TYPE: return "EVC   "+(Double.isNaN(v)?"unavailable":((int)v)+" A type");
            case EVC_BCB: return "EVC   "+number(v)+" kW available from BCB";
            case EVC_BATTERY: return "EVC   "+number(v)+" kW battery allowance";
            case EVC_MAINS: return "EVC   "+number(v)+" kW mains estimate";
            case EVC_MODE:
                String[] modes={"awake","normal","standby","slow charge","quick charge","Nissan quick","zero amp"};
                return "EVC   "+(Double.isNaN(v)?"unavailable":modes[(int)v]);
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
