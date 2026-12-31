package com.deozin.smcpad;

import java.util.ArrayList;
import java.util.List;

/** Pure BLE MIDI packet parser (no Android deps, unit-testable on JVM).
 *  Spec: packet = header byte (1 + timestampHigh6), then per message:
 *  timestampLow byte (1 + timestampLow7), status byte, data bytes.
 *  Running status: timestampLow followed directly by data bytes.
 *  13-bit millisecond timestamp unwrapped; jitter = excess delay vs the
 *  minimum observed (arrival - deviceTs) offset, with slow drift adaptation. */
public class BleMidiParser {
    public static class Event {
        public int status, d1, d2;      // d2 = -1 for 1-data-byte messages
        public long bleTsMs;            // unwrapped device timestamp (ms)
        public float jitterMs;          // excess delay estimate for this event
        public Event(int s,int a,int b,long ts,float j){status=s;d1=a;d2=b;bleTsMs=ts;jitterMs=j;}
        public int type(){return status&0xf0;}
        public int channel(){return (status&0x0f)+1;}
    }

    private int runningStatus = 0;
    private int pendingStatus = 0, pendingD1 = -1, pendingNeed = 0;
    private boolean inSysex = false;
    private final java.util.List<Integer> sysexBuf=new ArrayList<>();
    private long lastTs13 = -1, unwrappedTs = 0;
    private double minOffset = Double.NaN;
    private float jitterEma = 0f;
    private long lastArrivalMs = -1;
    public long messageCount = 0;

    private static int dataLen(int status){
        int t = status & 0xf0;
        return (t==0xc0 || t==0xd0) ? 1 : 2;
    }

    public List<Event> feed(byte[] pkt, int len, long arrivalMs){
        List<Event> out = new ArrayList<>();
        if(pkt==null || len<2) return out;
        // 13-bit ts wraps every 8192ms: after a long idle gap it is ambiguous,
        // so rebase timestamp/jitter tracking instead of inventing an age.
        if(lastArrivalMs>0 && arrivalMs-lastArrivalMs>3500){
            lastTs13=-1; minOffset=Double.NaN; runningStatus=0; pendingStatus=0; pendingD1=-1;
        }
        lastArrivalMs=arrivalMs;
        int header = pkt[0]&0xff;
        if((header&0x80)==0) return out; // malformed
        int tsHigh = header & 0x3f;
        int i = 1;
        long curTs = unwrappedTs;
        float curJitter = jitterEma;

        if(inSysex){ // continuation packet: header then raw sysex data
            while(i<len){ int bb=pkt[i++]&0xff; sysexBuf.add(bb);
                if(bb==0xf7){ inSysex=false; emitSysex(out,curTs,curJitter); break; } }
            if(inSysex || i>=len) return out;
        }
        boolean expectTs = pendingStatus==0;
        while(i<len){
            int b = pkt[i]&0xff;
            if(expectTs){
                if((b&0x80)==0){ i++; continue; } // stray data, resync
                int ts13 = (tsHigh<<7) | (b&0x7f); i++;
                curTs = unwrap(ts13);
                curJitter = jitter(arrivalMs, curTs);
                expectTs = false;
                continue;
            }
            if(pendingStatus==0){
                if(b>=0x80){
                    i++;
                    if(b==0xf0){ inSysex=true; runningStatus=0; sysexBuf.clear(); sysexBuf.add(0xf0);
                        while(i<len){ int bb=pkt[i++]&0xff; sysexBuf.add(bb);
                            if(bb==0xf7){ inSysex=false; emitSysex(out,curTs,curJitter); break; } }
                        expectTs = !inSysex;
                        continue;
                    }
                    if(b>=0xf8){ expectTs=true; continue; } // realtime, ignore
                    if(b>=0xf1){ expectTs=true; continue; } // system common, ignore
                    pendingStatus=b; runningStatus=b; pendingD1=-1; pendingNeed=dataLen(b);
                    continue;
                } else {
                    if(runningStatus==0){ i++; expectTs=true; continue; }
                    pendingStatus=runningStatus; pendingD1=-1; pendingNeed=dataLen(runningStatus);
                    // fall through to consume b as data
                }
            }
            // consume data byte(s)
            if(b>=0x80){ // new timestamp/status before message complete: abort pending
                pendingStatus=0; pendingD1=-1; expectTs=true; continue;
            }
            i++;
            if(pendingD1<0){
                pendingD1=b;
                if(pendingNeed==1){
                    emit(out,pendingStatus,pendingD1,-1,curTs,curJitter);
                    pendingStatus=0; pendingD1=-1; expectTs=true;
                }
            } else {
                emit(out,pendingStatus,pendingD1,b,curTs,curJitter);
                pendingStatus=0; pendingD1=-1; expectTs=true;
            }
        }
        return out;
    }
    private void emitSysex(List<Event> out,long ts,float j){
        // MMC: F0 7F 7F 06 cc F7 (stock transport buttons)
        if(sysexBuf.size()==6&&sysexBuf.get(1)==0x7f&&sysexBuf.get(2)==0x7f&&sysexBuf.get(3)==0x06)
            emit(out,0xf0,sysexBuf.get(4),-1,ts,j);
        else emit(out,0xf0,-1,sysexBuf.size(),ts,j);
        sysexBuf.clear();
    }
    private void emit(List<Event> out,int st,int d1,int d2,long ts,float j){
        out.add(new Event(st,d1,d2,ts,j)); messageCount++;
    }
    private long unwrap(int ts13){
        if(lastTs13<0){ lastTs13=ts13; unwrappedTs=ts13; return unwrappedTs; }
        long delta = (ts13 - lastTs13) & 0x1fff;
        if(delta>4096) delta-=8192; // slightly out of order
        unwrappedTs += delta; lastTs13 = ts13;
        return unwrappedTs;
    }
    private float jitter(long arrivalMs, long deviceTs){
        double offset = arrivalMs - deviceTs;
        if(Double.isNaN(minOffset) || offset<minOffset) minOffset=offset;
        else minOffset += (offset-minOffset)*(offset-minOffset>40?0.05:0.0005); // rebase fast if estimate saturates
        float j = (float)Math.max(0, Math.min(40, offset-minOffset));
        jitterEma = jitterEma*0.85f + j*0.15f;
        return j;
    }
    public float jitterEmaMs(){ return jitterEma; }
    public void reset(){ runningStatus=0; pendingStatus=0; pendingD1=-1; inSysex=false;
        lastTs13=-1; minOffset=Double.NaN; jitterEma=0; }
}
