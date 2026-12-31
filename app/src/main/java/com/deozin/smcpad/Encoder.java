package com.deozin.smcpad;

/** One endless encoder (SMC-PAD knob). Factory type is CC absolute: value
 *  sweeps 0..127 and wraps, which makes FX jump. Correct type is CW relative
 *  (set in MidiSuite). This class auto-detects per knob and always outputs a
 *  smooth delta (0..1 range units), never an absolute jump:
 *   - absolute: delta = shortest-path unwrap of (v-last), so 127->0 = +1.
 *   - relative: min-magnitude decode covering 64-center (65=+1, 63=-1) and
 *     two's-complement (1=+1, 127=-1) conventions.
 *  Detection: repeated identical values in the relative set, or jumps landing
 *  in the center band, score relative; monotonic small-step travel over a
 *  wide range (incl. wrap continuing same direction) scores absolute. */
public class Encoder {
    public static final int UNKNOWN=0, ABSOLUTE=1, RELATIVE=2;
    private int mode=UNKNOWN, last=-1, relScore=0, absScore=0, travel=0, sameCount=0;

    public String modeName(){ return mode==ABSOLUTE?"absoluto":mode==RELATIVE?"relativo CW":"detectando"; }
    public int mode(){ return mode; }

    private static boolean inRelSet(int v){
        return v<=3 || v>=124 || (v>=62 && v<=66);
    }
    /** Feed raw CC value 0..127, returns delta in 0..1 parameter units. */
    public float process(int v){
        if(last<0){ last=v; return 0f; }
        int d=v-last;
        int unwrap=((d+64)&0x7f)-64; // shortest path, handles wrap
        if(mode==UNKNOWN){
            if(d==0){
                sameCount++;
                if(inRelSet(v)) relScore+=2;
            } else {
                sameCount=0;
                if(Math.abs(unwrap)>=1 && Math.abs(unwrap)<=8){
                    travel+=Math.abs(unwrap);
                    if(!((last>=60&&last<=68)&&(v>=60&&v<=68))) absScore+=1;
                    if(travel>40) absScore+=4;
                } else if(Math.abs(d)>20){
                    if((v>=56&&v<=72)||(last>=56&&last<=72)) relScore+=3;
                    // wrap pair alone is ambiguous (abs wrap vs relative reverse);
                    // only counts if travel already showed a sweep
                    if(travel>20) absScore+=2;
                }
            }
            if(relScore>=4 && relScore>=absScore+2) mode=RELATIVE;
            else if(absScore>=5 && absScore>=relScore+3) mode=ABSOLUTE;
        }
        float delta;
        if(mode==RELATIVE || (mode==UNKNOWN && inRelSet(v) && (d==0 || Math.abs(d)>20))){
            delta = relDecode(v) * 0.010f; // ~100 ticks full sweep
        } else {
            // absolute (or undecided sweep): delta-only, scaled a bit up so a
            // full physical turn covers the FX range without jumping
            delta = unwrap * (1.25f/127f);
            if(Math.abs(delta)>0.25f) delta=Math.signum(delta)*0.25f; // anti-jump cap
        }
        last=v;
        return delta;
    }
    /** Smallest-magnitude interpretation among center-64 and two's-complement. */
    static int relDecode(int v){
        int center=v-64;
        int tc = v<64 ? v : v-128;
        int best = Math.abs(center)<=Math.abs(tc) ? center : tc;
        if(best>16) best=16; if(best<-16) best=-16;
        return best;
    }
}
