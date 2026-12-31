package com.deozin.smcpad;

import android.content.Context;
import android.media.midi.*;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.*;

/** MIDI input, two paths:
 *  - USB via Android MIDI API (auto-open; BLE-type devices skipped to avoid
 *    double input with the direct GATT path).
 *  - Bluetooth via direct BLE GATT (BleMidi): priority/MTU/PHY control,
 *    timestamps for jitter compensation, auto-reconnect.
 *  Verified SMC-PAD map: pads Note On/Off CH10 notes 36-51 (PAD BANK 52-67),
 *  encoders CC30-37 (KNOB BANK 38-45) CH1 endless, buttons LEFT/RIGHT/PLAY/
 *  STOP/RECORD CC25-29. BT/PAD BANK/KNOB BANK/SHIFT/NOTE REPEAT send NO MIDI
 *  at all: the .spc preset has records only for 5 buttons + 16 knobs + 128
 *  pads, nothing for PAD BANK. So the physical PAD BANK press is invisible;
 *  the bank only becomes known from the NEXT pad note block (52-67 = B),
 *  which syncs the screen before routing that hit. Defensive extras: a
 *  Program Change 0-3 (if some firmware sends one on bank) maps to bank
 *  A-D, and any unmapped CC/PC is announced in the status line as proof. */
public class MidiIn implements BleMidi.Listener {
    public interface Listener {
        void onPad(int pad, float vel, boolean on, float ageMs);
        void onKnobDelta(int knob, float delta01, boolean bank2, String mode);
        void onButton(int btn); // 0 LEFT 1 RIGHT 2 PLAY 3 STOP 4 RECORD
        void onAftertouch(int pad, float value01); // pad -1 = channel pressure
        void onStatus(String s);
        void onMonitor(String line);
        void onConnInfo(String info);
        void onParam(String id, float delta);      // NiFox knob params
        void onNiFoxButton(String id, int value);  // mute/solo/fxHold momentary; play/rec toggle
        void onParamAbsolute(String id, float value01); // FX preset pads (preset 2)
        void onPreset(String preset);              // Padrão / NiFox / DAW
        void onSincoReply(int cmd, byte[] payload);
        void onBankDetected(int padBank, boolean knobBank2, int note); // padBank -1 = knob only; note = raw note or -1
    }
    private final Context ctx; private final Listener listener;
    private MidiManager midi; private BleMidi ble; private MidiInputPort sincoIn;
    private final Set<Integer> openIds=new HashSet<>();
    private final Encoder[] encoders=new Encoder[19]; // CC30..48
    private String preset="Padrão";
    public String preset(){return preset;}
    public boolean isNiFox(){return preset.equals("NiFox");}
    public void setPreset(String p){ if(!p.equals(preset)){preset=p; listener.onPreset(p);} }
    private final long[] lastFxPadMs=new long[64];
    private long lastInfoMs=0; private int lastPadBank=-1; private int lastKnobBank=-1;
    private long lastUnknownMs=0;
    private void unknownProof(String what){
        long now=System.currentTimeMillis();
        if(now-lastUnknownMs>4000){ lastUnknownMs=now;
            listener.onStatus("MIDI sem mapa: "+what+" (se foi o PAD BANK fisico, manda print do Monitor)"); }
    }
    private void detectBanks(int padBank,int knobBank){ detectBanks(padBank,knobBank,-1); }
    private void detectBanks(int padBank,int knobBank,int note){
        // ALWAYS notify pad bank on every note-on: gating on lastPadBank broke
        // sync when the screen bank was changed manually between hardware hits
        // (hardware bank unchanged => no event => screen stayed wrong).
        if(padBank>=0) lastPadBank=padBank;
        boolean knobChanged=knobBank>=0&&knobBank!=lastKnobBank;
        if(knobBank>=0) lastKnobBank=knobBank;
        if(padBank>=0||knobChanged)
            listener.onBankDetected(padBank,knobBank>=0?knobBank==1:lastKnobBank==1,note);
    }
    /** Note block -> app bank. Blocks of 16 from note 4 (factory slots):
     *  4-19,20-35,36-51=A,52-67=B,68-83=C,84-99=D,100-115; extra slots wrap
     *  cyclically A-D relative to A so PAD BANK cycling all 8 slots always
     *  lands on a real bank. */
    static int bankIndexOf(int note){
        if(note<4||note>115) return -1;
        int slot=(note-4)/16; // 2=A 3=B 4=C 5=D
        return ((slot-2)%4+4)%4;
    }

    public MidiIn(Context ctx, Listener l){
        this.ctx=ctx; listener=l;
        for(int i=0;i<19;i++) encoders[i]=new Encoder();
        ble=new BleMidi(ctx,this);
    }
    public void start(){
      try{
        midi=(MidiManager)ctx.getSystemService(Context.MIDI_SERVICE);
        if(midi==null){ listener.onStatus("USB MIDI não suportado; BT continua disponível"); return; }
        midi.registerDeviceCallback(new MidiManager.DeviceCallback(){
            public void onDeviceAdded(MidiDeviceInfo info){ open(info); }
            public void onDeviceRemoved(MidiDeviceInfo info){
                openIds.remove(info.getId()); listener.onStatus("USB MIDI desconectado"); }
        }, new Handler(Looper.getMainLooper()));
        for(MidiDeviceInfo info: midi.getDevices()) open(info);
      }catch(Throwable e){
        android.util.Log.e("SMCPad","MidiIn.start",e);
        listener.onStatus("USB MIDI indisponível ("+e.getClass().getSimpleName()+"); BT/toque continuam");
      }
    }
    private void open(MidiDeviceInfo info){
        if(openIds.contains(info.getId())) return;
        if(info.getType()==MidiDeviceInfo.TYPE_BLUETOOTH) return; // GATT path owns BLE
        String name=info.getProperties().getString(MidiDeviceInfo.PROPERTY_NAME,"MIDI");
        midi.openDevice(info, device->{
            if(device==null){ listener.onStatus("Falha ao abrir "+name); return; }
            openIds.add(info.getId());
            for(MidiDeviceInfo.PortInfo p: info.getPorts()){
                listener.onMonitor("USB porta "+p.getPortNumber()+" tipo "+p.getType()+" "+p.getName());
                if(p.getType()==MidiDeviceInfo.PortInfo.TYPE_OUTPUT){
                    MidiOutputPort port=device.openOutputPort(p.getPortNumber());
                    if(port!=null) port.connect(new Receiver());
                } else if(p.getType()==MidiDeviceInfo.PortInfo.TYPE_INPUT){
                    MidiInputPort in=device.openInputPort(p.getPortNumber());
                    if(in!=null&&(sincoIn==null||String.valueOf(p.getName()).contains("Private")))
                        sincoIn=in;
                }
            }
            if(sincoIn!=null) sendSinco(Sinco.queryVersion());
            listener.onStatus("SMC conectado via USB: "+name);
            listener.onConnInfo("USB MIDI · "+name);
        }, new Handler(Looper.getMainLooper()));
    }
    public void scanBluetooth(){
        try{ ble.connectOrScan(); }
        catch(Throwable e){ android.util.Log.e("SMCPad","scanBluetooth",e);
            listener.onStatus("Bluetooth indisponível: "+e.getMessage()); }
    }
    public boolean sincoReady(){ return sincoIn!=null; }
    public void sendSinco(byte[] sysex){
        if(sincoIn==null)return;
        try{ sincoIn.send(sysex,0,sysex.length); }catch(Exception ignored){}
    }
    /** Read-only preset backup: flash read 3539B at 0x77000+(n-1)*3539. */
    public void backupPreset(int n){
        sendSinco(Sinco.flashRead(Sinco.PRESET_BASE+(n-1)*Sinco.PRESET_SIZE,Sinco.PRESET_SIZE));
    }
    public boolean bleConnected(){ return ble.isConnected(); }
    /** Luz dos pads do SMC via Bluetooth (canal AE40, nao e MIDI). */
    public void setLed(int rgb,boolean enabled){ ble.setLed(rgb,enabled); }
    public void flashLedPad(int bank,int pad){ ble.flashLedPad(bank,pad); }
    public String ledState(){ return ble.ledState(); }
    public float bleJitterMs(){ return ble.jitterMs(); }
    public void close(){ ble.close(); }

    // ---- BLE GATT events ----
    public void onBleEvent(BleMidiParser.Event e){
        handle(e.status,e.d1,e.d2,e.jitterMs,"BLE");
        long now=System.currentTimeMillis();
        if(now-lastInfoMs>1000){ lastInfoMs=now; listener.onConnInfo(ble.info()); }
    }
    public void onBleStatus(String s){ listener.onStatus(s); }
    public void onBleInfo(String info){ listener.onConnInfo(info); }
    public void onBleDiag(String line){ listener.onMonitor(line); }
    /** GATT path could not complete: Android MIDI API BLE transport.
     *  openBluetoothDevice handles bonding/notifications internally. */
    public void onBleFallback(android.bluetooth.BluetoothDevice dev){
        listener.onMonitor("Fallback: abrindo "+dev.getAddress()+" via Android MIDI API…");
        if(midi==null||android.os.Build.VERSION.SDK_INT<28){
            listener.onStatus("Bluetooth MIDI indisponível neste aparelho");
            return;
        }
        try{
            midi.openBluetoothDevice(dev, device->{
                if(device==null){ listener.onStatus("Fallback BLE falhou — aperta BT pra tentar de novo");
                    return; }
                MidiDeviceInfo info=device.getInfo();
                openIds.add(info.getId());
                int ports=0;
                for(MidiDeviceInfo.PortInfo p: info.getPorts()){
                    listener.onMonitor("BLE-MIDI porta "+p.getPortNumber()+" tipo "+p.getType());
                    if(p.getType()==MidiDeviceInfo.PortInfo.TYPE_OUTPUT){
                        MidiOutputPort port=device.openOutputPort(p.getPortNumber());
                        if(port!=null){ port.connect(new Receiver()); ports++; }
                    }
                }
                listener.onStatus(ports>0?"SMC pronto via Bluetooth (MIDI do Android) 🎛️"
                    :"BLE conectado mas sem porta de saída MIDI");
                listener.onConnInfo("BLE via Android MIDI API · portas "+ports);
            }, new Handler(Looper.getMainLooper()));
        }catch(Throwable e){
            android.util.Log.e("SMCPad","onBleFallback",e);
            listener.onStatus("Fallback BLE falhou: "+e.getMessage());
        }
    }

    // ---- USB events (Android MIDI API, raw bytes + ns timestamp) ----
    class Receiver extends MidiReceiver {
        private int running=0;
        public void onSend(byte[] data,int offset,int count,long ts) throws IOException {
            float ageMs=ts>0?Math.max(0,Math.min(80,(System.nanoTime()-ts)/1000000f)):0;
            int i=offset,end=offset+count;
            while(i<end){
                int st=data[i]&0xff;
                if(st<0x80){
                    if(running==0){ i++; continue; }
                    int need=(running&0xf0)==0xc0||(running&0xf0)==0xd0?1:2;
                    if(i+need>end) break;
                    handle(running,data[i]&0x7f,need==2?data[i+1]&0x7f:-1,ageMs,"USB");
                    i+=need; continue;
                }
                i++;
                if(st==0xf0){
                    int start=i-1;
                    while(i<end&&(data[i]&0xff)!=0xf7)i++;
                    if(i<end)i++;
                    running=0;
                    handleSysex(data,start,i-start);
                    continue;
                }
                if(st>=0xf8) continue;
                if(st>=0xf1){ running=0; continue; }
                running=st;
                int need=(st&0xf0)==0xc0||(st&0xf0)==0xd0?1:2;
                if(i+need>end) break;
                handle(st,data[i]&0x7f,need==2?data[i+1]&0x7f:-1,ageMs,"USB");
                i+=need;
            }
        }
    }

    private void handleSysex(byte[] data,int off,int len){
        if(len==6&&(data[off+1]&0xff)==0x7f&&(data[off+3]&0xff)==0x06){
            handle(0xf0,data[off+4]&0xff,-1,0,"USB"); return;
        }
        Sinco.Reply r=Sinco.parse(Sinco.unpack7(data,off,len));
        if(r!=null){
            listener.onMonitor("SINCO reply cmd 0x"+Integer.toHexString(r.cmd)
                +" "+r.payload.length+"B chk="+(r.chkOk?"ok":"?"));
            listener.onSincoReply(r.cmd,r.payload);
        } else listener.onMonitor("USB SysEx "+len+" bytes");
    }
    private static final String[] NIFOX_CC={
        "eqLowGain","eqHighGain","eqLowFreq","eqHighFreq","sampleStart","sampleLength","vol","pitch",
        "mixerVol2","mixerVol3","mixerVol0","mixerVol1",
        "stutter","cutter","crush","talkbox","filter","ring","comb"}; // CC30..48
    private static final String[] NIFOX_BTN={"mute","solo","play","fxHold","rec"}; // CC25..29

    /** Fixed values from 2-nifox-fx-control.spc pad bank (CC -> press values). */
    private static boolean isFxPadValue(int cc,int v){
        switch(cc){
            case 42: return v==31||v==47||v==62||v==80;
            case 43: return v==35||v==55||v==75;
            case 45: return v==20||v==60||v==87;
            case 46: return v==30;
            case 47: return v==80;
            default: return false; // 44 crush pad sends 127, ambiguous with knob max
        }
    }
    private void handle(int status,int d1,int d2,float ageMs,String src){
        int type=status&0xf0, ch=(status&0x0f)+1;
        if(status==0xf0){ // MMC transport (stock Performance buttons)
            String[] mmc={"","STOP","PLAY","PLAY(def)","FF","REW"};
            if(d1>=1&&d1<=5){
                listener.onMonitor(src+" MMC "+mmc[d1]);
                listener.onButton(d1==1?3:d1==2||d1==3?2:d1==4?1:0);
            } else listener.onMonitor(src+" SysEx "+d2+" bytes");
            return;
        }
        switch(type){
            case 0x90: case 0x80: {
                boolean on=type==0x90&&d2>0;
                if(on&&(d1==93||d1==94||d1==95)){ // Mackie transport notes (DAW preset)
                    detectDaw("nota "+d1);
                    listener.onMonitor(src+" CH"+ch+" DAW transporte nota "+d1);
                    listener.onButton(d1==94?2:d1==93?3:4);
                    break;
                }
                if(on&&(d1==46||d1==47)&&ch==1){ // Mackie bank left/right
                    detectDaw("nota "+d1);
                    listener.onMonitor(src+" CH1 DAW banco "+(d1==46?"◀":"▶"));
                    listener.onButton(d1==46?0:1);
                    break;
                }
                if(d1>=111&&d1<=127&&(ch==1||d1==127)&&!(ch==10&&d1<=115)){ // NiFox mixer/seq CH1; CH10 111-115 = factory pad slot 100-115
                    detectNiFox("nota "+d1);
                    String id=null;
                    if(d1<=114) id="mixerSolo"+(d1-111);
                    else if(d1<=118) id="mixerMute"+(d1-115);
                    else if(d1==119)id="seq4"; else if(d1==120)id="seq5";
                    else if(d1==121)id="seq6"; else if(d1==122)id="seq7";
                    else if(d1==124)id="seq0"; else if(d1==125)id="seq1";
                    else if(d1==126)id="seq2"; else if(d1==127)id="seq3";
                    listener.onMonitor(src+" CH"+ch+" NiFox "+(id!=null?id:"nota "+d1)+" vel "+d2);
                    if(on&&id!=null) listener.onNiFoxButton(id,d2);
                    break;
                }
                int pad=padOf(d1);
                listener.onMonitor(src+" CH"+ch+" "+(on?"NoteOn":"NoteOff")+" nota "+d1
                    +" vel "+d2+(pad>=0?" → PAD"+(pad+1)+" banco "+bankOf(d1):" (sem mapa)"));
                if(pad>=0){ int pb=bankIndexOf(d1);
                    // Sync bank BEFORE routing the hit, on note-on only
                    // (note-off/aftertouch must not yank the screen bank).
                    if(on&&pb>=0) detectBanks(pb,-1,d1);
                    listener.onPad(pad,d2/127f,on,ageMs); }
                break; }
            case 0xa0: {
                int pad=padOf(d1);
                listener.onMonitor(src+" CH"+ch+" Pressão PAD"+(pad+1)+" "+d2);
                listener.onAftertouch(pad,d2/127f);
                break; }
            case 0xd0:
                listener.onMonitor(src+" CH"+ch+" Pressão canal "+d1);
                listener.onAftertouch(-1,d1/127f);
                break;
            case 0xb0: {
                // v2.36: a pagina de CC E o modo dos knobs (A=CC30-37 FX do
                // pad, B=CC38-45 trilha) — mas so no preset Padrao. No NiFox
                // CC38-48 sao params do preset, nao "modo trilha": detectar
                // bank ali faria a tela mentir o modo. DAW idem (canais).
                // DAW preset: knobs bank1 relative CW on channels 1-8, CC30-37
                if(d1>=30&&d1<=37&&ch>=2&&ch<=8){
                    detectDaw("knob CH"+ch);
                    float delta=encoders[d1-30].process(d2);
                    listener.onMonitor(src+" CH"+ch+" DAW knob "+ch+" CC"+d1+"="+d2+" Δ"
                        +String.format(Locale.US,"%+.3f",delta));
                    if(delta!=0) listener.onKnobDelta(ch-1,delta,false,"relativo CW");
                    break;
                }
                if(d1>=46&&d1<=48) detectNiFox("CC"+d1);
                // NiFox preset 2: FX pads send fixed CC42-47 values (release 0/64)
                if(isNiFox()&&d1>=42&&d1<=47&&isFxPadValue(d1,d2)){
                    lastFxPadMs[d1]=System.currentTimeMillis();
                    listener.onMonitor(src+" CH"+ch+" NiFox pad FX "+NIFOX_CC[d1-30]+"="+d2);
                    listener.onParamAbsolute(NIFOX_CC[d1-30],d2/127f);
                    break;
                }
                if(isNiFox()&&d1>=42&&d1<=47&&(d2==0||d2==64)
                        &&System.currentTimeMillis()-lastFxPadMs[d1]<3000){
                    listener.onMonitor(src+" CH"+ch+" NiFox pad FX release CC"+d1+"="+d2+" (ignorado)");
                    break;
                }
                if(isNiFox() && d1>=30&&d1<=48){
                    float delta=encoders[d1-30].process(d2);
                    listener.onMonitor(src+" CH"+ch+" NiFox "+NIFOX_CC[d1-30]+" CC"+d1+"="+d2
                        +" ["+encoders[d1-30].modeName()+"] Δ"+String.format(Locale.US,"%+.3f",delta));
                    if(delta!=0) listener.onParam(NIFOX_CC[d1-30],delta);
                } else if(isNiFox() && d1>=25&&d1<=29){
                    listener.onMonitor(src+" CH"+ch+" NiFox botão "+NIFOX_BTN[d1-25]+" CC"+d1+"="+d2);
                    listener.onNiFoxButton(NIFOX_BTN[d1-25],d2); // momentary/toggle semantics in activity
                } else if(d1>=30&&d1<=45){
                    int idx=d1-30; boolean bank2=idx>=8; int knob=idx%8;
                    detectBanks(-1,bank2?1:0); // pagina de CC = modo FX/Trilha
                    float delta=encoders[idx].process(d2);
                    listener.onMonitor(src+" CH"+ch+" Knob "+(knob+1)+(bank2?" (KNOB BANK 2)":"")
                        +" CC"+d1+"="+d2+" ["+encoders[idx].modeName()+"] Δ"
                        +String.format(Locale.US,"%+.3f",delta));
                    if(delta!=0) listener.onKnobDelta(knob,delta,bank2,encoders[idx].modeName());
                } else if(d1>=25&&d1<=29){
                    String[] names={"LEFT","RIGHT","PLAY","STOP","RECORD"};
                    listener.onMonitor(src+" CH"+ch+" Botão "+names[d1-25]+" CC"+d1+"="+d2);
                    if(d2>0) listener.onButton(d1-25);
                } else {
                    listener.onMonitor(src+" CH"+ch+" CC"+d1+"="+d2+" (sem mapa)");
                    unknownProof("CC"+d1+"="+d2+" CH"+ch);
                }
                break; }
            case 0xc0: { // Program Change: nenhum preset conhecido manda; se o
                // firmware mandar no PAD BANK, 0-3 vira banco A-D na hora
                listener.onMonitor(src+" CH"+ch+" ProgramChange "+d1);
                if(d1>=0&&d1<=3) detectBanks(d1,-1,-1);
                else unknownProof("ProgramChange "+d1+" CH"+ch);
                break; }
            default:
                listener.onMonitor(src+" CH"+ch+" status "+Integer.toHexString(status)+" "+d1+" "+d2);
        }
    }
    /** TOP row first (NiFox JSON / hardware): note 36=top-left, 39=top-right,
     *  40-43 2nd row, 44-47 3rd, 48-51 bottom. App pad index is MPC:
     *  PAD1=bottom-left .. PAD13=top-left, so flip rows. Bank2 52-67 same. */
    /** Pad banks are 16-note blocks from note 4: 4-19,20-35,36-51(A),52-67(B),
     *  68-83(C),84-99(D),100-115 (factory slots in .spc). DAW preset pads are
     *  notes 0-31 in row blocks. All top row first. */
    static boolean flipV=false, flipH=false; // user toggles, persisted by activity
    static int padOf(int note){
        int idx;
        if(note>=4&&note<=115) idx=(note-4)%16;
        else if(note>=0&&note<=31) idx=note%16;
        else return -1;
        // Ground truth from user's hardware (2026-12-25): note 36 = PAD1
        // bottom-left, rows ascend (36-39 bottom .. 48-51 top). The NiFox
        // JSON pad numbers are Koala's top-left numbering, not physical.
        int row=idx/4, col=idx%4;
        if(flipV) row=3-row;
        if(flipH) col=3-col;
        return row*4+col;
    }
    static String bankOf(int note){
        if(note>=36&&note<=51)return "A"; if(note>=52&&note<=67)return "B";
        if(note>=68&&note<=83)return "C"; if(note>=84&&note<=99)return "D";
        if(note>=4&&note<=115)return "ABCD".charAt(bankIndexOf(note))+" (slot"+((note-4)/16)+")";
        return "DAW";
    }
    private void detectNiFox(String why){
        if(!isNiFox()){ setPreset("NiFox");
            listener.onMonitor("Preset NiFox detectado ("+why+")"); }
    }
    private void detectDaw(String why){
        if(!preset.equals("DAW")){ setPreset("DAW");
            listener.onMonitor("Preset DAW detectado ("+why+")"); }
    }
}
