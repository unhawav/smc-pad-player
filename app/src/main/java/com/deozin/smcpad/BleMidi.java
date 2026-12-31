package com.deozin.smcpad;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import java.lang.reflect.Method;
import java.util.*;

/** Direct BLE GATT MIDI for the M-Vave SMC-PAD.
 *
 *  ROOT CAUSE of v2.1 "connected but dead": the stock JieLi firmware's MIDI
 *  characteristic is 7772E5DB-3868-4112-A1A9-F2669D106BF3 — NOT the BLE-MIDI
 *  spec UUID ...F2669DAE1063 (open-smc-pad docs/bluetooth.md + BLEMIDI.h,
 *  read from the stock image). Service was found, characteristic was not,
 *  notifications never enabled, link stayed up (steady BT light), msgs=0.
 *  We now accept both UUIDs and fall back to any notify/indicate
 *  characteristic inside the MIDI service.
 *
 *  Robust sequencing: scan -> connect -> discover -> enable notifications
 *  (wait onDescriptorWrite) -> READY -> only then MTU/PHY/priority tuning,
 *  so tuning never races discovery. Timeouts, GATT cache refresh + retry,
 *  bonding on auth errors, generation counter against stale callbacks, and
 *  fallback to the Android MIDI API BLE path if GATT cannot complete. */
public class BleMidi {
    public static final UUID SERVICE = UUID.fromString("03B80E5A-EDE8-4B33-A751-6CE34EC4C700");
    public static final UUID CHAR_SMC  = UUID.fromString("7772E5DB-3868-4112-A1A9-F2669D106BF3"); // stock SMC
    public static final UUID CHAR_SPEC = UUID.fromString("7772E5DB-3868-4112-A1A9-F2669DAE1063"); // BLE-MIDI spec
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    // Canal de configuracao do SMC (luz dos pads): servico AE40,
    // AE41 escreve, AE42 notifica. NAO e MIDI: nota/CC nao acende pad
    // nenhum (provado por varredura completa). Protocolo documentado
    // publicamente (spectalive/smc-pad, Apache-2.0; pocketpads):
    // pacote [00 59 cmd len24-le dados checksum=(~soma)&FF]; o pad so
    // aceita escrita de cor depois de ler a configuracao inteira uma
    // vez (sessao), e um poll de 0,5s mantem a sessao. Cor vai pra
    // memoria de TRABALHO: nunca mandamos o comando de salvar, entao
    // ao desligar o SMC as cores salvas dele voltam. Se a leitura nao
    // bater com o formato conhecido, nao escrevemos nada.
    static final UUID LED_SERVICE=UUID.fromString("0000ae40-0000-1000-8000-00805f9b34fb");
    static final UUID LED_WRITE=UUID.fromString("0000ae41-0000-1000-8000-00805f9b34fb");
    static final UUID LED_NOTIFY=UUID.fromString("0000ae42-0000-1000-8000-00805f9b34fb");
    static byte[] ledPacket(int cmd,byte[] data){
        byte[] out=new byte[6+data.length+1];
        out[0]=0; out[1]=0x59; out[2]=(byte)cmd;
        out[3]=(byte)data.length; out[4]=(byte)(data.length>>8); out[5]=(byte)(data.length>>16);
        System.arraycopy(data,0,out,6,data.length);
        int sum=0; for(byte b:data) sum+=b&0xff;
        out[out.length-1]=(byte)(~sum&0xff);
        return out;
    }
    static byte[] ledReadPacket(int region,int addr,int n){
        byte[] d=new byte[8]; d[0]=(byte)region;
        d[1]=(byte)addr; d[2]=(byte)(addr>>8); d[3]=(byte)(addr>>16); d[4]=(byte)(addr>>24);
        d[5]=(byte)n; d[6]=(byte)(n>>8); d[7]=(byte)(n>>16);
        return ledPacket(0x23,d);
    }
    static byte[] ledColourPacket(int addr,int rgb){
        byte[] d=new byte[11]; d[0]=5;
        d[1]=(byte)addr; d[2]=(byte)(addr>>8); d[3]=(byte)(addr>>16); d[4]=(byte)(addr>>24);
        d[5]=3; d[6]=0; d[7]=0;
        d[8]=(byte)(rgb>>16); d[9]=(byte)(rgb>>8); d[10]=(byte)rgb;
        return ledPacket(0x22,d);
    }
    static int ledPadAddr(int k){ return 0x418+k*26; } // k=0..31 (banco1+2)

    public interface Listener {
        void onBleEvent(BleMidiParser.Event e);
        void onBleStatus(String s);
        void onBleInfo(String info);
        void onBleDiag(String line);          // Monitor MIDI diagnostics
        void onBleFallback(BluetoothDevice dev); // GATT failed: use Android MIDI API
    }
    private final Context ctx; private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final BleMidiParser parser = new BleMidiParser();
    private BluetoothAdapter adapter; private BluetoothLeScanner scanner;
    private BluetoothGatt gatt; private BluetoothDevice device;
    private BluetoothGattCharacteristic midiChar;
    private BluetoothGattCharacteristic ledWriteChar, ledNotifyChar;
    private volatile boolean ledEnabled=true; private volatile int ledRgb=0x7FC7E8;
    private boolean ledReady=false; private int ledStage=0; // 0 idle 1 nome 2 estado 3 lendo 4 pronto -1 falhou
    private int ledGen=-1, ledReadOffset=0;
    private final java.io.ByteArrayOutputStream ledRx=new java.io.ByteArrayOutputStream();
    private byte[] ledSettings=null;
    private final int[] ledOriginal=new int[32];
    private final boolean[] ledLit=new boolean[32];
    private final long[] ledOffAt=new long[32];
    private final ArrayDeque<byte[]> ledQueue=new ArrayDeque<>();
    private boolean ledWriting=false; private int ledWriteSeq=0;
    private Runnable ledPoll=null, ledOffCheck=null;
    public String ledState(){
        if(!ledEnabled) return "desligada";
        if(ledReady) return "pronta (repouso apagado)";
        if(ledStage>0&&ledStage<4) return "abrindo sessão…";
        if(ledStage<0) return "não abriu neste aparelho (MIDI segue normal)";
        return ready?"aguardando":"sem Bluetooth";
    }
    public void setLed(int rgb,boolean enabled){
        ledRgb=rgb; boolean was=ledEnabled; ledEnabled=enabled;
        ui.post(()->{
            if(!enabled){ if(ledReady) ledPaintAll(-1); } // restaura originais
            else if(ledReady) ledPaintAll(0);            // repouso apagado
            else if(!was&&ready) startLedSession(generation);
        });
    }
    /** Acende o pad fisico na cor escolhida por ~180ms e volta a apagar. */
    public void flashLedPad(int bank,int pad){
        if(!ledEnabled||pad<0||pad>15) return;
        final int k=(bank&1)*16+pad;
        ui.post(()->{
            if(!ledReady) return;
            if(!ledLit[k]){ ledLit[k]=true; ledSend(ledColourPacket(ledPadAddr(k),ledRgb)); }
            ledOffAt[k]=System.currentTimeMillis()+180;
            if(ledOffCheck==null){
                ledOffCheck=()->{
                    ledOffCheck=null; long now=System.currentTimeMillis(); long next=Long.MAX_VALUE;
                    for(int i=0;i<32;i++) if(ledLit[i]){
                        if(now>=ledOffAt[i]){ ledLit[i]=false;
                            ledSend(ledColourPacket(ledPadAddr(i),0)); }
                        else next=Math.min(next,ledOffAt[i]);
                    }
                    if(next!=Long.MAX_VALUE){
                        final long wait=Math.max(10,next-now);
                        ledOffCheck=this::runLedOffCheck;
                        ui.postDelayed(ledOffCheck,wait);
                    }
                };
                ui.postDelayed(ledOffCheck,190);
            }
        });
    }
    private void runLedOffCheck(){
        ledOffCheck=null; long now=System.currentTimeMillis(); long next=Long.MAX_VALUE;
        for(int i=0;i<32;i++) if(ledLit[i]){
            if(now>=ledOffAt[i]){ ledLit[i]=false; ledSend(ledColourPacket(ledPadAddr(i),0)); }
            else next=Math.min(next,ledOffAt[i]);
        }
        if(next!=Long.MAX_VALUE){ ledOffCheck=this::runLedOffCheck;
            ui.postDelayed(ledOffCheck,Math.max(10,next-now)); }
    }
    private void ledPaintAll(int rgb){ // rgb<0 = cores originais salvas
        for(int k=0;k<32;k++){ ledLit[k]=false;
            ledSend(ledColourPacket(ledPadAddr(k),rgb<0?ledOriginal[k]:rgb)); }
    }
    private void ledSend(byte[] packet){
        if(ledWriteChar==null||gatt==null) return;
        if(ledQueue.size()>80) ledQueue.poll(); // nunca acumula a ponto de travar
        ledQueue.add(packet); ledPump();
    }
    private void ledPump(){
        if(ledWriting||ledQueue.isEmpty()||gatt==null||ledWriteChar==null) return;
        byte[] packet=ledQueue.poll(); ledWriting=true;
        boolean ok=false;
        try{
            if(Build.VERSION.SDK_INT>=33)
                ok=gatt.writeCharacteristic(ledWriteChar,packet,
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                    ==BluetoothStatusCodes.SUCCESS;
            else{
                ledWriteChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                ledWriteChar.setValue(packet);
                ok=gatt.writeCharacteristic(ledWriteChar);
            }
        }catch(SecurityException ignored){}
        if(!ok){ ledWriting=false; ui.postDelayed(this::ledPump,60); return; }
        // callback pode nao vir em writeWithoutResponse: watchdog avanca a fila
        final int seq=++ledWriteSeq;
        ui.postDelayed(()->{ if(seq==ledWriteSeq&&ledWriting){
            ledWriting=false; ledPump(); } },250);
    }
    private void ledFail(String why){
        if(ledStage<0) return;
        ledStage=-1; ledReady=false;
        diag("LED: "+why+" — luz desligada nesta conexao, MIDI intacto");
        listener.onBleInfo(info());
    }
    private void startLedSession(int gen){
        if(!ledEnabled||ledStage!=0||!ready||gatt==null) return;
        if(ledWriteChar==null||ledNotifyChar==null){
            ledFail("servico AE40 nao apareceu"); return;
        }
        ledGen=gen; ledStage=1; ledRx.reset(); ledSettings=null; ledReadOffset=0;
        diag("LED: abrindo sessao (AE40)…");
        boolean local=false;
        try{ local=gatt.setCharacteristicNotification(ledNotifyChar,true); }
        catch(SecurityException ignored){}
        BluetoothGattDescriptor cccd=ledNotifyChar.getDescriptor(CCCD);
        if(cccd==null){ ledSendName(gen); return; }
        boolean wrote=false;
        try{
            if(Build.VERSION.SDK_INT>=33)
                wrote=gatt.writeDescriptor(cccd,
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    ==BluetoothStatusCodes.SUCCESS;
            else{ cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                wrote=gatt.writeDescriptor(cccd); }
        }catch(SecurityException ignored){}
        diag("LED: notify AE42 local="+local+" CCCD iniciou="+wrote);
        if(!wrote) ui.postDelayed(()->{ if(gen==generation&&ledStage==1) ledSendName(gen); },600);
        ui.postDelayed(()->{ if(gen==generation&&ledStage>0&&ledStage<4)
            ledFail("timeout abrindo sessao"); },20000);
    }
    private void ledSendName(int gen){
        if(gen!=generation||ledStage!=1) return;
        ledSend(ledPacket(0x11,new byte[0]));
    }
    private void ledOnPacket(byte[] pkt){
        int cmd=pkt[2]&0xff;
        int len=(pkt[3]&0xff)|((pkt[4]&0xff)<<8)|((pkt[5]&0xff)<<16);
        if(ledStage==1){ // resposta do nome/versao
            ledStage=2; ledSend(ledReadPacket(4,0,12)); return;
        }
        if(ledStage==2){
            if(cmd!=0x23){ ledFail("resposta inesperada no estado"); return; }
            ledStage=3; ledSettings=new byte[28312]; ledReadOffset=0;
            ledSend(ledReadPacket(5,0,Math.min(1009,28312)));
            return;
        }
        if(ledStage==3){
            if(cmd!=0x23||len<8){ ledFail("leitura da configuracao quebrou"); return; }
            int count=(pkt[11]&0xff)|((pkt[12]&0xff)<<8)|((pkt[13]&0xff)<<16);
            int avail=Math.min(count,len-8);
            if(ledReadOffset+avail>ledSettings.length){ ledFail("configuracao maior que o esperado"); return; }
            System.arraycopy(pkt,14,ledSettings,ledReadOffset,avail);
            ledReadOffset+=avail;
            if(ledReadOffset>=ledSettings.length){ ledFinishSession(); return; }
            ledSend(ledReadPacket(5,ledReadOffset,
                Math.min(1009,ledSettings.length-ledReadOffset)));
            return;
        }
        // stage 4: respostas do poll, ignora
    }
    private void ledFinishSession(){
        // valida o formato conhecido ANTES de escrever qualquer cor
        for(int k=0;k<32;k++){
            int i=0x414+k*26;
            if((ledSettings[i]&0xff)!=9||(ledSettings[i+3]&0xff)!=0x7f
                    ||(ledSettings[i+7]&0xff)!=0xff){
                ledFail("configuracao fora do formato conhecido (outro firmware?)");
                return;
            }
            ledOriginal[k]=((ledSettings[i+4]&0xff)<<16)
                |((ledSettings[i+5]&0xff)<<8)|(ledSettings[i+6]&0xff);
        }
        ledStage=4; ledReady=true; ledSettings=null;
        diag("LED: sessao pronta — repouso apagado, acende ao tocar");
        listener.onBleInfo(info());
        if(ledEnabled) ledPaintAll(0);
        if(ledPoll!=null) ui.removeCallbacks(ledPoll);
        ledPoll=new Runnable(){ public void run(){
            if(ledStage!=4) return;
            ledSend(ledReadPacket(4,0,12)); // mantem a sessao viva
            ui.postDelayed(this,500);
        }};
        ui.postDelayed(ledPoll,500);
    }
    private void ledOnNotify(byte[] value){
        if(value==null) return;
        try{ ledRx.write(value); }catch(Exception ignored){}
        while(true){
            byte[] buf=ledRx.toByteArray();
            if(buf.length<6) return;
            if(buf[0]!=0||buf[1]!=0x59){ ledRx.reset(); return; } // fora de sincronia
            int len=(buf[3]&0xff)|((buf[4]&0xff)<<8)|((buf[5]&0xff)<<16);
            int total=6+len+1;
            if(buf.length<total) return;
            byte[] pkt=Arrays.copyOf(buf,total);
            ledRx.reset();
            if(buf.length>total) try{ ledRx.write(buf,total,buf.length-total); }
                catch(Exception ignored){}
            ledOnPacket(pkt);
        }
    }
    private boolean scanning=false, ready=false, linkUp=false, wantConnected=false;
    private int mtu=23, phyTx=1, phyRx=1, reconnectDelay=2000, generation=0, discoverTries=0;
    private String deviceName="", state="desconectado";
    private ScanCallback scanCb; private BroadcastReceiver bondReceiver;
    private long rawPackets=0;

    public BleMidi(Context ctx, Listener l){ this.ctx=ctx; listener=l; }
    public boolean isConnected(){ return ready; }
    public float jitterMs(){ return parser.jitterEmaMs(); }
    public String info(){
        // Curto pra caber numa linha na tela principal (MTU/PHY/pacotes
        // ficam no diag do Monitor MIDI).
        return "BLE "+state+(deviceName.isEmpty()?"":" "+deviceName)
            +" · msgs "+parser.messageCount
            +" · jitter ~"+String.format(Locale.US,"%.0f",parser.jitterEmaMs())+"ms";
    }
    private static String phyName(int p){ return p==2?"2M":p==3?"Coded":"1M"; }
    private void setState(String s,String status){
        state=s; if(status!=null) listener.onBleStatus(status); listener.onBleInfo(info());
    }
    private void diag(String s){ listener.onBleDiag("BLE "+s); }

    public boolean hasPermission(){
        if(Build.VERSION.SDK_INT<31) return true;
        return ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN)
                ==android.content.pm.PackageManager.PERMISSION_GRANTED
            && ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                ==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    /** Plug-and-play entry: auto on launch and from BT button. */
    public void connectOrScan(){
        if(!hasPermission()){
            setState("sem permissão","Permite Bluetooth nas permissões do app");
            return;
        }
        BluetoothManager bm=(BluetoothManager)ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter=bm!=null?bm.getAdapter():null;
        boolean enabled=false;
        try{ enabled=adapter!=null&&adapter.isEnabled(); }catch(SecurityException ignored){}
        if(!enabled){ setState("BT desligado","Liga o Bluetooth do celular primeiro"); return; }
        wantConnected=true;
        if(ready){ setState("pronto","SMC já conectado e pronto ("+deviceName+")"); return; }
        if(linkUp||scanning) return; // already working on it; don't steal the connection
        SharedPreferences sp=ctx.getSharedPreferences("ble",Context.MODE_PRIVATE);
        String addr=sp.getString("addr",null);
        if(addr!=null){
            try{
                BluetoothDevice dev=adapter.getRemoteDevice(addr);
                setState("conectando","Conectando no SMC salvo…");
                connect(dev,false);
                final int gen=generation;
                ui.postDelayed(()->{ if(gen==generation&&!ready&&wantConnected){
                    diag("SMC salvo não respondeu em 10s, procurando de novo");
                    teardown(); scan(); } },10000);
                return;
            }catch(Exception ignored){}
        }
        scan();
    }
    private void scan(){
        if(scanning||ready||adapter==null) return;
        scanner=adapter.getBluetoothLeScanner();
        if(scanner==null){ setState("indisponível","BLE não disponível neste aparelho"); return; }
        scanning=true;
        setState("procurando","Procurando SMC no Bluetooth… (liga o BT dele, luz piscando)");
        // Service UUID is in the advertisement; name is in scan response.
        // OR filters: either match is enough; we re-check name/service below.
        List<ScanFilter> filters=new ArrayList<>();
        filters.add(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SERVICE)).build());
        filters.add(new ScanFilter.Builder().setDeviceName("SMC-PAD").build());
        ScanSettings settings=new ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES).build();
        scanCb=new ScanCallback(){
            public void onScanResult(int type, ScanResult result){
                BluetoothDevice dev=result.getDevice();
                String name=null; boolean hasSvc=false;
                try{ name=dev.getName(); }catch(SecurityException ignored){}
                if(result.getScanRecord()!=null){
                    if(name==null) name=result.getScanRecord().getDeviceName();
                    List<ParcelUuid> uuids=result.getScanRecord().getServiceUuids();
                    if(uuids!=null) for(ParcelUuid u:uuids) if(SERVICE.equals(u.getUuid())) hasSvc=true;
                }
                boolean nameOk=name!=null&&name.toUpperCase(Locale.US).contains("SMC");
                diag("scan: "+name+" "+dev.getAddress()+" rssi "+result.getRssi()
                    +" serviçoMIDI="+(hasSvc?"sim":"não"));
                if(!hasSvc&&!nameOk) return; // wrong device, keep scanning
                stopScan();
                setState("conectando","Achou "+(name!=null?name:"SMC")+", conectando…");
                connect(dev,false);
            }
            public void onScanFailed(int err){
                scanning=false;
                setState("erro","Scan BT falhou ("+err+")"
                    +(err==2?" — liga a localização do celular":""));
            }
        };
        try{ scanner.startScan(filters,settings,scanCb); }
        catch(SecurityException e){ scanning=false; setState("sem permissão","Sem permissão Bluetooth"); return; }
        ui.postDelayed(()->{ if(scanning){ stopScan();
            setState("não achou","Não achei o SMC. Segura o BT dele até piscar e aperta BT aqui."); } },25000);
    }
    private void stopScan(){
        if(scanning&&scanner!=null&&scanCb!=null){
            try{ scanner.stopScan(scanCb); }catch(Exception ignored){}
        }
        scanning=false;
    }
    private void teardown(){
        generation++; ready=false; linkUp=false; midiChar=null;
        ledReady=false; ledStage=0; ledWriteChar=null; ledNotifyChar=null;
        ledQueue.clear(); ledWriting=false; ledRx.reset();
        if(ledPoll!=null){ ui.removeCallbacks(ledPoll); ledPoll=null; }
        Arrays.fill(ledLit,false);
        if(gatt!=null){ try{gatt.disconnect();}catch(Exception ignored){}
            try{gatt.close();}catch(Exception ignored){} gatt=null; }
    }
    private void connect(BluetoothDevice dev, boolean auto){
        teardown();
        final int gen=generation;
        device=dev; discoverTries=0;
        try{ deviceName=dev.getName()!=null?dev.getName():"SMC"; }
        catch(SecurityException ignored){ deviceName="SMC"; }
        parser.reset();
        diag("connectGatt "+deviceName+" "+dev.getAddress()+" bond="+dev.getBondState());
        try{
            // 1M PHY first for max compatibility; upgrade to 2M after READY.
            gatt=dev.connectGatt(ctx,auto,new GattCb(gen),BluetoothDevice.TRANSPORT_LE);
        }catch(SecurityException e){ setState("sem permissão","Sem permissão Bluetooth"); return; }
        // Watchdog: link up but never ready = the v2.1 failure mode.
        ui.postDelayed(()->{
            if(gen==generation&&wantConnected&&!ready){
                diag("timeout: link="+(linkUp?"up":"down")+" estado="+state+" — tentando fallback");
                BluetoothDevice d=device; teardown();
                if(d!=null) listener.onBleFallback(d);
                else scan();
            }
        },15000);
    }
    private void discover(BluetoothGatt g,int gen){
        discoverTries++;
        setState("negociando","Conectado, descobrindo serviços MIDI…");
        boolean started=false;
        try{ started=g.discoverServices(); }catch(SecurityException ignored){}
        diag("discoverServices tentativa "+discoverTries+" iniciou="+started);
        if(!started) ui.postDelayed(()->{ if(gen==generation&&linkUp&&!ready) discover(g,gen); },800);
    }
    private void refreshCache(BluetoothGatt g){
        try{
            Method m=g.getClass().getMethod("refresh");
            Object r=m.invoke(g); diag("cache GATT refresh="+r);
        }catch(Exception e){ diag("refresh indisponível: "+e.getClass().getSimpleName()); }
    }
    private void enableNotifications(BluetoothGatt g,BluetoothGattCharacteristic ch,int gen){
        midiChar=ch;
        boolean local=false;
        try{ local=g.setCharacteristicNotification(ch,true); }catch(SecurityException ignored){}
        BluetoothGattDescriptor cccd=ch.getDescriptor(CCCD);
        diag("característica "+ch.getUuid()+" props=0x"+Integer.toHexString(ch.getProperties())
            +" notifyLocal="+local+" CCCD="+(cccd!=null?"sim":"NÃO"));
        if(cccd==null){ onReady(g,gen); return; } // some stacks notify anyway
        byte[] val=(ch.getProperties()&BluetoothGattCharacteristic.PROPERTY_INDICATE)!=0
            &&(ch.getProperties()&BluetoothGattCharacteristic.PROPERTY_NOTIFY)==0
            ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
        boolean wrote=false;
        try{
            if(Build.VERSION.SDK_INT>=33)
                wrote=g.writeDescriptor(cccd,val)==BluetoothStatusCodes.SUCCESS;
            else { cccd.setValue(val); wrote=g.writeDescriptor(cccd); }
        }catch(SecurityException ignored){}
        diag("writeDescriptor CCCD iniciou="+wrote);
        if(!wrote) ui.postDelayed(()->{ if(gen==generation&&linkUp&&!ready)
            enableNotifications(g,ch,gen); },700);
        // onDescriptorWrite confirms -> onReady. Safety net if callback lost:
        ui.postDelayed(()->{ if(gen==generation&&linkUp&&!ready){
            diag("sem confirmação do CCCD em 3s, assumindo pronto e testando");
            onReady(g,gen); } },3000);
    }
    private void onReady(BluetoothGatt g,int gen){
        if(gen!=generation||ready) return;
        ready=true; reconnectDelay=2000;
        if(device!=null) ctx.getSharedPreferences("ble",Context.MODE_PRIVATE).edit()
            .putString("addr",device.getAddress()).apply();
        setState("pronto","SMC pronto via Bluetooth — aperta um pad 🎛️");
        diag("PRONTO: notificações ligadas, esperando pads/knobs");
        // Tuning only after ready: never race discovery/notification setup.
        ui.postDelayed(()->{
            if(gen!=generation||!ready) return;
            try{
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
                if(Build.VERSION.SDK_INT>=26){
                    g.setPreferredPhy(BluetoothDevice.PHY_LE_2M,BluetoothDevice.PHY_LE_2M,
                        BluetoothDevice.PHY_OPTION_NO_PREFERRED);
                    g.readPhy();
                }
                g.requestMtu(247);
            }catch(SecurityException ignored){}
        },400);
        // Luz dos pads: sessao AE40 depois do MIDI pronto e do MTU,
        // pra nunca competir com a abertura da conexao.
        ui.postDelayed(()->{ if(gen==generation&&ready) startLedSession(gen); },1400);
    }
    private void requestBond(BluetoothGatt g,int gen){
        if(device==null) return;
        diag("pareamento exigido (bond="+device.getBondState()+"), pedindo bond…");
        setState("pareando","Pareando com o SMC — aceita no celular se pedir…");
        if(bondReceiver!=null){ try{ctx.unregisterReceiver(bondReceiver);}catch(Exception ignored){} }
        bondReceiver=new BroadcastReceiver(){
            public void onReceive(Context c,Intent i){
                if(!BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(i.getAction())) return;
                int st=i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE,BluetoothDevice.BOND_NONE);
                diag("bond state="+st);
                if(st==BluetoothDevice.BOND_BONDED&&gen==generation&&linkUp&&!ready){
                    refreshCache(g); discover(g,gen);
                }
            }
        };
        ctx.registerReceiver(bondReceiver,
            new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED));
        try{ device.createBond(); }catch(SecurityException ignored){}
    }

    private class GattCb extends BluetoothGattCallback {
        private final int gen;
        GattCb(int gen){ this.gen=gen; }
        private boolean stale(){ return gen!=generation; }
        public void onConnectionStateChange(BluetoothGatt g,int status,int newState){
            if(stale()) return;
            diag("onConnectionStateChange status="+status+" state="+newState);
            if(newState==BluetoothProfile.STATE_CONNECTED){
                linkUp=true;
                // Discover FIRST. MTU/PHY/priority after READY (v2.1 raced them).
                ui.postDelayed(()->{ if(!stale()&&linkUp&&!ready) discover(g,gen); },250);
            } else if(newState==BluetoothProfile.STATE_DISCONNECTED){
                boolean was=ready; ready=false; linkUp=false;
                ledReady=false; ledStage=0; ledQueue.clear(); ledWriting=false;
                if(ledPoll!=null){ ui.removeCallbacks(ledPoll); ledPoll=null; }
                Arrays.fill(ledLit,false);
                if(wantConnected){
                    setState("reconectando",(was?"SMC desconectou":"Conexão BLE caiu")+", reconectando…");
                    int d=reconnectDelay; reconnectDelay=Math.min(15000,reconnectDelay*2);
                    ui.postDelayed(()->{ if(wantConnected&&!ready&&device!=null) connect(device,false); },d);
                } else setState("desconectado",null);
            }
        }
        public void onServicesDiscovered(BluetoothGatt g,int status){
            if(stale()) return;
            diag("onServicesDiscovered status="+status+" serviços="+g.getServices().size());
            for(BluetoothGattService s:g.getServices()){
                StringBuilder sb=new StringBuilder("serviço ").append(s.getUuid());
                for(BluetoothGattCharacteristic c:s.getCharacteristics())
                    sb.append("\n  char ").append(c.getUuid())
                      .append(" props=0x").append(Integer.toHexString(c.getProperties()));
                diag(sb.toString());
            }
            if(status!=BluetoothGatt.GATT_SUCCESS){
                if(discoverTries<3){ refreshCache(g);
                    ui.postDelayed(()->{ if(!stale()&&linkUp) discover(g,gen); },900); }
                else fallback(g);
                return;
            }
            BluetoothGattService svc=g.getService(SERVICE);
            BluetoothGattCharacteristic ch=null;
            if(svc!=null){
                ch=svc.getCharacteristic(CHAR_SMC);
                if(ch==null) ch=svc.getCharacteristic(CHAR_SPEC);
                if(ch==null) for(BluetoothGattCharacteristic c:svc.getCharacteristics())
                    if((c.getProperties()&(BluetoothGattCharacteristic.PROPERTY_NOTIFY
                        |BluetoothGattCharacteristic.PROPERTY_INDICATE))!=0){ ch=c; break; }
            }
            if(ch==null){
                diag("característica MIDI NÃO encontrada (serviço="+(svc!=null)+")");
                if(discoverTries<3){
                    // Android 16 GATT cache can hold a stale/empty table.
                    refreshCache(g);
                    setState("negociando","Serviço MIDI não apareceu, limpando cache e tentando de novo…");
                    ui.postDelayed(()->{ if(!stale()&&linkUp) discover(g,gen); },1000);
                } else fallback(g);
                return;
            }
            BluetoothGattService ledSvc=g.getService(LED_SERVICE);
            if(ledSvc!=null){
                ledWriteChar=ledSvc.getCharacteristic(LED_WRITE);
                ledNotifyChar=ledSvc.getCharacteristic(LED_NOTIFY);
            }
            diag("LED AE40: servico="+(ledSvc!=null)
                +" AE41="+(ledWriteChar!=null)+" AE42="+(ledNotifyChar!=null));
            enableNotifications(g,ch,gen);
        }
        private void fallback(BluetoothGatt g){
            setState("fallback","GATT não completou, tentando caminho MIDI do Android…");
            BluetoothDevice d=device; teardown();
            if(d!=null) listener.onBleFallback(d);
        }
        public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){
            if(stale()) return;
            diag("onDescriptorWrite "+d.getUuid()+" status="+status);
            if(ledNotifyChar!=null&&LED_NOTIFY.equals(d.getCharacteristic().getUuid())){
                if(status==BluetoothGatt.GATT_SUCCESS) ledSendName(gen);
                else ledFail("notify AE42 recusado ("+status+")");
                return;
            }
            if(status==BluetoothGatt.GATT_SUCCESS){ onReady(g,gen); return; }
            if(status==5||status==15||status==137){ requestBond(g,gen); return; } // auth/encryption
            if(midiChar!=null) ui.postDelayed(()->{ if(!stale()&&linkUp&&!ready)
                enableNotifications(g,midiChar,gen); },800);
        }
        public void onMtuChanged(BluetoothGatt g,int newMtu,int status){
            if(stale()) return; mtu=newMtu; listener.onBleInfo(info());
        }
        public void onPhyUpdate(BluetoothGatt g,int tx,int rx,int status){
            if(stale()) return; phyTx=tx; phyRx=rx; listener.onBleInfo(info());
        }
        public void onPhyRead(BluetoothGatt g,int tx,int rx,int status){
            if(stale()) return; phyTx=tx; phyRx=rx; listener.onBleInfo(info());
        }
        public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic ch,int status){
            if(stale()) return;
            if(LED_WRITE.equals(ch.getUuid())){
                ledWriting=false; ledWriteSeq++;
                ui.postDelayed(()->ledPump(),8);
            }
        }
        // API 33+
        public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic ch,byte[] value){
            if(stale()) return;
            if(LED_NOTIFY.equals(ch.getUuid())) ledOnNotify(value);
            else handlePacket(value);
        }
        // API <33
        @SuppressWarnings("deprecation")
        public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic ch){
            if(stale()||Build.VERSION.SDK_INT>=33) return;
            if(LED_NOTIFY.equals(ch.getUuid())) ledOnNotify(ch.getValue());
            else handlePacket(ch.getValue());
        }
    }
    private void handlePacket(byte[] value){
        if(value==null||value.length==0) return;
        rawPackets++;
        if(rawPackets<=5||rawPackets%100==0){
            StringBuilder sb=new StringBuilder("pacote #"+rawPackets+" ("+value.length+"B):");
            for(int i=0;i<Math.min(value.length,12);i++)
                sb.append(String.format(Locale.US," %02X",value[i]));
            diag(sb.toString());
        }
        long arrival=System.nanoTime()/1000000L;
        for(BleMidiParser.Event e: parser.feed(value,value.length,arrival))
            listener.onBleEvent(e);
        if(!ready){ ready=true; setState("pronto","SMC pronto via Bluetooth — dados chegando 🎛️"); }
    }
    public void close(){
        wantConnected=false; stopScan();
        if(ledReady&&gatt!=null){
            ledPaintAll(-1); // devolve as cores salvas do SMC
            ui.postDelayed(this::teardown,700);
        } else teardown();
        if(bondReceiver!=null){ try{ctx.unregisterReceiver(bondReceiver);}catch(Exception ignored){}
            bondReceiver=null; }
        state="desconectado";
    }
}
