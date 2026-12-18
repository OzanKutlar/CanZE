package lu.fisch.canze.classes;

import java.util.Locale;
import lu.fisch.canze.actors.BitReader;

/** Fixed reads from EVC, CLIM and BCB Fields.csv. Bit numbers include response headers. */
public enum FluenceProbe {
    FIRST("Schedule 1", "34C3", 24,39,"min"),
    SECOND("Schedule 2", "34C4",24,39,"min"),
    CLOCK("Vehicle clock","34BE",24,39,"min"),
    CLUSTER("Cluster selection","34B9",30,31,""),
    STORED("Stored program code","34BA",30,31,""),
    PANEL("Climate selection","34C1",30,31,""),
    ACTIVE("Climate request","34B8",31,31,""),
    AUTH("Immediate authorization","34BF",30,31,""),
    LEFT("Time remaining","34BD",24,31,"min"),
    AVAILABLE("Available power field","34C9",24,39,"kW",10,0),
    POWER("Climate allowance","34CA",24,31,"W"),
    COOL("Battery cooling","34A7",29,31,""),
    HEAT("Battery heating","34A8",29,31,""),
    LIMIT("Charge type","3107",30,31,""),
    CURRENT("Measured current","3110",24,31,"A"),
    JB("JB2 setpoint","34AD",24,39,"A",1,32768),
    DISPLAY("Climate display","44",131,132,"",1,0,0x764,0x744),
    BUTTON("Climate button","28",108,109,"",1,0,0x764,0x744),
    EVSE("Station limit","3109",24,31,"A",0.1,0,0x793,0x792),
    MAX("Charger max field","310F",25,31,"",1,-32,0x793,0x792),
    INPUT("Input limit","FFF1",27,30,"A",1,-10,0x793,0x792),
    PWM("Pilot PWM field","3139",24,31,"%",100,0,0x793,0x792),
    PILOT("Pilot duty","5026",24,31,"%",1,0,0x793,0x792),
    PHASE("Phase 1 current","503C",24,39,"A",0.0625,3200,0x793,0x792),
    SUM("Mains sum","504B",24,39,"A",0.0625,9600,0x793,0x792);

    public final String label, request;
    public final int rx, tx;
    private final int first, last, offset;
    private final double scale;
    private final String unit;

    FluenceProbe(String name,String id,int from,int to,String unit) {
        this(name,id,from,to,unit,1,0);
    }
    FluenceProbe(String name,String id,int from,int to,String unit,double scale,int offset) {
        this(name,id,from,to,unit,scale,offset,0x7EC,0x7E4);
    }
    FluenceProbe(String name,String id,int from,int to,String unit,double scale,int offset,int rx,int tx) {
        this.label=name;
        this.request=(id.length()==2 ? "21" : "22")+id;
        this.first=from;
        this.last=to;
        this.unit=unit;
        this.scale=scale;
        this.offset=offset;
        this.rx=rx;
        this.tx=tx;
    }

    public String prefix() { return "6"+request.substring(1); }

    public String address() {
        return String.format(Locale.US,"%s %03X/%03X",rx==0x7EC?"EVC":rx==0x764?"CLIM":"BCB",tx,rx);
    }

    public String decode(String raw, String problem) {
        if (problem.length()>0) return "Inconclusive · "+problem;
        String data=raw==null?"":raw.toUpperCase(Locale.US);
        if (data.length()%2!=0 || !data.matches("[0-9A-F]+")) return "Inconclusive · malformed";
        if (data.startsWith("7F"+request.substring(0,2)) && data.length()==6) {
            String nrc=data.substring(4);
            if ("11".equals(nrc) || "12".equals(nrc) || "31".equals(nrc))
                return "Unsupported in this session · NRC "+nrc;
            return "Inconclusive · NRC "+nrc;
        }
        if (!data.startsWith(prefix())) return "Inconclusive · unexpected response";
        byte[] bytes=BitReader.decodeHex(data);
        if (!BitReader.fits(bytes,first,last)) return "Inconclusive · short response";
        int v=(int)BitReader.read(bytes,first,last);
        int width=last-first+1;
        if (width>4 && BitReader.isAllOnes(v,width)) return "Supported · unavailable";
        return "Supported · "+format(v);
    }

    private String format(int v) {
        switch(this) {
            case EVSE: return v<=63?v+" A advertised (candidate)":"Raw "+v+" (scale unverified)";
            case PWM: return "Raw "+v+" (scale unverified)";
            case FIRST: case SECOND: case CLOCK:
                return v<1440 ? String.format(Locale.US,"%02d:%02d (%d min)",v/60,v%60,v)
                        : "out of range ("+v+" min)";
            case DISPLAY: case CLUSTER: case PANEL: return pick(v,"Off","Program 1","Program 2","Unavailable");
            case BUTTON: return "Toggle "+(v&1)+" / hold "+(v>>1);
            case ACTIVE: return pick(v,"Off","Requested");
            case AUTH: return pick(v,"None","PTC only","AC only","PTC + AC");
            case LIMIT: return pick(v,"Unavailable","10 A type","16 A type");
            case HEAT: return pick(v,"None","Air PTC, 2 relays","Air PTC, 3 relays","Air PTC via mux","Coolant heater");
            case COOL: return pick(v,"None","Air via PAC","Air via HVAC","Water with chiller","Water without chiller");
            default:
                double n=(v-offset)*scale;
                return ((int)n==n?Integer.toString((int)n):Double.toString(n))+(unit.length()>0?" "+unit:"");
        }
    }

    private static String pick(int v,String... labels) {
        return v<labels.length?labels[v]:"Unknown code "+v;
    }

    /** Exercises the production decoder without submitting a request. */
    public String demo(int step) {
        int slot=step==4?1:step==5?2:0;
        int value=0;
        switch(this) {
            case FIRST: value=step==0?390:step==1?420:450; break;
            case SECOND: value=step>=3?900:930; break;
            case CLOCK: value=410+step; break;
            case STORED: case CLUSTER: case PANEL: case DISPLAY: value=slot; break;
            case LIMIT: value=step>=7?2:0; break;
            case CURRENT: value=step==8?16:0; break;
            case COOL: value=1; break;
            case EVSE: value=step>=7?16:0; break;
            case PHASE: case SUM: value=offset+(step==8?256:0); break;
            case JB: value=offset; break;
            case INPUT: return "7F2231";
            default: break;
        }
        byte[] bytes=new byte[last/8+1];
        for (int i=last;i>=first;i--,value>>=1)
            bytes[i/8]|=(byte)((value&1)<<(7-i%8));
        StringBuilder out=new StringBuilder(prefix());
        for (int i=prefix().length()/2;i<bytes.length;i++)
            out.append(String.format(Locale.US,"%02X",bytes[i]&255));
        return out.toString();
    }
}
