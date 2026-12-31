package com.deozin.smcpad;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.InputStream;
import java.util.Locale;

public class MainActivity extends Activity implements Engine.Listener, MidiIn.Listener {
    Engine engine; MidiIn midi;
    PadView[] pads=new PadView[16];
    // parametros 0..7 = knobs do SMC (FX + VOLUME do pad SELECIONADO), 8 = Master global (so tela)
    ParamSliderView[] knobs=new ParamSliderView[9];
    TextView[] paramLabels=new TextView[9]; TextView[] paramValues=new TextView[9];
    View[] paramCells=new View[9];
    int activeKnob=-1; long activeKnobUntil=0; // knob fisico girando agora (destaque)
    Button fullLevelBtn, trackBtn, eqBtn;
    View eqOverlay; EqView eqView; TextView eqTitle, eqBandInfo, eqHint;
    Sampler sampler; View samplerOverlay; // v2.39: sampler estilo Serato (etapa 1)
    Button eqTypeBtn, eqOnBtn; Button[] eqBandBtns=new Button[8];
    int eqBank=0, eqPad=0, eqBand=2; // alvo da tela de EQ + banda selecionada
    // v2.35: copiar EQ/FX de outro pad pro selecionado, desfazivel.
    // Snapshot = estado do DESTINO antes da copia (1 nivel, na memoria).
    Button eqCopyBtn, eqUndoCopyBtn, mainCopyBtn;
    boolean hasCopyUndo=false; int undoCopyBank=0, undoCopyPad=0, undoCopyMode=0;
    String undoCopyLabel="";
    final int[] undoEqType=new int[8]; final float[] undoEqFreq=new float[8];
    final float[] undoEqGain=new float[8]; final float[] undoEqQ=new float[8];
    final boolean[] undoEqOn=new boolean[8];
    final float[] undoFx=new float[8]; float undoPadVol=1f;
    // Luz dos pads do SMC: repouso apagado (bateria), acende ao tocar.
    static final String[] LED_NAMES={"Azul-claro","Branco","Verde","Vermelho","Roxo","Laranja","Desligada"};
    static final int[] LED_RGB={0x7FC7E8,0xFFFFFF,0x00F060,0xF03030,0xB060FF,0xFF8000,0};
    int ledColorIdx=0;
    void applyLedSetting(){
        if(midi==null) return;
        midi.setLed(LED_RGB[ledColorIdx],ledColorIdx<LED_RGB.length-1);
    }
    Button[] bankSegBtns=new Button[4]; TextView selPadLabel;
    View trackOverlay; TrackView trackView; TextView trackTitle;
    TextView status, kitLabel, bankLabel, bpmLabel, quantLabel, connLabel, monitor, presetLabel, pressureLabel;
    boolean monitorOn=false, fxHold=false; float fxHoldPrevChop=0f; int lastPad=0, selectedTrack=0, currentStep=-1; // currentStep em 1/32
    long lastPauseTapMs=0; Runnable pendingPauseSingle=null; // 2x no Pause = pausa geral
    View stepOverlay; StepView stepView; TextView stepTitle; Button stepBpmBtn; long lastKnobStatusMs=0, lastPressureMs=0;
    final java.util.ArrayDeque<String> monitorLines=new java.util.ArrayDeque<>();
    View[] stepDots=new View[16];
    int kitIndex=0; // 0-4 kits embutidos CC0, 5 = importado, 100+i = kit customizado i
    String customKitName=null;
    View kitOverlay; Button[] slotBtns=new Button[16]; EditText kitNameInput; TextView kitTitle;
    View liveOverlay; View monitorOverlay; TextView liveStatus; int stepBar=0; Button stepBarBtn; Button liveRecBtn;
    Button livePlayBtn,liveStopBtn,liveOverdubBtn,liveUndoBtn,bpmBigBtn;
    Button liveShiftBtn,liveCopyPrevBtn,liveCopyNextBtn,livePrevBarBtn,liveNextBarBtn;
    String liveMsg=""; long liveMsgMs=0; Runnable liveMsgClear=null; // ultima acao na tela Gravar
    Button[] padGridBtns=new Button[16]; int padGridMode=0; boolean liveCountIn=true, overdubMode=false;
    String seqName="Sequência 1"; int swingPct=54;
    Button liveEraseBtn,liveBarSelBtn; int liveGridBarSel=-1; // -1 = segue compasso tocando
    // v2.36: grade de 32 passos/compasso no Engine; a tela mostra a
    // resolucao escolhida (1/4, 1/8, 1/16, 1/32) com zoom 1/2/4.
    // gridFirst32 = primeiro passo de 1/32 da janela; gridFirstRow conta
    // na ordem da tela (0=P16 em cima .. 15=P1 embaixo).
    int gridRes=16, gridZoom=1, gridFirst32=0, gridFirstRow=0;
    float gridZoomAcc=0, gridScrollXAcc=0, gridScrollYAcc=0;
    float trackBarAcc=0, trackLoopAcc=0, swingAcc=0; Runnable knobSavePending=null;
    Button liveKnobHint; LiveGridView liveGridView;
    Button loopCountBtn, liveNewBarBtn, trackNewBarBtn;
    Button[] gridSegBtns=new Button[4];
    Button trackBarsBtn, trackResBtn; TextView knobModePill, trackModePill, eqModePill;
    // v2.38: Trilha estilo Ableton — janela com zoom/scroll (casas grandes),
    // loop brace na regua, copiar/colar com fonte congelada.
    Button trackPrevBarBtn, trackNextBarBtn, trackBarSelBtn;
    Button trackCopyBtn, trackPasteBtn, trackDupBtn, trackLoopBtn, trackFollowBtn, trackHumanBtn;
    String trackMsg=""; long trackMsgMs=0; Runnable trackMsgClear=null; // ultima acao na Trilha
    int trackZoomLevel=1; // 0..3: tamanho da casa (ver TrackView)
    int trackFirstCol=0;  // primeira coluna visivel (coluna = passo da grade, absoluta)
    int trackFirstRow=0;  // primeira linha visivel (0=P1 em cima .. 15=P16)
    boolean trackFollow=true; // janela segue a agulha (virada de pagina)
    int shownCopyBarLive=-1, shownCopyBarTrack=-1; // fonte que o rotulo mostra
    TextView knobHud; Runnable knobHudClear=null; // aviso sutil do knob girando
    boolean playheadLoopOn=false;
    static final int[] RES_OPTS={4,8,16,32};
    int litRowPad=-1; long litRowUntil=0; Runnable litRowClear=null;
    int liveBarsSel=1; boolean liveMetro=true; // nasce 1 compasso repetindo; + Novo cria outro
    final String[] builderSlots=new String[16]; String builderEditName=null;
    static final String[] PAD_ROLES={"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Shaker","Perc",
        "Bass/808","Bass/808 2","Bass/808 3","Bass/808 4","Stab","Melodia","Melodia 2","Textura"};
    boolean hasImported=false, shift=false, borracha=false;
    // v2.36: KNOB BANK fisico = modo dos knobs. false=A (CC30-37, FX do
    // pad; no EQ, parametros do EQ), true=B (CC38-45, trilha em qualquer
    // tela). O botao nao manda MIDI: o modo e detectado pela pagina de
    // CC que chega (MidiIn) e so mostrado na tela — sem pagina duplicada.
    boolean knobBank2=false;
    boolean firstKitLoad=true; // startup: nao apagar atribuicoes salvas antes de restaurar
    Button[] rightBtns=new Button[10];
    Engine.Sound[] importedA, importedB;
    Library library; boolean trocarSom=false; int pickerPad=-1, pickerBank=0;
    // pad assignments: "bank_pad" -> library item id; decoded sounds cached to reapply after kit change
    final java.util.Map<String,String> assignments=new java.util.HashMap<>();
    final java.util.Map<String,Engine.Sound> assignmentSounds=new java.util.HashMap<>();
    final java.util.concurrent.atomic.AtomicInteger loadGen=new java.util.concurrent.atomic.AtomicInteger();
    static final Importer.Cat[] PAD_CATS_A={Importer.Cat.KICK,Importer.Cat.KICK,Importer.Cat.SNARE,Importer.Cat.CLAP,
        Importer.Cat.HAT,Importer.Cat.OHAT,Importer.Cat.SHAKER,Importer.Cat.PERC,
        Importer.Cat.BASS,Importer.Cat.BASS,Importer.Cat.BASS,Importer.Cat.BASS,
        Importer.Cat.STAB,Importer.Cat.MELO,Importer.Cat.MELO,Importer.Cat.TEXTURE};
    static final String[] CAT_LABELS={"Kick","Snare","Clap","Hat","Open Hat","Shaker","Perc","Bass/808","Stab","Melodia","Loop","Textura","Vocal","Outro"};
    static Importer.Cat[] catOrder(){ return new Importer.Cat[]{Importer.Cat.KICK,Importer.Cat.SNARE,Importer.Cat.CLAP,
        Importer.Cat.HAT,Importer.Cat.OHAT,Importer.Cat.SHAKER,Importer.Cat.PERC,Importer.Cat.BASS,
        Importer.Cat.STAB,Importer.Cat.MELO,Importer.Cat.LOOP,Importer.Cat.TEXTURE,Importer.Cat.VOCAL,Importer.Cat.OTHER}; }
    Importer.Cat padCategory(int bank,int pad){
        if(bank==1) return Importer.Cat.LOOP;
        if(bank==2) return pad<8?Importer.Cat.VOCAL:Importer.Cat.PERC;
        if(bank==3) return Importer.Cat.MELO;
        return PAD_CATS_A[pad];
    }
    String catLabel(Importer.Cat c){ Importer.Cat[] o=catOrder();
        for(int i=0;i<o.length;i++) if(o[i]==c) return CAT_LABELS[i]; return c.name(); }
    final Handler ui=new Handler(Looper.getMainLooper());
    // Knob 7 era Gate (menos usado: 0 nas duas paginas) — virou VOLUME fixo
    // do pad selecionado. Rotulo dele e dinamico ("Vol P3"), ver paramName.
    static final String[] FX_NAMES={"Filtro DJ","Reverb","Delay","Chop","Pitch","Crush","Volume","Flanger"};
    static final int KNOB_VOLUME=6, PARAM_MASTER=8;
    static final float PAD_VOL_MAX=1.5f; // ganho do pad 0..150%, 100% = normal
    // NiFox Color+ bank A idle colors (.spc), pad index PAD1..PAD16
    static final int[] PAD_COLORS={0xFF07FBFF,0xFF0091FF,0xFF1803FF,0xFFB300FF,
                                   0xFF0A91FF,0xFF1803FF,0xFFB300FF,0xFFFF00FF,
                                   0xFF1504FF,0xFFAE00FF,0xFFFF00FF,0xFFFF0099,
                                   0xFFAE00FF,0xFFFF00FF,0xFFFF009D,0xFFFF0055};

    void installCrashHandler(){
        final Thread.UncaughtExceptionHandler prev=Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t,e)->{
            try{
                java.io.StringWriter sw=new java.io.StringWriter();
                e.printStackTrace(new java.io.PrintWriter(sw));
                java.io.File f=new java.io.File(getFilesDir(),"crash.txt");
                try(java.io.FileWriter fw=new java.io.FileWriter(f)){
                    fw.write(new java.util.Date()+" thread="+t.getName()+"\n"+sw);
                }
            }catch(Exception ignored){}
            if(prev!=null) prev.uncaughtException(t,e);
        });
    }
    void showLastCrashIfAny(){
        try{
            java.io.File f=new java.io.File(getFilesDir(),"crash.txt");
            if(!f.exists()) return;
            String txt=new String(java.nio.file.Files.readAllBytes(f.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
            if(txt.length()>3500) txt=txt.substring(0,3500);
            TextView tv=new TextView(this); tv.setText(txt); tv.setTextSize(11);
            tv.setTypeface(android.graphics.Typeface.MONOSPACE);
            ScrollView sv=new ScrollView(this); sv.addView(tv);
            String first=""; for(String ln:txt.split("\n")) if(ln.contains("Exception")||ln.contains("Error")){first=ln.trim();break;}
            tv.setTextColor(C_TEXT); sv.setBackgroundColor(C_PANEL);
            tv.setText((first.isEmpty()?"":first+"\n\n")+txt);
            showDarkDialog(new AlertDialog.Builder(this)
                .setTitle("Erro: "+(first.isEmpty()?"manda screenshot":first))
                .setView(sv)
                .setPositiveButton("Fechar e apagar",(d,w)->f.delete())
                .setNegativeButton("Manter",null).create());
        }catch(Exception ignored){}
    }
    /** Dialogo no tema escuro do app (v2.38): o AlertDialog padrao e
     *  branco e o texto claro da ajuda sumia (branco no branco). Fundo,
     *  titulo e botoes escuros/legiveis igual ao resto da interface. */
    void showDarkDialog(AlertDialog dlg){
        dlg.show();
        try{
            if(dlg.getWindow()!=null)
                dlg.getWindow().setBackgroundDrawable(panelBg(C_PANEL,10));
            TextView t=dlg.findViewById(android.R.id.title);
            if(t!=null)t.setTextColor(C_TEXT);
            TextView m=dlg.findViewById(android.R.id.message);
            if(m!=null)m.setTextColor(C_TEXT);
            for(int which:new int[]{AlertDialog.BUTTON_POSITIVE,
                    AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){
                Button btn=dlg.getButton(which);
                if(btn!=null){ btn.setTextColor(C_ACCENT); btn.setAllCaps(false); }
            }
        }catch(Throwable ignored){}
    }
    void safeShow(AlertDialog dlg){
        try{ if(isFinishing()||isDestroyed())return; dlg.show(); }
        catch(Throwable e){ android.util.Log.e("SMCPad","dialog",e); setStatus("Falha abrindo janela: "+e); }
    }
    void guard(String what,Runnable r){
        try{ r.run(); }
        catch(Throwable e){
            android.util.Log.e("SMCPad",what,e);
            ui.post(()->{ setStatus("Falha em "+what+": "+e);
                Toast.makeText(this,"Falha em "+what+": "+e,Toast.LENGTH_LONG).show(); });
        }
    }
    public void onCreate(Bundle b){
        super.onCreate(b);
        installCrashHandler();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        engine=new Engine(); engine.listener=this;
        sampler=new Sampler(this);
        android.content.SharedPreferences procPrefs=getSharedPreferences("pads",MODE_PRIVATE);
        Engine.autoTrim=procPrefs.getBoolean("autoTrim",true);
        Engine.autoNormalize=procPrefs.getBoolean("autoNormalize",true);
        engine.fullVelocity=procPrefs.getBoolean("fullVelocity",true);
        engine.retriggerSamePad=procPrefs.getBoolean("retriggerSamePad",true);
        loadVolumes();
        loadPadFxAll();
        loadEqAll();
        guard("biblioteca",()->{ library=new Library(this);
            hasImported=library.hasImported();
            loadAssignments(); });
        guard("kit embutido",()->applyKit(0)); // Boombap/Dusty; padrão vazio: PLAY não toca groove sozinho
        android.content.SharedPreferences flipPrefs0=getSharedPreferences("pads",MODE_PRIVATE);
        MidiIn.flipV=flipPrefs0.getBoolean("flipV",false);
        MidiIn.flipH=flipPrefs0.getBoolean("flipH",false);
        try{ buildUi(); }
        catch(Throwable e){
            android.util.Log.e("SMCPad","buildUi",e);
            TextView tv=new TextView(this);
            tv.setText("Erro montando a tela:\n"+e);
            setContentView(tv);
        }
        guard("áudio",()->engine.start());
        ledColorIdx=getSharedPreferences("pads",MODE_PRIVATE).getInt("ledColor",0);
        gridRes=getSharedPreferences("pads",MODE_PRIVATE).getInt("gridRes",16);
        if(gridRes!=4&&gridRes!=8&&gridRes!=32)gridRes=16;
        engine.liveTcDiv=gridRes; // grade escolhida = encaixe ao gravar
        if(gridRes==32)gridZoom=2; // zoom acompanha: 1/32 legivel
        if(ledColorIdx<0||ledColorIdx>=LED_NAMES.length) ledColorIdx=0;
        guard("MIDI/BT",()->{ midi=new MidiIn(this,this); midi.start(); applyLedSetting(); });
        guard("permissões",this::requestPerms);
        setStatus("Procurando o SMC… toca num pad pra escolher · KNOB BANK A = FX do pad · B = trilha (zoom/compasso/BPM)");
        // Plug-and-play: auto scan+connect on launch when permission is in.
        ui.postDelayed(()->{ if(midi!=null) guard("Bluetooth",()->midi.scanBluetooth()); },600);
        showLastCrashIfAny();
        if(library!=null&&library.hasImported())
            setStatus("Biblioteca: "+library.importedCount()+" samples do teu zip — segura um pad pra trocar o som");
        guard("atribuições",this::applyAssignmentsAsync);
        if(library!=null&&library.hasImported())
            new Thread(()->{ try{ buildImportedBanks(); }catch(Throwable ignored){} }).start();
    }
    void requestPerms(){
        java.util.List<String> p=new java.util.ArrayList<>();
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) p.add(Manifest.permission.RECORD_AUDIO);
        if(android.os.Build.VERSION.SDK_INT>=31){
            if(checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)!=PackageManager.PERMISSION_GRANTED) p.add(Manifest.permission.BLUETOOTH_SCAN);
            if(checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED) p.add(Manifest.permission.BLUETOOTH_CONNECT);
        } else if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)
            p.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if(!p.isEmpty()) requestPermissions(p.toArray(new String[0]),1);
    }
    public void onRequestPermissionsResult(int req,String[] perms,int[] results){
        super.onRequestPermissionsResult(req,perms,results);
        // Permission just granted: connect right away, no extra tap needed.
        if(midi!=null) ui.postDelayed(()->guard("Bluetooth",()->midi.scanBluetooth()),300);
    }
    protected void onDestroy(){ if(engine!=null)engine.stopPreview(); super.onDestroy(); if(midi!=null)midi.close(); if(engine!=null)engine.stop(); }

    // ---------- kits ----------
    // Kits embutidos v2.28 (CC0: Boochi44 free-drum-samples + Fischer TR-808;
    // curadoria em tools/build_kits.py). 16 pads Banco A + 4 loops Banco B.
    static final String[] KIT_NAMES={"Boombap/Dusty","Trap 808","Funk/Percussão","Eletrônico/House","Bounce"};
    static final String[] KIT_FOLDERS={"boombap","trap808","funk","house","bounce"};
    static final double[] KIT_BPMS={92,140,130,124,98};
    static final float[] KIT_SWINGS={0.14f,0.04f,0.06f,0f,0.08f};
    static final String[][] KIT_LABELS={
        {"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Maraca","Tom Grave","Bass","Bass 2","Bass 3","Bass 4","Tom Agudo","Tom Médio","Prato","FX Prato"},
        {"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Rimshot","Cowbell","808","808 2","808 3","808 4","Tom Grave","Rim Agudo","Prato","FX Prato"},
        {"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Maraca","Claves","808","808 2","808 3","808 4","Conga Grave","Conga Aguda","Cowbell","Tom"},
        {"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Maraca","Rimshot","808","808 2","808 3","808 4","Tom Agudo","Tom Grave","Prato","Cowbell"},
        {"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Tom Agudo","Tom Grave","808","808 2","808 3","808 4","Tom Médio","Claves","Prato","Cowbell"}};
    static final String[] LOOP_NAMES={"Loop Full","Loop Drums","Loop Bass+Hat","Loop Perc"};
    Engine.Sound asset(String path,String name,double bpm){
        try(InputStream in=getAssets().open(path)){
            Engine.Sound snd=Decode.fromBytes(Decode.readAll(in),name,16,false);
            if(snd!=null)snd.nativeBpm=bpm; return snd;
        }catch(Exception e){ return null; }
    }
    void applyKit(int idx){
        kitIndex=idx;
        // Carregar kit/beat limpa TODOS os bancos A-D (rotulos, sons e
        // atribuicoes salvas): nada do kit anterior ressuscita no C/D.
        // Excecao: primeiro load do startup, pra restaurar atribuicoes salvas.
        if(!firstKitLoad){ clearAllBanks(); persistAssignments(); }
        firstKitLoad=false;
        engine.currentBank=0; // sempre foca o Banco A depois de carregar
        if(idx>=0&&idx<5){
            String folder=KIT_FOLDERS[idx];
            int loaded=0;
            for(int i=0;i<16;i++){
                engine.bankA[i]=asset("kits/"+folder+"/p"+String.format("%02d",i+1)+".wav",KIT_LABELS[idx][i],0);
                if(engine.bankA[i]!=null)loaded++;
            }
            engine.bpm=KIT_BPMS[idx]; engine.swing=KIT_SWINGS[idx];
            // Banco B: 16 variantes geradas dos pads do kit (compasso exato,
            // nenhum pad repetido; antes eram 4 loops repetidos 4x)
            renderKitLoops(idx);
            if(loaded<16) setStatus("⚠ Kit "+KIT_NAMES[idx]+": só "+loaded+"/16 pads carregaram");
            // trocar kit NÃO carrega groove nem apaga a gravação: os hits
            // gravados continuam e passam a soar com os sons do kit novo
        } else if(idx==5 && importedA!=null){ engine.bankA=importedA; if(importedB!=null)engine.bankB=importedB; }
        else if(idx>=100){
            java.util.List<String> names=customKitNames();
            int ci=idx-100;
            if(ci>=0&&ci<names.size()) loadCustomKitSlots(names.get(ci),true);
            else { for(int i=0;i<16;i++)engine.bankA[i]=null; customKitName="Kit em branco"; }
        }
        engine.refreshLivePadSounds();
        engine.resumeLoopsAfterBankSwap();
        refreshLabels();
    }
    // Padroes dos loops Banco B por kit: "pad:passos;pad:passos" (0-based)
    static final String[] KIT_PATTERN_STR={
        "0:0,7,8;2:4,12;4:0,2,4,6,8,10,12,14;5:14;6:4,12;8:0,8;10:8",
        "0:0,6,8,14;2:8;4:0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15;5:14;8:0,6;10:8,14",
        "0:0,3,6,8,11,14;2:4,12;3:12;4:0,2,4,6,8,10,12,14;6:2,6,10,14;7:3,11;8:0,6,8;9:14",
        "0:0,4,8,12;3:4,12;4:2,6,10,14;5:14;6:0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15;8:2,10;12:0",
        "0:0,6,8;2:4,12;3:12;4:0,2,4,6,8,10,12,14;5:14;8:0,8;11:8"};
    static final String[] LOOP_VARIANT_NAMES={"Loop Full","Loop Drums","Loop Bass+Hat","Loop Perc",
        "Loop Kick+Bass","Loop Snare+Hat","Loop Sem Kick","Loop Sem Snare","Loop Só Kick",
        "Loop Kick+Snare","Loop Bass Solo","Loop Hat+Perc","Loop Metade 1","Loop Metade 2",
        "Loop Espaçado","Loop Mínimo"};
    /** Gera as 16 variantes de loop do Banco B a partir dos pads atuais. */
    void renderKitLoops(int kitIdx){
        java.util.Map<Integer,java.util.List<Integer>> pat=new java.util.HashMap<>();
        for(String part:KIT_PATTERN_STR[kitIdx].split(";")){
            String[] kv=part.split(":");
            java.util.List<Integer> steps=new java.util.ArrayList<>();
            for(String st:kv[1].split(","))steps.add(Integer.parseInt(st));
            pat.put(Integer.parseInt(kv[0]),steps);
        }
        int barFrames=(int)Math.round(Engine.SR*240.0/engine.bpm);
        for(int v=0;v<16;v++){
            float[] mix=new float[barFrames];
            for(java.util.Map.Entry<Integer,java.util.List<Integer>> e:pat.entrySet()){
                int pad=e.getKey();
                if(!loopVariantHasPad(v,pad))continue;
                Engine.Sound snd=engine.bankA[pad]; if(snd==null)continue;
                float vel=(pad==4||pad==6)?0.8f:0.92f;
                for(int step:e.getValue()){
                    if(!loopVariantHasStep(v,step))continue;
                    int off=(int)((long)step*barFrames/16);
                    int base=snd.offset();
                    for(int i=0;i<snd.frames();i++){
                        float smp=snd.channels==1?snd.data[base+i]
                            :(snd.data[(base+i)*2]+snd.data[(base+i)*2+1])*0.5f;
                        mix[(off+i)%barFrames]+=smp*vel; // cauda envolve pro inicio, igual loop de verdade
                    }
                }
            }
            float peak=0; for(float x:mix)peak=Math.max(peak,Math.abs(x));
            if(peak>0.89f){ float g=0.89f/peak; for(int i=0;i<mix.length;i++)mix[i]*=g; }
            Engine.Sound loop=new Engine.Sound(mix,1,LOOP_VARIANT_NAMES[v]);
            loop.nativeBpm=engine.bpm;
            engine.bankB[v]=loop;
        }
    }
    boolean loopVariantHasPad(int v,int pad){
        switch(v){
            case 0: return true;
            case 1: return pad<8;
            case 2: return pad==4||pad==5||(pad>=8&&pad<=11);
            case 3: return pad==4||pad==6||pad==7||pad>=12;
            case 4: return pad<=1||(pad>=8&&pad<=11);
            case 5: return pad>=2&&pad<=5;
            case 6: return pad>1;
            case 7: return pad!=2&&pad!=3;
            case 8: return pad<=1;
            case 9: return pad<=3;
            case 10: return pad>=8&&pad<=11;
            case 11: return (pad>=4&&pad<=7)||pad>=12;
            case 15: return pad==0||pad==2||pad==4;
            default: return true; // 12,13,14 filtram por passo
        }
    }
    boolean loopVariantHasStep(int v,int step){
        if(v==12)return step<8;
        if(v==13)return step>=8;
        if(v==14)return step%2==0;
        return true;
    }
    String kitName(){ return kitIndex>=0&&kitIndex<5?KIT_NAMES[kitIndex]
        :kitIndex==5?(customKitName!=null?customKitName:"Importado"):(customKitName!=null?customKitName:"Kit em branco"); }
    // ---------- custom kits / kit builder ----------
    android.content.SharedPreferences kitPrefs(){ return getSharedPreferences("customkits",MODE_PRIVATE); }
    java.util.List<String> customKitNames(){
        java.util.List<String> n=new java.util.ArrayList<>();
        for(String k:kitPrefs().getAll().keySet()) if(k.startsWith("k:")) n.add(k.substring(2));
        java.util.Collections.sort(n); return n;
    }
    String[] customKitSlots(String name){
        String[] slots=new String[16];
        String data=kitPrefs().getString("k:"+name,null);
        if(data==null) return slots;
        String[] lines=data.split("\n",2);
        String body=lines.length>1?lines[1]:lines[0];
        String[] parts=body.split(";;",-1);
        for(int i=0;i<16&&i<parts.length;i++) slots[i]=parts[i].isEmpty()?null:parts[i];
        return slots;
    }
    void loadCustomKitSlots(String name,boolean applyBpm){
        customKitName=name;
        String data=kitPrefs().getString("k:"+name,"");
        if(applyBpm&&data.contains("\n")){
            try{ String[] h=data.split("\n",2)[0].split(";");
                engine.bpm=Double.parseDouble(h[0]); engine.swing=Float.parseFloat(h[1]); }catch(Exception ignored){}
        }
        final String[] slots=customKitSlots(name);
        clearAllBanks(); persistAssignments(); // kit manda nos 4 bancos, sem resíduo no C/D
        engine.currentBank=0;
        for(int i=0;i<16;i++) engine.bankA[i]=null; // empty = silent, labeled by role
        final int myKit=kitIndex;
        new Thread(()->{
            if(library==null) library=new Library(this);
            int filled=0,decoded=0,missing=0;
            for(int i=0;i<16;i++){
                if(slots[i]==null) continue;
                filled++;
                Library.Item it=library.byId(slots[i]);
                if(it==null){ missing++; continue; }
                Engine.Sound snd=library.decode(it,false);
                if(snd!=null){ decoded++; if(kitIndex==myKit){ engine.bankA[i]=snd; } }
                else missing++;
            }
            final int ff=filled,dd=decoded,mm=missing;
            ui.post(()->{ engine.currentBank=0;
                if(kitIndex==myKit){ renderKitLoops(0); engine.refreshLivePadSounds();
                    engine.resumeLoopsAfterBankSwap(); }
                refreshLabels();
                if(ff>0&&dd==0) setStatus("⚠ Kit '"+name+"': 0/"+ff+" samples decodificados (biblioteca: "
                    +library.importedCount()+" samples no zip) — reimporta o ZIP na Biblioteca, teus kits ficam salvos");
                else if(mm>0) setStatus("Kit '"+name+"': "+dd+"/"+ff+" samples carregados ("+mm+" não achei na biblioteca)");
                else if(ff>0) setStatus("Kit '"+name+"': "+dd+"/"+ff+" samples decodificados ✓"); });
        }).start();
    }
    void kitsDialog(){
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(16,8,16,8);
        final AlertDialog[] dlgRef={null};
        for(int ki=0;ki<5;ki++){
            final int k=ki;
            LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView lab=new TextView(this);
            lab.setText(KIT_NAMES[k]+" · "+(int)KIT_BPMS[k]+" BPM"+(kitIndex==k?" ●":""));
            lab.setTextSize(15);
            lab.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
            Button load=new Button(this); styleLight(load,kitIndex==k); load.setTextSize(12);
            load.setMinHeight(0); load.setMinimumHeight(0); load.setText("Carregar");
            load.setOnClickListener(v->{ if(dlgRef[0]!=null)dlgRef[0].dismiss();
                applyKit(k);
                setStatus("Kit "+KIT_NAMES[k]+" carregado: 16 pads · Banco B 16 loops · "
                    +(int)KIT_BPMS[k]+" BPM · "+patternState()); });
            row.addView(lab); row.addView(load); box.addView(row);
        }
        if(hasImported){
            LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView lab=new TextView(this); lab.setText("Importado (teu zip)"+(kitIndex==5?" ●":""));
            lab.setTextSize(15);
            lab.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
            Button load=new Button(this); styleLight(load,kitIndex==5); load.setTextSize(12);
            load.setMinHeight(0); load.setMinimumHeight(0); load.setText("Carregar");
            load.setOnClickListener(v->{ if(dlgRef[0]!=null)dlgRef[0].dismiss();
                applyKit(5); setStatus("Kit Importado carregado · "+patternState()); });
            row.addView(lab); row.addView(load); box.addView(row);
        }
        final AlertDialog[] dlg=dlgRef;
        Button blank=new Button(this); styleLight(blank,false); blank.setTextSize(12); blank.setMinHeight(0); blank.setMinimumHeight(0); blank.setText("＋ Kit em branco — montar do zero");
        blank.setOnClickListener(v->{ if(dlg[0]!=null)dlg[0].dismiss(); openKitBuilder(null); });
        box.addView(blank);
        java.util.List<String> names=customKitNames();
        if(names.isEmpty()){
            TextView none=new TextView(this); none.setText("Nenhum kit teu ainda. Começa pelo em branco.");
            none.setPadding(0,10,0,0); box.addView(none);
        }
        for(String name:names){
            LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView lab=new TextView(this); lab.setText(name); lab.setTextSize(15);
            lab.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
            row.addView(lab);
            Button load=new Button(this); styleLight(load,false); load.setTextSize(12); load.setMinHeight(0); load.setMinimumHeight(0); load.setText("Carregar");
            load.setOnClickListener(v->{ if(dlg[0]!=null)dlg[0].dismiss();
                applyKit(100+customKitNames().indexOf(name)); setStatus("Kit: "+name); });
            Button edit=new Button(this); styleLight(edit,false); edit.setTextSize(12); edit.setMinHeight(0); edit.setMinimumHeight(0); edit.setText("Editar");
            edit.setOnClickListener(v->{ if(dlg[0]!=null)dlg[0].dismiss(); openKitBuilder(name); });
            Button del=new Button(this); styleLight(del,false); del.setTextSize(12); del.setMinHeight(0); del.setMinimumHeight(0); del.setText("Excluir");
            del.setOnClickListener(v->new AlertDialog.Builder(this)
                .setTitle("Excluir kit '"+name+"'?")
                .setPositiveButton("Excluir",(d,w)->{
                    kitPrefs().edit().remove("k:"+name).apply();
                    if(name.equals(customKitName)){ customKitName=null; applyKit(0); }
                    if(dlg[0]!=null)dlg[0].dismiss(); kitsDialog();
                    setStatus("Kit '"+name+"' excluído"); })
                .setNegativeButton("Cancelar",null).show());
            row.addView(load); row.addView(edit); row.addView(del); box.addView(row);
        }
        dlg[0]=new AlertDialog.Builder(this).setTitle("Kits").setView(box)
            .setNegativeButton("Fechar",null).create();
        dlg[0].show();
    }
    void openKitBuilder(String editName){
        builderEditName=editName;
        String[] slots=editName!=null?customKitSlots(editName):new String[16];
        System.arraycopy(slots,0,builderSlots,0,16);
        // Live-apply the blank/editing kit so hardware pads play what is chosen.
        customKitName=editName!=null?editName:"Kit em branco";
        kitIndex=editName!=null?100+Math.max(0,customKitNames().indexOf(editName)):100+customKitNames().size();
        clearAllBanks(); persistAssignments();
        engine.currentBank=0; engine.refreshLivePadSounds();
        if(editName!=null) loadCustomKitSlots(editName,false);
        kitNameInput.setText(editName!=null?editName:"");
        kitNameInput.setHint("nome do kit (ex.: Meu boombap)");
        kitTitle.setText(editName!=null?"Kit: "+editName:"Kit em branco");
        refreshSlotButtons(); refreshLabels();
        kitOverlay.setVisibility(View.VISIBLE);
        setStatus(editName!=null?"Editando kit "+editName:"Kit em branco: slots vazios ficam mudos, escolhe kick, snare…");
    }
    void refreshSlotButtons(){
        for(int i=0;i<16;i++){
            if(slotBtns[i]==null) continue;
            String id=builderSlots[i];
            String sample="— vazio —";
            if(id!=null&&library!=null){ Library.Item it=library.byId(id);
                sample=it!=null?it.name:id; }
            slotBtns[i].setText("PAD"+(i+1)+" · "+PAD_ROLES[i]+"\n"+sample);
            slotBtns[i].setBackgroundColor(id!=null?0xFF2E3A4A:C_PANEL2); slotBtns[i].setTextColor(C_TEXT);
        }
    }
    void builderPick(int pad){
        openPicker(0,pad,it->{
            builderSlots[pad]=it.id;
            refreshSlotButtons();
            new Thread(()->{ Engine.Sound snd=library.decode(it,false);
                ui.post(()->{ if(snd!=null){ engine.bankA[pad]=snd;
                    engine.refreshLivePadSounds();
                    engine.previewSound(snd); refreshLabels();
                    setStatus("PAD"+(pad+1)+" "+PAD_ROLES[pad]+" = "+it.name+snd.procInfo()); } }); }).start();
        });
    }
    void builderClear(int pad){
        builderSlots[pad]=null; engine.bankA[pad]=null; engine.refreshLivePadSounds();
        refreshSlotButtons(); refreshLabels();
        setStatus("PAD"+(pad+1)+" "+PAD_ROLES[pad]+" limpo (mudo)");
    }
    void saveBuilderKit(){
        String name=kitNameInput.getText().toString().trim();
        if(name.isEmpty()){
            int n=1; while(customKitNames().contains("Meu kit "+n)) n++;
            name="Meu kit "+n;
        }
        StringBuilder sb=new StringBuilder();
        sb.append(engine.bpm).append(";").append(engine.swing).append("\n");
        for(int i=0;i<16;i++){ if(i>0)sb.append(";;"); if(builderSlots[i]!=null)sb.append(builderSlots[i]); }
        android.content.SharedPreferences.Editor ed=kitPrefs().edit();
        if(builderEditName!=null&&!builderEditName.equals(name)) ed.remove("k:"+builderEditName);
        ed.putString("k:"+name,sb.toString()); ed.apply();
        builderEditName=name; customKitName=name;
        kitIndex=100+customKitNames().indexOf(name);
        kitNameInput.setText(name);
        kitTitle.setText("Kit: "+name);
        refreshLabels();
        int filled=0; for(String x:builderSlots) if(x!=null)filled++;
        setStatus("Kit '"+name+"' salvo ("+filled+"/16 slots) — aparece no ciclo < kit > kit");
    }
    View buildKitOverlay(){
        LinearLayout ov=new LinearLayout(this); ov.setOrientation(LinearLayout.VERTICAL);
        ov.setBackgroundColor(C_BG); ov.setPadding(12,8,12,8);
        LinearLayout bar=new LinearLayout(this); bar.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar1=new LinearLayout(this); bar1.setOrientation(LinearLayout.HORIZONTAL);
        bar1.setGravity(Gravity.CENTER_VERTICAL); bar.addView(bar1);
        LinearLayout bar2=new LinearLayout(this); bar2.setOrientation(LinearLayout.HORIZONTAL);
        bar.addView(bar2);
        kitTitle=new TextView(this); kitTitle.setTextSize(15); kitTitle.setMaxLines(1);
        kitTitle.setEllipsize(android.text.TextUtils.TruncateAt.END); kitTitle.setTextColor(C_TEXT);
        kitTitle.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        bar1.addView(kitTitle);
        kitNameInput=new EditText(this); kitNameInput.setHint("nome do kit");
        kitNameInput.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,0.9f));
        bar1.addView(kitNameInput);
        Button save=smallBtn(bar2,"Salvar"); save.setOnClickListener(v->saveBuilderKit());
        Button clearAll=smallBtn(bar2,"Limpar");
        clearAll.setOnClickListener(v->{ for(int i=0;i<16;i++)builderClear(i);
            setStatus("Kit em branco: todos os slots vazios"); });
        Button imp=smallBtn(bar2,"ZIP"); imp.setOnClickListener(v->pickZip());
        Button close=smallBtn(bar2,"Voltar");
        close.setOnClickListener(v->{ kitOverlay.setVisibility(View.GONE); refreshLabels(); });
        ov.addView(bar);
        LinearLayout grid=new LinearLayout(this); grid.setOrientation(LinearLayout.VERTICAL);
        grid.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
        int[][] padRows={{12,13,14,15},{8,9,10,11},{4,5,6,7},{0,1,2,3}};
        for(int[] row:padRows){
            LinearLayout r=new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL);
            r.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
            for(int pad:row){
                Button b=new Button(this); b.setTextSize(13); b.setAllCaps(false);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f);
                lp.setMargins(4,4,4,4); b.setLayoutParams(lp);
                final int pp=pad;
                b.setOnClickListener(v->builderPick(pp));
                b.setOnLongClickListener(v->{ builderClear(pp); return true; });
                slotBtns[pad]=b; r.addView(b);
            }
            grid.addView(r);
        }
        ov.addView(grid);
        return ov;
    }

    // ---------- UI ----------
    // ---------- design DAW (v2.30) ----------
    // Linguagem de DAW profissional, compacta: paineis escuros alinhados numa
    // grade unica, transporte sempre visivel, parametros como sliders com
    // valor (rack FX/Volume), pads como drum rack. Nada de bolha gigante:
    // BPM e so o numero com - e + do lado, botoes pequenos e alinhados.
    // Linguagem da referencia (v2.33): superficie escura uniforme tipo
    // instrumento, pads azul-claro acesos, LED/indicador nos knobs.
    static final int C_BG=0xFF1B1C20, C_PANEL=0xFF23242A, C_PANEL2=0xFF2B2C33,
        C_BORDER=0xFF3A3B44, C_TEXT=0xFFE8E9EC, C_MUTED=0xFF9BA0AB,
        C_ACCENT=0xFF7FC7E8, C_PAD_LIT=0xFFBFE9FA, C_PAD_ON=0xFF5FA8CC,
        C_AMBER=0xFFE8A33D, C_RED=0xFFE5484D, C_GREEN=0xFF46A758;
    GradientDrawable panelBg(int fill,int radiusDp){
        GradientDrawable g=new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill); g.setCornerRadius(dp(radiusDp));
        g.setStroke(Math.max(1,dp(1)),C_BORDER);
        return g;
    }
    LinearLayout panel(LinearLayout parent,float weight){
        LinearLayout p=new LinearLayout(this); p.setOrientation(LinearLayout.VERTICAL);
        p.setBackground(panelBg(C_PANEL,6)); p.setPadding(dp(6),dp(4),dp(6),dp(4));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,weight>0?0:ViewGroup.LayoutParams.WRAP_CONTENT,weight);
        lp.setMargins(0,dp(3),0,0); p.setLayoutParams(lp); parent.addView(p); return p;
    }
    LinearLayout rowOf(LinearLayout parent,int heightDp){
        LinearLayout r=new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,heightDp>0?dp(heightDp):ViewGroup.LayoutParams.WRAP_CONTENT);
        r.setLayoutParams(lp); parent.addView(r); return r;
    }
    /** Tecla DAW compacta: retangulo pequeno, alinhada na grade. */
    Button keyBtn(LinearLayout parent,String text,float weight){
        Button b=new Button(this); b.setText(text); b.setAllCaps(false);
        b.setSingleLine(true); b.setMaxLines(1); b.setIncludeFontPadding(false);
        // rotulo INTEIRO sempre (v2.38): sem reticencias — se apertar, a
        // fonte encolhe um pouco em vez de cortar "Volt...", "Zoom 1 c..."
        b.setEllipsize(null);
        b.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,
            android.util.TypedValue.COMPLEX_UNIT_SP);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(0); b.setMinimumHeight(0);
        b.setPadding(dp(2),0,dp(2),0); b.setStateListAnimator(null); b.setElevation(0);
        styleLight(b,false);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,weight);
        lp.setMargins(dp(2),dp(2),dp(2),dp(2)); b.setLayoutParams(lp); parent.addView(b); return b;
    }
    TextView sectionLabel(LinearLayout parent,String text){
        TextView t=new TextView(this); t.setText(text); t.setTextSize(10);
        t.setTextColor(C_MUTED); t.setLetterSpacing(0.12f);
        t.setSingleLine(true); t.setIncludeFontPadding(false);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        parent.addView(t); return t;
    }

    void buildUi(){
        LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG); root.setPadding(dp(6),dp(6),dp(6),dp(6));

        // --- barra superior: kit (abre lista de kits) + Mais ---
        LinearLayout top=rowOf(root,38);
        TextView brand=new TextView(this); brand.setText("SMC PAD");
        brand.setTextSize(13); brand.setTextColor(C_TEXT); brand.setTypeface(null,android.graphics.Typeface.BOLD);
        brand.setLetterSpacing(0.08f); brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setLayoutParams(new LinearLayout.LayoutParams(dp(76),ViewGroup.LayoutParams.MATCH_PARENT));
        top.addView(brand);
        Button kitBtn=keyBtn(top,"Boombap/Dusty",1f); kitLabel=kitBtn;
        kitBtn.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT); kitBtn.setPadding(dp(8),0,dp(4),0);
        kitBtn.setOnClickListener(v->kitsDialog());
        Button menuBtn=keyBtn(top,"Mais",0.42f);
        menuBtn.setOnClickListener(v->mainMenuDialog());
        Button helpBtn=keyBtn(top,"?",0.3f);
        helpBtn.setTextColor(C_MUTED);
        helpBtn.setOnClickListener(v->helpDialog("principal"));

        // --- transporte: Play Stop REC Trilha | - 92 + ---
        LinearLayout transport=panel(root,0);
        LinearLayout tRow=rowOf(transport,42);
        rightBtns[5]=keyBtn(tRow,"▶ Play",1.05f);
        rightBtns[6]=keyBtn(tRow,"■ Stop",1.0f);
        rightBtns[7]=keyBtn(tRow,"● REC",0.85f);
        trackBtn=keyBtn(tRow,"Trilha",0.95f);
        trackBtn.setOnClickListener(v->openTrackEditor());
        // BPM: so o numero, - e + do lado (sem rotulo BPM comendo largura
        // do Play/Stop; tocar no numero abre o editor e diz que e BPM)
        Button bpmMinus=keyBtn(tRow,"−",0.48f); bpmMinus.setTextSize(18);
        bpmLabel=new TextView(this); bpmLabel.setText("92");
        bpmLabel.setTextSize(19); bpmLabel.setTextColor(C_TEXT); bpmLabel.setTypeface(null,android.graphics.Typeface.BOLD);
        bpmLabel.setGravity(Gravity.CENTER); bpmLabel.setIncludeFontPadding(false);
        bpmLabel.setLayoutParams(new LinearLayout.LayoutParams(dp(40),ViewGroup.LayoutParams.MATCH_PARENT));
        tRow.addView(bpmLabel);
        Button bpmPlus=keyBtn(tRow,"+",0.48f); bpmPlus.setTextSize(18);
        bpmMinus.setOnClickListener(v->{engine.bpm=Math.max(40,engine.bpm-1);refreshLabels();});
        bpmPlus.setOnClickListener(v->{engine.bpm=Math.min(240,engine.bpm+1);refreshLabels();});
        bpmLabel.setOnClickListener(v->editBpm());
        rightBtns[5].setOnClickListener(v->rightButton(5));
        rightBtns[6].setOnClickListener(v->rightButton(6));
        rightBtns[7].setOnClickListener(v->rightButton(7));

        // --- acoes obvias: Biblioteca, Record, quantize (banco vira A/B/C/D
        // segmentado na cabeca dos pads, um toque direto no Banco B) ---
        LinearLayout actions=rowOf(root,36);
        Button loopsBtn=keyBtn(actions,"♪ Loops",0.85f);
        loopsBtn.setTypeface(null,android.graphics.Typeface.BOLD);
        loopsBtn.setOnClickListener(v->loopsDialog(0));
        Button libBtn=keyBtn(actions,"Biblioteca",1.05f);
        libBtn.setOnClickListener(v->openLibrary(0));
        Button samplerBtn=keyBtn(actions,"Sampler",0.95f);
        samplerBtn.setOnClickListener(v->sampler.open());
        Button patternsBtn=keyBtn(actions,"Patterns",0.95f);
        patternsBtn.setOnClickListener(v->patternsDialog());
        Button recScreenBtn=keyBtn(actions,"Gravar",0.85f);
        recScreenBtn.setOnClickListener(v->{ liveOverlay.setVisibility(View.VISIBLE); refreshLiveUi(); });
        Button quantBtn=keyBtn(actions,"Quant 1/16",0.9f); quantLabel=quantBtn;
        quantBtn.setOnClickListener(v->{ engine.quantize=engine.quantize==16?32:engine.quantize==32?8:engine.quantize==8?4:engine.quantize==4?0:16; refreshLabels(); });

        // --- status + conexao, uma linha cada, alinhadas a esquerda ---
        status=new TextView(this); status.setTextSize(11.5f); status.setTextColor(C_MUTED);
        status.setMaxLines(1); status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(17)));
        status.setPadding(dp(2),dp(2),dp(2),0); root.addView(status);
        connLabel=new TextView(this); connLabel.setTextSize(10); connLabel.setTextColor(0xFF6E7482);
        connLabel.setMaxLines(1); connLabel.setSingleLine(true);
        connLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        connLabel.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(14)));
        connLabel.setPadding(dp(2),0,dp(2),0); connLabel.setText("MIDI: —"); root.addView(connLabel);

        // --- rack: 8 knobs do SMC = FX do pad escolhido + Master global ---
        // Toca num pad pra escolher: filtro/reverb/delay/chop/pitch/crush/
        // volume/flanger sao DELE (persistidos banco x pad). Outro pad,
        // outro jogo de valores. Master e o unico geral.
        LinearLayout rack=panel(root,0);
        LinearLayout rackHead=rowOf(rack,30);
        sectionLabel(rackHead,"KNOBS DO SMC");
        fullLevelBtn=keyBtn(rackHead,"FULL LEVEL",1.05f);
        fullLevelBtn.setOnClickListener(v->setFullLevel(!engine.fullVelocity));
        // v2.36: sem botao/pagina Knob A-B (era duplicado, mesmos efeitos).
        // Um rack so; a pilula so MOSTRA o modo do KNOB BANK fisico:
        // A = FX do pad, B = trilha. Quem troca e o botao do SMC.
        knobModePill=new TextView(this); knobModePill.setTextSize(11.5f);
        knobModePill.setTypeface(null,android.graphics.Typeface.BOLD);
        knobModePill.setGravity(Gravity.CENTER); knobModePill.setSingleLine(true);
        LinearLayout.LayoutParams kmp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1.15f);
        kmp.setMargins(dp(2),dp(2),dp(2),dp(2)); knobModePill.setLayoutParams(kmp);
        rackHead.addView(knobModePill);
        rightBtns[2]=null; // modo nao e botao: e o KNOB BANK do hardware
        // Master (so tela) + Equalizar + Copiar EQ/FX de outro pad
        LinearLayout masterRow=rowOf(rack,38);
        addParamCell(masterRow,PARAM_MASTER);
        eqBtn=keyBtn(masterRow,"Equalizar PAD1",1f);
        eqBtn.setTextSize(12.5f); eqBtn.setTypeface(null,android.graphics.Typeface.BOLD);
        eqBtn.setOnClickListener(v->openEq());
        mainCopyBtn=keyBtn(masterRow,"⧉ Copiar EQ/FX",1f);
        mainCopyBtn.setTextSize(12f);
        mainCopyBtn.setOnClickListener(
            v->copyEqFxDialog(engine.currentBank,lastPad));
        mainCopyBtn.setOnLongClickListener(v->{ undoCopyEqFx(); return true; });
        // Ordem FISICA do SMC: fileira de cima (junto ao PAD13) = knobs 7,8;
        // abaixo 5,6; abaixo 3,4; embaixo 1,2. Bank A CC30-37 = FX deste
        // rack; bank B CC38-45 = trilha (mesmos numeros) — ver MidiIn.
        // Arrastar um dial na tela sempre gira o FX (o rack e do pad).
        int[][] knobRows={{6,7},{4,5},{2,3},{0,1}};
        for(int[] kr:knobRows){
            LinearLayout row=rowOf(rack,38);
            for(int k:kr) addParamCell(row,k);
        }

        // --- pads: drum rack grande, grade alinhada ---
        LinearLayout padPanel=panel(root,1f);
        // cabeca dos pads: banco A/B/C/D um toque (B = loops) + pad escolhido
        LinearLayout padHead=rowOf(padPanel,30);
        for(int b=0;b<4;b++){
            final int bb=b;
            Button seg=keyBtn(padHead,"ABCD".substring(b,b+1),0.42f);
            seg.setTextSize(13); seg.setTypeface(null,android.graphics.Typeface.BOLD);
            seg.setOnClickListener(v->setPadBank(bb,""));
            bankSegBtns[b]=seg;
        }
        selPadLabel=new TextView(this);
        selPadLabel.setTextSize(12.5f); selPadLabel.setTextColor(C_TEXT);
        selPadLabel.setTypeface(null,android.graphics.Typeface.BOLD);
        selPadLabel.setSingleLine(true);
        selPadLabel.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        selPadLabel.setGravity(Gravity.CENTER_VERTICAL);
        selPadLabel.setPadding(dp(6),0,dp(2),0);
        selPadLabel.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,2.4f));
        padHead.addView(selPadLabel);
        int[][] padRows={{12,13,14,15},{8,9,10,11},{4,5,6,7},{0,1,2,3}};
        for(int[] row:padRows){
            LinearLayout r=new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL);
            r.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
            for(int pp:row){
                PadView pv=new PadView(this,pp); pads[pp]=pv;
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f);
                lp.setMargins(dp(2),dp(2),dp(2),dp(2));
                pv.setLayoutParams(lp); r.addView(pv);
            }
            padPanel.addView(r);
        }
        // regua de passos (timeline): 16 passos agrupados de 4
        LinearLayout steps=new LinearLayout(this); steps.setOrientation(LinearLayout.HORIZONTAL);
        steps.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stepsLp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(12));
        stepsLp.setMargins(dp(2),dp(4),dp(2),dp(2)); steps.setLayoutParams(stepsLp);
        for(int i=0;i<16;i++){ View d=new View(this);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f);
            lp.setMargins(1,0,i%4==3?dp(6):1,0);
            d.setLayoutParams(lp); d.setBackgroundColor(0xFF33363F); stepDots[i]=d; steps.addView(d); }
        padPanel.addView(steps);

        // --- rodape hardware: BT, kit < >, SHIFT, REPEAT ---
        LinearLayout foot=rowOf(root,38);
        rightBtns[0]=keyBtn(foot,"BT ○",0.8f);
        rightBtns[3]=keyBtn(foot,"< Kit",0.85f);
        rightBtns[4]=keyBtn(foot,"Kit >",0.85f);
        rightBtns[8]=keyBtn(foot,"SHIFT",0.95f);
        rightBtns[9]=keyBtn(foot,"REP 1/16",1.05f);
        for(int i:new int[]{0,3,4,8,9}){
            final int idx=i; rightBtns[i].setOnClickListener(v->rightButton(idx));
        }
        TextView credit=new TextView(this);
        credit.setText("SMC Pad Player v2.41 · @unha.wav");
        credit.setTextSize(9); credit.setTextColor(0xFF5A5F6E);
        credit.setGravity(Gravity.CENTER);
        credit.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,dp(14)));
        root.addView(credit);
        rightBtns[1]=null; // banco = segmentado A/B/C/D na cabeca dos pads

        FrameLayout frame=new FrameLayout(this);
        frame.addView(root);
        stepOverlay=buildStepOverlay();
        stepOverlay.setVisibility(View.GONE);
        frame.addView(stepOverlay);
        kitOverlay=buildKitOverlay();
        kitOverlay.setVisibility(View.GONE);
        frame.addView(kitOverlay);
        liveOverlay=buildLiveOverlay();
        liveOverlay.setVisibility(View.GONE);
        frame.addView(liveOverlay);
        trackOverlay=buildTrackOverlay();
        trackOverlay.setVisibility(View.GONE);
        frame.addView(trackOverlay);
        monitorOverlay=buildMonitorOverlay();
        monitorOverlay.setVisibility(View.GONE);
        frame.addView(monitorOverlay);
        eqOverlay=buildEqOverlay();
        eqOverlay.setVisibility(View.GONE);
        frame.addView(eqOverlay);
        samplerOverlay=sampler.buildOverlay();
        samplerOverlay.setVisibility(View.GONE);
        frame.addView(samplerOverlay);
        // aviso sutil do knob (v2.38): pilula no topo dizendo o que o knob
        // esta mexendo e o valor — aparece ao girar, some sozinha. Nao
        // recebe toque, nao bloqueia nada.
        knobHud=new TextView(this);
        knobHud.setTextSize(13); knobHud.setTextColor(C_TEXT);
        knobHud.setTypeface(null,Typeface.BOLD);
        knobHud.setGravity(Gravity.CENTER);
        knobHud.setSingleLine(true); knobHud.setEllipsize(null);
        knobHud.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,
            android.util.TypedValue.COMPLEX_UNIT_SP);
        knobHud.setPadding(dp(14),dp(7),dp(14),dp(7));
        knobHud.setBackground(pillBg(0xE62B2C33,C_AMBER,16));
        knobHud.setClickable(false); knobHud.setFocusable(false);
        knobHud.setAlpha(0f); knobHud.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams hudLp=new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        hudLp.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
        hudLp.topMargin=dp(8); hudLp.leftMargin=dp(12); hudLp.rightMargin=dp(12);
        knobHud.setLayoutParams(hudLp);
        frame.addView(knobHud);
        setContentView(frame);
        refreshParamLabels();
        refreshLabels();
    }

    // ---------- parametros: FX do pad escolhido + Master global ----------
    // Pad escolhido = ultimo pad tocado (tela ou SMC) no banco atual. Tocar
    // seleciona e toca; segurar seleciona e abre trocar som. Os 8 knobs
    // mostram/mexem nos valores DESSE pad (banco x pad, persistidos);
    // trocar de pad/banco troca o jogo inteiro na tela. Master e global.
    String padDisplayName(int bank,int pad){
        Engine.Sound snd=null;
        try{ snd=(bank==0?engine.bankA:bank==1?engine.bankB:bank==2?engine.bankC:engine.bankD)[pad]; }
        catch(Exception ignored){}
        if(snd!=null&&snd.name!=null&&!snd.name.isEmpty()) return snd.name;
        return bank==0?PAD_ROLES[pad]:bank==1?"Loop":bank==2?(pad<8?"Voz/Chop":"Perc"):"Melodia";
    }
    boolean padHasSound(int bank,int pad){
        try{ return (bank==0?engine.bankA:bank==1?engine.bankB:bank==2?engine.bankC:engine.bankD)[pad]!=null; }
        catch(Exception e){ return false; }
    }
    float selPadVol(){ return engine.padVol[engine.currentBank][lastPad]; }
    float paramValue(int k){
        if(k==PARAM_MASTER) return engine.masterVol;
        if(k==KNOB_VOLUME) return selPadVol()/PAD_VOL_MAX;
        return engine.padFx[engine.currentBank][lastPad][k];
    }
    void setParamValue(int k,float v){
        v=clamp01(v);
        if(k==PARAM_MASTER){ engine.masterVol=v; saveVolumes(); return; }
        if(k==KNOB_VOLUME){
            engine.padVol[engine.currentBank][lastPad]=v*PAD_VOL_MAX;
            saveVolumes();
            if(pads[lastPad]!=null)pads[lastPad].postInvalidate();
            refreshSelPadLabel();
            return;
        }
        // FX do pad escolhido, salvo na hora (banco x pad)
        engine.padFx[engine.currentBank][lastPad][k]=v;
        savePadFx(engine.currentBank,lastPad);
        if(pads[lastPad]!=null)pads[lastPad].postInvalidate(); // selo FX
    }
    // ---------- FX por pad: persistencia (v2.34) ----------
    void loadPadFxAll(){
        android.content.SharedPreferences p=getSharedPreferences("padfx",MODE_PRIVATE);
        for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++){
            String v=p.getString("fx_"+b+"_"+pd,null);
            if(v==null) continue; // sem registro = seco (padrao), nao herda nada
            try{
                String[] f=v.split(",");
                for(int k=0;k<8&&k<f.length;k++)
                    if(k!=KNOB_VOLUME&&!f[k].isEmpty())
                        engine.padFx[b][pd][k]=clamp01(Float.parseFloat(f[k]));
            }catch(Exception ignored){}
        }
        engine.snapPadFx();
    }
    void savePadFx(int bank,int pad){
        StringBuilder sb=new StringBuilder();
        for(int k=0;k<8;k++){ if(k>0)sb.append(',');
            sb.append(engine.padFx[bank][pad][k]); }
        getSharedPreferences("padfx",MODE_PRIVATE).edit()
            .putString("fx_"+bank+"_"+pad,sb.toString()).apply();
    }
    void saveAllPadFx(){
        android.content.SharedPreferences.Editor ed=
            getSharedPreferences("padfx",MODE_PRIVATE).edit();
        for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++){
            StringBuilder sb=new StringBuilder();
            for(int k=0;k<8;k++){ if(k>0)sb.append(',');
                sb.append(engine.padFx[b][pd][k]); }
            ed.putString("fx_"+b+"_"+pd,sb.toString());
        }
        ed.apply();
    }
    /** Rotulo com o NUMERO fisico do knob: "7 Volume", "1 Filtro DJ"... */
    String paramName(int k){
        if(k==PARAM_MASTER) return "Master";
        return (k+1)+" "+FX_NAMES[k];
    }
    static String fmtHz(double hz){
        if(hz>=10000) return String.format(Locale.US,"%.0f kHz",hz/1000).replace('.',',');
        if(hz>=1000) return String.format(Locale.US,"%.1f kHz",hz/1000).replace('.',',');
        return Math.round(hz)+" Hz";
    }
    /** Filtro DJ do pad escolhido (knob 1): tipo de corte + frequencia. */
    String filterDisplay(){
        float f=engine.padFx[engine.currentBank][lastPad][0];
        int t=Engine.djFilterType(f);
        if(t==0) return "Aberto · centro";
        return (t<0?"Low pass · ":"High pass · ")+fmtHz(Engine.djFilterCutoffHz(f));
    }
    String paramDisplay(int k){
        if(k==0) return filterDisplay();
        if(k==KNOB_VOLUME) return "PAD"+(lastPad+1)+" · "+Math.round(selPadVol()*100)+"%";
        if(k==4){ int st=Math.round((paramValue(k)-0.5f)*24f);
            return st==0?"original":(st>0?"+":"")+st+" semitons"; }
        return Math.round(paramValue(k)*100)+"%";
    }
    String selPadTag(){
        return "ABCD".charAt(engine.currentBank)+"·PAD"+(lastPad+1)+" "
            +padDisplayName(engine.currentBank,lastPad);
    }
    /** Frase completa pro status ao girar o knob fisico / arrastar na tela. */
    String paramStatus(int k){
        if(k==0){
            float f=engine.padFx[engine.currentBank][lastPad][0];
            int t=Engine.djFilterType(f);
            if(t==0) return "Knob 1 · Filtro do "+selPadTag()
                +" aberto (centro) — esquerda corta agudos, direita corta graves";
            return "Knob 1 · Filtro do "+selPadTag()+" — "
                +(t<0?"Low pass (corta agudos)":"High pass (corta graves)")
                +" · "+fmtHz(Engine.djFilterCutoffHz(f))+" (so este pad)";
        }
        if(k==KNOB_VOLUME) return "Knob 7 · Volume do "+selPadTag()
            +" · "+Math.round(selPadVol()*100)+"%";
        if(k==PARAM_MASTER) return "Master (geral) "+paramDisplay(k);
        String send=(k==1||k==2)?" (send deste pad)":" (so este pad)";
        return "Knob "+(k+1)+" · "+FX_NAMES[k]+" do "+selPadTag()
            +" · "+paramDisplay(k)+send;
    }
    /** Destaca na tela o knob que esta girando (fisico ou toque): celula
     *  ambar + LED do dial, apaga sozinho depois de ~1s parado. */
    void flashKnob(int k){
        final long until=System.currentTimeMillis()+1000;
        activeKnob=k; activeKnobUntil=until;
        ui.post(()->{
            for(int i=0;i<9;i++){
                boolean on=i==k;
                if(paramCells[i]!=null) paramCells[i].setBackground(on
                    ?pillBg(0xFF3A3122,C_AMBER,6):null);
                if(paramLabels[i]!=null) paramLabels[i].setTextColor(on?C_AMBER:C_TEXT);
                if(paramValues[i]!=null) paramValues[i].setTextColor(
                    on?C_AMBER:i==0?C_ACCENT:C_MUTED);
                if(knobs[i]!=null) knobs[i].invalidate();
            }
            ui.postDelayed(()->{
                if(activeKnobUntil>System.currentTimeMillis()) return;
                activeKnob=-1;
                for(int i=0;i<9;i++){
                    if(paramCells[i]!=null) paramCells[i].setBackground(null);
                    if(paramLabels[i]!=null) paramLabels[i].setTextColor(C_TEXT);
                    if(paramValues[i]!=null) paramValues[i].setTextColor(i==0?C_ACCENT:C_MUTED);
                    if(knobs[i]!=null) knobs[i].invalidate();
                }
            },1050);
        });
    }
    /** Celula do knob: dial com indicador/LED + numero/nome em cima e
     *  valor embaixo ("7 Volume" / "PAD13 · 100%"). */
    void addParamCell(LinearLayout row,int k){
        LinearLayout cell=new LinearLayout(this); cell.setOrientation(LinearLayout.HORIZONTAL);
        cell.setGravity(Gravity.CENTER_VERTICAL);
        cell.setPadding(dp(3),dp(1),dp(3),dp(1));
        cell.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f));
        paramCells[k]=cell;
        ParamSliderView sv=new ParamSliderView(this,k); knobs[k]=sv;
        LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(dp(36),ViewGroup.LayoutParams.MATCH_PARENT);
        sv.setLayoutParams(slp);
        cell.addView(sv);
        LinearLayout texts=new LinearLayout(this); texts.setOrientation(LinearLayout.VERTICAL);
        texts.setGravity(Gravity.CENTER_VERTICAL);
        texts.setPadding(dp(5),0,0,0);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f));
        TextView lab=new TextView(this); lab.setTextSize(11.5f); lab.setTextColor(C_TEXT);
        lab.setTypeface(null,android.graphics.Typeface.BOLD);
        lab.setSingleLine(true); lab.setIncludeFontPadding(false);
        lab.setEllipsize(android.text.TextUtils.TruncateAt.END);
        paramLabels[k]=lab; texts.addView(lab);
        TextView val=new TextView(this); val.setTextSize(10.5f);
        val.setTextColor(k==0?C_ACCENT:C_MUTED);
        val.setSingleLine(true); val.setIncludeFontPadding(false);
        val.setEllipsize(android.text.TextUtils.TruncateAt.END);
        paramValues[k]=val; texts.addView(val);
        cell.addView(texts);
        row.addView(cell);
    }
    void refreshSelPadLabel(){
        // Selecao vale ja pro audio (pressao performa este pad), sem
        // esperar a fila da tela.
        engine.selectedBank=engine.currentBank;
        engine.selectedPad=lastPad;
        ui.post(()->{
            int bank=engine.currentBank;
            if(selPadLabel!=null){
                String txt="ABCD".charAt(bank)+"·PAD"+(lastPad+1)+" "
                    +padDisplayName(bank,lastPad)
                    +(padHasSound(bank,lastPad)?"":" (vazio)")
                    +" · vol "+Math.round(selPadVol()*100)+"%"
                    +(engine.fxModified(bank,lastPad)?" · FX ●":" · FX seco");
                selPadLabel.setText(txt);
            }
            for(int b=0;b<4;b++) if(bankSegBtns[b]!=null) styleLight(bankSegBtns[b],b==bank);
            if(eqBtn!=null) eqBtn.setText("Equalizar PAD"+(lastPad+1)
                +(engine.eqModified(bank,lastPad)?" ●":""));
            // Os 8 knobs mostram os valores DESTE pad (Master nao muda)
            for(int k=0;k<9;k++){
                if(paramLabels[k]!=null)paramLabels[k].setText(paramName(k));
                if(paramValues[k]!=null)paramValues[k].setText(paramDisplay(k));
                if(knobs[k]!=null)knobs[k].invalidate();
            }
            for(int i=0;i<16;i++) if(pads[i]!=null)pads[i].invalidate();
        });
    }
    void setFullLevel(boolean on){
        engine.fullVelocity=on;
        getSharedPreferences("pads",MODE_PRIVATE).edit().putBoolean("fullVelocity",on).apply();
        refreshFullLevelBtn();
        setStatus(on?"FULL LEVEL ligado: todo pad toca em velocity maxima, independente da forca"
                    :"FULL LEVEL desligado: dinamica do toque (curva sensivel, toque leve continua audivel)");
    }
    void refreshFullLevelBtn(){
        ui.post(()->{
            if(fullLevelBtn==null)return;
            boolean on=engine.fullVelocity;
            fullLevelBtn.setText(on?"FULL LEVEL ●":"FULL LEVEL ○");
            if(on){ fullLevelBtn.setBackground(pillState(C_GREEN,0xFF3B8A4B,C_GREEN,6));
                fullLevelBtn.setTextColor(0xFFFFFFFF); }
            else styleLight(fullLevelBtn,false);
        });
    }
    void refreshParamLabels(){
        ui.post(()->{
            for(int k=0;k<9;k++){
                if(paramLabels[k]!=null)paramLabels[k].setText(paramName(k));
                if(paramValues[k]!=null)paramValues[k].setText(paramDisplay(k));
                if(knobs[k]!=null)knobs[k].invalidate();
            }
        });
        refreshSelPadLabel();
        refreshFullLevelBtn();
    }
    void saveVolumes(){
        android.content.SharedPreferences.Editor ed=getSharedPreferences("pads",MODE_PRIVATE).edit();
        ed.putFloat("volMaster",engine.masterVol);
        for(int b=0;b<4;b++)for(int i=0;i<16;i++)
            ed.putFloat("padVol"+b+"_"+i,engine.padVol[b][i]);
        ed.apply();
    }
    void loadVolumes(){
        android.content.SharedPreferences p=getSharedPreferences("pads",MODE_PRIVATE);
        engine.masterVol=p.getFloat("volMaster",0.9f);
        // v2.31: volume de fileira/Loops/Metro/Preview antigos sao ignorados
        // de proposito (fileira zerada = pad mudo invisivel). Metro/preview
        // voltam ao nivel fixo; pad comeca em 100% salvo ajuste por pad.
        engine.metroVol=0.7f; engine.previewVol=0.9f;
        for(int b=0;b<4;b++)for(int i=0;i<16;i++)
            engine.padVol[b][i]=clamp(p.getFloat("padVol"+b+"_"+i,1f),0f,PAD_VOL_MAX);
    }

    // ---------- EQ por pad (v2.33, estilo EQ Eight) ----------
    // 8 bandas por banco x pad, persistidas. O knob 1 e o filtro DJ do
    // pad selecionado (v2.34); o EQ e a correcao fina do mesmo pad.
    void loadEqAll(){
        android.content.SharedPreferences p=getSharedPreferences("padeq",MODE_PRIVATE);
        for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++){
            for(int i=0;i<Engine.EQ_BANDS;i++){
                String v=p.getString("eq_"+b+"_"+pd+"_"+i,null);
                if(v==null) continue;
                try{
                    String[] f=v.split(",");
                    engine.eqType[b][pd][i]=Math.max(0,Math.min(5,Integer.parseInt(f[0])));
                    engine.eqFreq[b][pd][i]=clamp(Float.parseFloat(f[1]),20f,20000f);
                    engine.eqGainDb[b][pd][i]=clamp(Float.parseFloat(f[2]),-15f,15f);
                    engine.eqQ[b][pd][i]=clamp(Float.parseFloat(f[3]),0.1f,18f);
                    engine.eqOn[b][pd][i]=!"0".equals(f[4]);
                }catch(Exception ignored){}
            }
            engine.recomputeEq(b,pd);
        }
    }
    void saveEq(int bank,int pad){
        android.content.SharedPreferences.Editor ed=
            getSharedPreferences("padeq",MODE_PRIVATE).edit();
        for(int i=0;i<Engine.EQ_BANDS;i++)
            ed.putString("eq_"+bank+"_"+pad+"_"+i,
                engine.eqType[bank][pad][i]+","+engine.eqFreq[bank][pad][i]+","
                +engine.eqGainDb[bank][pad][i]+","+engine.eqQ[bank][pad][i]+","
                +(engine.eqOn[bank][pad][i]?"1":"0"));
        ed.apply();
    }
    /** Ajuda sob demanda: o "?" discreto abre a explicacao da tela.
     *  A interface em si fica limpa, sem texto explicativo fixo. */
    void helpDialog(String topic){
        String title, body;
        if(topic.equals("gravar")){
            title="Gravar — ajuda";
            body="A grade é a track: cada linha é um pad (P16 em cima, P1 embaixo), "
                +"cada coluna é uma subdivisão do compasso na grade escolhida. Casa acesa azul = nota gravada.\n\n"
                +"• Toca numa casa pra ligar/apagar a nota.\n"
                +"• Tocar num pad (SMC, pads mini ou nome da linha) acende a LINHA inteira dele por ~1 s — dá pra ver onde caiu sem procurar, antes de gravar ou gravando. Nota na linha acesa vira âmbar.\n"
                +"• COMPASSOS: nasce 1 compasso repetindo sozinho. ＋ Novo compasso cria o próximo no fim e pergunta: copiar o compasso que você está vendo ou começar do zero. O novo nasce selecionado e repetindo sozinho pra você montar ele com os pads — mexer nele NÃO muda os outros, cada compasso é independente (pattern 1 uma bateria, pattern 2 outra). Segura o botão Compasso X de Y pra repetir só ele ou voltar pra sequência toda. Em Loop − / N compassos / ＋ você escolhe quantos compassos a sequência tem (1–8, qualquer número); aumentar também pergunta copiar ou zero.\n"
                +"• Grade 1/4, 1/8, 1/16, 1/32: resolução das colunas e do encaixe ao gravar — 1/32 é pra hihat detalhado, o zoom acompanha. A régua é compasso.tempo.subdivisão (1.1, 1.2…), tipo Ableton. Nota fora da grade aparece como marquinha âmbar na coluna. Arrastar a grade ou a régua rola pros lados (no zoom 1× troca de compasso; aproximado, rola dentro e continua pro próximo) e pra cima/baixo rola as linhas. Toque curto liga/apaga a casa.\n"
                +"• KNOB BANK do SMC é o modo dos knobs: A = FX do pad, B = TRILHA (1 zoom, 2 ↔, 3 ↕ linhas, 4 compasso, 5 BPM, 6 swing, 7 master, 8 compassos do loop), em qualquer tela. A faixa acima da grade mostra o modo e onde a janela está; tocar nela alterna o zoom e segurar volta pra 1×.\n"
                +"• Toca no nome da linha pra selecionar e ouvir o pad; segura a linha pra apagar o pad no loop todo; arrasta a linha pro lado pra apagar só neste compasso.\n"
                +"• ◀ ▶ (tela ou setas do SMC) muda o compasso que a grade mostra (o botão diz quantas notas ele tem). Toca no meio (Compasso X de Y) pra fixar ou seguir o que está tocando; segura pra repetir só aquele compasso. Editando casas, você mexe no compasso mostrado; gravando com os pads, a nota entra no compasso que está tocando — pra gravar num compasso específico, segura o botão pra ele repetir sozinho.\n"
                +"• SHIFT + seta, ou os botões âmbar Copiar pro anterior/próximo, copia o compasso pro vizinho (do último, o loop cresce um compasso). Na Trilha deitada tem Copiar compasso + Colar no compasso escolhido e Duplicar pro próximo — a fonte é a do rótulo, congelada, não o compasso que está tocando.\n"
                +"• Trilha (deitada): casas grandes com Aproximar/Afastar; rolar pros lados é arrastar a régua, arrastar com 2 dedos em qualquer lugar, ou knob 2 no KNOB BANK B (rolar na mão desliga o Seguir agulha, pra janela não voltar sozinha); arrastar os nomes rola as linhas. ＋ Novo compasso e Compassos: N funcionam igual aqui. A régua de cima mostra o loop inteiro com o trecho que repete (loop brace, igual Ableton): arrasta as pontas âmbar pra escolher de onde até onde toca, arrasta o meio pra mover o trecho, desenha um trecho novo arrastando fora dele, 2 toques volta pro loop inteiro. A agulha anda contínua, sincronizada ao áudio.\n"
                +"• Girar qualquer knob mostra uma pílula no topo dizendo o que ele mexe e o valor (ex.: Knob 5 · BPM 98) — some sozinha.\n"
                +"• Humanizar P… (Trilha): varia a velocity da linha selecionada (hihat) com acento musical + sorteio, pra não soar robótico; o swing continua por cima. Tocar de novo re-sorteia, segurar escolhe leve/médio/forte, ↩ Desfazer volta.\n"
                +"• A faixa fina de números embaixo da grade são os pads mini: toca pra tocar/gravar sem sair da tela.\n"
                +"• ● Gravar novo apaga e grava do zero (com contagem); ● Gravar por cima soma notas sem apagar.\n"
                +"• 🧹 Apagar: tocar num pad apaga as notas dele no compasso atual.\n"
                +"• No tempo encaixa as notas na grade. ↩ Desfazer volta a última mudança.\n"
                +"• ☰ Mais: tamanho do loop, metrônomo, swing, encaixe, mute/solo, limpar, exportar WAV.";
        }else if(topic.equals("eq")){
            title="EQ — ajuda";
            body="EQ de 8 bandas do pad selecionado (cada banco/pad tem o seu, salvo no aparelho).\n\n"
                +"• Arrasta um ponto da curva: ↔ frequência, ↕ ganho. 2 toques no ponto zera o ganho.\n"
                +"• Toque simples no botão/luzinha 1–8 liga/desliga a banda (● ligada, ○ desligada) e seleciona ela — não precisa segurar nem usar knob um por um.\n"
                +"• ⧉ Copiar de outro pad: copia EQ + FX (ou só EQ / só FX, com volume) de qualquer banco/pad pra este. ↩ Desfazer cópia volta ao que era.\n"
                +"• Tipo troca o formato da banda: Low cut, Low shelf, Bell, High shelf, High cut, Notch. "
                +"Padrão: banda 1 low cut, banda 8 high cut, meios bell/shelf — mas qualquer banda pode virar qualquer formato.\n"
                +"• Q −/+ : largura da banda (Q alto = estreita e cirúrgica, Q baixo = larga e musical).\n\n"
                +"Knobs físicos no KNOB BANK A (FX) com esta tela aberta mexem na banda selecionada; no B viram trilha (zoom/compasso/BPM), como em qualquer tela:\n"
                +"• Knob 1 = frequência · Knob 2 = ganho (em corte/notch vira Q) · Knob 3 = Q\n"
                +"• Knob 4 = escolhe a banda · Knob 5 = formato · Knob 6 = liga/desliga a banda\n"
                +"• Knob 7 = volume do pad · Knob 8 = master\n\n"
                +"O knob 1 fora daqui é o filtro DJ do pad selecionado (só ele). "
                +"O EQ é a correção fina do mesmo pad — um não substitui o outro. "
                +"Selo EQ no pad = ele tem equalização própria.";
        }else if(topic.equals("sampler")){
            title="Sampler — ajuda";
            body="Carrega um áudio do aparelho (wav/mp3/flac/ogg/m4a, até 4:00), "
                +"ele é cortado em 16 fatias iguais e mapeado nos pads do banco escolhido "
                +"(padrão Banco C, pra não pisar na bateria).\n\n"
                +"• Banco A/B/C/D: tocar num banco aplica as 16 fatias nos pads dele "
                +"(pede confirmação se o banco estiver ocupado). ● = fatias aplicadas, "
                +"○ = escolhidas mas fora dos pads (ex.: trocou de kit) — toca no banco pra reaplicar.\n"
                +"• Tocar: pads do SMC e pads da tela tocam a fatia na hora, sem quantize. "
                +"Segurar um pad da tela só seleciona, sem tocar. Tocar numa fatia da waveform também toca.\n"
                +"• Cortes: arrasta as linhas brancas da waveform pra ajustar cada corte; "
                +"as linhas âmbar das pontas escolhem o trecho. Ao soltar, a fatia toca pra conferir de ouvido. "
                +"16 iguais redistribui o trecho em partes iguais. Zoom +/− aproxima, arrastar a waveform rola, "
                +"2 toques numa fatia aproxima nela (2 toques de novo volta pra ver tudo).\n"
                +"• Pitch por pad: botões Pitch −/+ em semitons (−12 a +12), ou knob 5 do SMC "
                +"(KNOB BANK A) no pad selecionado — é o mesmo FX de pitch do rack, salvo por banco/pad. "
                +"Todos ● faz o ajuste valer pros 16 pads de uma vez; Zerar volta ao original. "
                +"Pitch aqui é estilo tape: sobe o tom e encurta a fatia (time-stretch sem mudar o tom fica pra próxima etapa).\n"
                +"• ▶ Ouvir tudo toca o áudio inteiro com a agulha na waveform.\n"
                +"• Tirar voz (centro) / Tirar baixo (HP): filtro rápido em tempo real nas 16 fatias e no Ouvir tudo, sem copiar nem apagar o áudio — desligar volta o original, e o projeto guarda os botões. Tirar voz é cancelamento de centro: sai tudo que está igual nos dois lados (voz, mas também baixo, kick e snare centrados) e fica o que está aberto (reverb da voz, coro, sample estéreo). Áudio mono não tem centro pra cancelar: não muda nada. Tirar baixo é high-pass de 180 Hz: corta o grave do baixo/kick, mas não separa baixo de outro som grave.\n"
                +"• Isso NÃO é separação de stems: tirar só a voz (ou só o baixo) de verdade pede um modelo tipo Demucs/MDX rodando offline — modelo de dezenas a centenas de MB, runtime de IA no aparelho e minutos de processamento por música, com calor e bateria. Não está neste app e não vou prometer que roda bem no celular; o caminho certo hoje é separar no PC e carregar o stem aqui como áudio.\n"
                +"• Pra gravar os chops no loop, aplica no Banco A e grava na tela Gravar/Trilha "
                +"(o loop grava o Banco A). Nos outros bancos os chops tocam por cima. "
                +"No Banco B, fora desta tela, cada fatia vira loop liga/desliga no compasso, como qualquer som do B.\n"
                +"• Salvar: em Mais > Projetos, o projeto guarda o áudio, os cortes, o banco e o pitch de cada pad. "
                +"Carregar o projeto traz as fatias de volta nos pads.";
        }else{
            title="Ajuda";
            body="Knobs do SMC na posição física (fileira de cima junto ao PAD13 = 7,8; depois 5,6; 3,4; embaixo 1,2):\n"
                +"1 Filtro · 2 Reverb · 3 Delay · 4 Chop · 5 Pitch · 6 Crush · 7 Volume · 8 Flanger.\n"
                +"Girar um knob físico destaca ele na tela. Arrastar o dial na tela ↕ também gira; 2 toques volta ao padrão.\n\n"
                +"• OS EFEITOS SÃO DO PAD: toca num pad pra selecionar (e tocar) e os knobs mostram/mexem nos valores DELE. "
                +"Cada banco/pad guarda o seu jogo, salvo no aparelho — limpar um pad com filtro não suja o próximo. "
                +"Selo FX no pad = ele tem efeito próprio. Em Mais dá pra zerar o FX do pad escolhido.\n"
                +"• Knob 1 Filtro do pad: centro aberto; esquerda Low pass (corta agudos), direita High pass (corta graves), "
                +"com tipo e Hz na tela. Pitch mostra semitons.\n"
                +"• Reverb e Delay são SEND por pad: o knob diz quanto daquele pad entra num retorno compartilhado "
                +"(um quarto só, delay no tempo do BPM) e a cauda continua depois do hit. Os outros são insert: só o pad.\n"
                +"• Master é o único geral. Equalizar abre o EQ de 8 bandas do pad selecionado (toque simples no botão da banda liga/desliga ela).\n"
                +"• ⧉ Copiar de outro pad (aqui ou no EQ): copia EQ + FX, só EQ ou só FX de qualquer pad pro selecionado; desfazível (segurar o ⧉ aqui, ou ↩ no EQ).\n"
                +"• Gravar/Trilha: nasce 1 compasso repetindo; ＋ Novo compasso cria outro copiando o atual ou do zero, cada um independente (1–8 compassos, você escolhe quantos). Grade 1/4–1/32, régua compasso.tempo tipo Ableton; arrastar a grade/régua ou knob 2 no KNOB BANK B rola pros lados. Na Trilha, a régua de cima tem o loop brace: arrasta as pontas âmbar pra repetir só um trecho (2 toques = loop inteiro). Girar knob mostra pílula no topo com o que ele mexe e o valor.\n"
                +"• A/B/C/D troca o banco: A bateria, B loops, C voz/chop, D melodia. "
                +"No SMC, PAD BANK troca e a tela acompanha no primeiro pad apertado.\n"
                +"• KNOB BANK é o modo dos knobs: A = FX do pad selecionado, B = TRILHA (1 zoom, 2 ↔, 3 ↕, 4 compasso, 5 BPM, 6 swing, 7 master, 8 compassos do loop) em qualquer tela. A pilula KNOBS: FX/TRILHA mostra o modo; não tem página duplicada na tela.\n"
                +"• Patterns (botão na principal): biblioteca boom bap simples, só kick+snare+hihat nos lugares que casam — aplica num toque no compasso que você está vendo, com o swing do pattern, e você incrementa o resto nos pads/Gravar. Se o compasso já tem hit teu, ele pergunta antes: substituir só esse compasso ou somar por cima sem apagar nada (↩ Undo volta). Os grooves antigos de kit inteiro estão no fim da lista.\n"
                +"• FULL LEVEL: todo pad toca em velocity máxima.\n"
                +"• ♪ Loops (botão na principal): Cordas + Baixo são pares de stems SEPARADOS no mesmo tom/BPM (melodia num pad, baixo no pad vizinho do Banco B — tune/filtro de cada um é independente, sem precisar fazer baixo no Ableton); aba Banco B mostra os 16 pads de loop atuais; aba Meus loops junta os loops do teu zip e os salvos, com busca. Toca pra ouvir, Chopar manda pro Sampler. As cordas são CC0 (VSCO-2 CE), uso livre.\n"
                +"• Gravar abre a track (grade de notas). Biblioteca troca sons/kits. Quant encaixa o toque na grade.\n"
                +"• Luz dos pads do SMC: apaga em repouso e acende na cor escolhida ao tocar (troca em Mais).";
        }
        TextView tv=new TextView(this); tv.setText(body); tv.setTextSize(14.5f);
        tv.setTextColor(C_TEXT); tv.setPadding(dp(18),dp(12),dp(18),dp(12));
        tv.setLineSpacing(0,1.15f);
        ScrollView sc=new ScrollView(this); sc.addView(tv);
        sc.setBackgroundColor(C_PANEL);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(title).setView(sc)
            .setPositiveButton("Fechar",null).create();
        showDarkDialog(dlg);
    }
    void openEq(){
        eqBank=engine.currentBank; eqPad=lastPad;
        eqOverlay.setVisibility(View.VISIBLE);
        refreshEqUi();
        setStatus("EQ do PAD"+(eqPad+1)+" — arrasta os pontos da curva");
    }
    String eqBandText(){
        int i=eqBand;
        return "Banda "+(i+1)+" · "+Engine.EQ_TYPE_NAMES[engine.eqType[eqBank][eqPad][i]]
            +" · "+fmtHz(engine.eqFreq[eqBank][eqPad][i])
            +" · "+String.format(Locale.US,"%+.1f dB",engine.eqGainDb[eqBank][eqPad][i]).replace('.',',')
            +" · Q "+String.format(Locale.US,"%.2f",engine.eqQ[eqBank][eqPad][i]).replace('.',',')
            +(engine.eqOn[eqBank][eqPad][i]?"":" · DESLIGADA");
    }
    void refreshEqUi(){
        ui.post(()->{
            if(eqTitle!=null) eqTitle.setText("EQ · "+"ABCD".charAt(eqBank)
                +"·PAD"+(eqPad+1)+" "+padDisplayName(eqBank,eqPad)
                +(engine.eqModified(eqBank,eqPad)?" ●":""));
            if(eqBandInfo!=null) eqBandInfo.setText(eqBandText());
            if(eqTypeBtn!=null) eqTypeBtn.setText("Tipo: "
                +Engine.EQ_TYPE_NAMES[engine.eqType[eqBank][eqPad][eqBand]]);
            if(eqOnBtn!=null){ boolean on=engine.eqOn[eqBank][eqPad][eqBand];
                eqOnBtn.setText(on?"Banda ligada ●":"Banda desligada ○");
                styleLight(eqOnBtn,on); }
            for(int i=0;i<8;i++) if(eqBandBtns[i]!=null){
                // luzinha da banda: ● ligada, ○ desligada (toque alterna)
                boolean on=engine.eqOn[eqBank][eqPad][i];
                eqBandBtns[i].setText((i+1)+(on?" ●":" ○"));
                styleLight(eqBandBtns[i],i==eqBand);
                eqBandBtns[i].setAlpha(on?1f:0.55f);
                if(!on) eqBandBtns[i].setTextColor(0xFF6E7482);
                else if(i!=eqBand) eqBandBtns[i].setTextColor(C_PAD_LIT);
            }
            if(eqView!=null) eqView.invalidate();
        });
        refreshCopyUndoBtn();
        refreshSelPadLabel();
    }
    /** Mudanca de parametro do EQ: recalcula biquads ja (audio ao vivo) e
     *  salva quando o gesto termina (save=true). */
    void eqChanged(boolean save){
        engine.recomputeEq(eqBank,eqPad);
        if(save) saveEq(eqBank,eqPad);
        refreshEqUi();
    }
    // ---------- copiar EQ/FX de um pad pra outro (v2.35) ----------
    String padTag(int bank,int pad){
        return "ABCD".charAt(bank)+"·PAD"+(pad+1)+" "+padDisplayName(bank,pad);
    }
    void refreshCopyUndoBtn(){
        if(eqUndoCopyBtn!=null){
            eqUndoCopyBtn.setEnabled(hasCopyUndo);
            eqUndoCopyBtn.setAlpha(hasCopyUndo?1f:0.45f);
        }
    }
    /** Escolhe a origem (qualquer banco/pad) e o que copiar: EQ+FX, so
     *  EQ ou so FX. Tocar na origem copia na hora pro pad destino;
     *  desfazer volta o destino ao estado de antes. */
    void copyEqFxDialog(final int destBank,final int destPad){
        final int[] srcBank={destBank}, mode={0}; // 0 EQ+FX, 1 so EQ, 2 so FX
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(C_BG); box.setPadding(dp(12),dp(10),dp(12),dp(10));
        TextView title=new TextView(this);
        title.setText("Copiar pra "+padTag(destBank,destPad));
        title.setTextSize(16); title.setTextColor(C_TEXT);
        title.setTypeface(null,android.graphics.Typeface.BOLD);
        box.addView(title);
        TextView sub=new TextView(this);
        sub.setText("Escolhe o que copiar e toca no pad de origem. FX inclui o volume do pad.");
        sub.setTextSize(12); sub.setTextColor(C_MUTED);
        sub.setPadding(0,dp(2),0,dp(4)); box.addView(sub);
        LinearLayout modeRow=rowOf(box,40);
        String[] modeNames={"EQ + FX","Só EQ","Só FX"};
        final Button[] modeBtns=new Button[3];
        LinearLayout bankRow=rowOf(box,38);
        final Button[] bankBtns=new Button[4];
        final Button[] srcBtns=new Button[16];
        final AlertDialog[] dlg={null};
        final Runnable[] refresh={null};
        refresh[0]=()->{
            for(int i=0;i<3;i++) styleLight(modeBtns[i],mode[0]==i);
            for(int b=0;b<4;b++) styleLight(bankBtns[b],srcBank[0]==b);
            for(int pd=0;pd<16;pd++){
                if(srcBtns[pd]==null)continue;
                boolean dest=srcBank[0]==destBank&&pd==destPad;
                boolean fxOn=engine.fxModified(srcBank[0],pd)
                    ||Math.abs(engine.padVol[srcBank[0]][pd]-1f)>0.01f;
                srcBtns[pd].setText("P"+(pd+1)+" "+padDisplayName(srcBank[0],pd)
                    +"\n"+(dest?"(destino)"
                        :(engine.eqModified(srcBank[0],pd)?"EQ●":"EQ○")
                         +" "+(fxOn?"FX●":"FX○")));
                srcBtns[pd].setEnabled(!dest);
                srcBtns[pd].setAlpha(dest?0.45f:1f);
                styleLight(srcBtns[pd],false);
                if(!dest&&(engine.eqModified(srcBank[0],pd)||fxOn))
                    srcBtns[pd].setTextColor(C_PAD_LIT);
            }
        };
        for(int i=0;i<3;i++){
            final int mi=i;
            modeBtns[i]=keyBtn(modeRow,modeNames[i],1f); modeBtns[i].setTextSize(13);
            modeBtns[i].setOnClickListener(v->{ mode[0]=mi; refresh[0].run(); });
        }
        for(int b=0;b<4;b++){
            final int bb=b;
            bankBtns[b]=keyBtn(bankRow,"Banco "+"ABCD".charAt(b),1f);
            bankBtns[b].setTextSize(12.5f);
            bankBtns[b].setOnClickListener(v->{ srcBank[0]=bb; refresh[0].run(); });
        }
        int[][] rows={{12,13,14,15},{8,9,10,11},{4,5,6,7},{0,1,2,3}};
        for(int[] row:rows){
            LinearLayout r=rowOf(box,52);
            for(int pd:row){
                final int pp=pd;
                Button b=keyBtn(r,"P"+(pd+1),1f);
                b.setTextSize(11); b.setSingleLine(false); b.setMaxLines(2);
                b.setGravity(Gravity.CENTER);
                srcBtns[pd]=b;
                b.setOnClickListener(v->{
                    if(dlg[0]!=null)dlg[0].dismiss();
                    doCopyEqFx(srcBank[0],pp,destBank,destPad,mode[0]);
                });
            }
        }
        refresh[0].run();
        dlg[0]=new AlertDialog.Builder(this).setView(box)
            .setNegativeButton("Cancelar",null).show();
    }
    void doCopyEqFx(int srcBank,int srcPad,int destBank,int destPad,int mode){
        // snapshot do destino pra desfazer (EQ+FX+volume, seja qual for o modo)
        undoCopyBank=destBank; undoCopyPad=destPad; undoCopyMode=mode;
        System.arraycopy(engine.eqType[destBank][destPad],0,undoEqType,0,8);
        System.arraycopy(engine.eqFreq[destBank][destPad],0,undoEqFreq,0,8);
        System.arraycopy(engine.eqGainDb[destBank][destPad],0,undoEqGain,0,8);
        System.arraycopy(engine.eqQ[destBank][destPad],0,undoEqQ,0,8);
        System.arraycopy(engine.eqOn[destBank][destPad],0,undoEqOn,0,8);
        System.arraycopy(engine.padFx[destBank][destPad],0,undoFx,0,8);
        undoPadVol=engine.padVol[destBank][destPad];
        String what=mode==0?"EQ + FX":mode==1?"Só o EQ":"Só o FX (com volume)";
        undoCopyLabel=what+" de "+padTag(srcBank,srcPad)
            +" copiado pra "+padTag(destBank,destPad);
        if(mode!=2){ // EQ
            System.arraycopy(engine.eqType[srcBank][srcPad],0,engine.eqType[destBank][destPad],0,8);
            System.arraycopy(engine.eqFreq[srcBank][srcPad],0,engine.eqFreq[destBank][destPad],0,8);
            System.arraycopy(engine.eqGainDb[srcBank][srcPad],0,engine.eqGainDb[destBank][destPad],0,8);
            System.arraycopy(engine.eqQ[srcBank][srcPad],0,engine.eqQ[destBank][destPad],0,8);
            System.arraycopy(engine.eqOn[srcBank][srcPad],0,engine.eqOn[destBank][destPad],0,8);
            engine.recomputeEq(destBank,destPad);
            saveEq(destBank,destPad);
        }
        if(mode!=1){ // FX + volume do pad
            System.arraycopy(engine.padFx[srcBank][srcPad],0,engine.padFx[destBank][destPad],0,8);
            engine.padVol[destBank][destPad]=engine.padVol[srcBank][srcPad];
            engine.snapPadFx(); // sem varredura audivel ate o valor novo
            savePadFx(destBank,destPad); saveVolumes();
        }
        hasCopyUndo=true; refreshCopyUndoBtn();
        refreshEqUi(); refreshParamLabels();
        setStatus(undoCopyLabel+" · ↩ desfazer no EQ ou segurando ⧉ na principal");
        new AlertDialog.Builder(this).setTitle("Copiado")
            .setMessage(undoCopyLabel+".\nDesfazer volta "+padTag(destBank,destPad)
                +" ao EQ/FX/volume de antes da cópia.")
            .setPositiveButton("OK",null)
            .setNeutralButton("↩ Desfazer",(d,w)->undoCopyEqFx())
            .setNegativeButton("▶ Ouvir destino",
                (d,w)->engine.auditionPad(destBank,destPad))
            .show();
    }
    void undoCopyEqFx(){
        if(!hasCopyUndo){
            setStatus("Nada pra desfazer — copia EQ/FX de outro pad primeiro (botão ⧉)");
            return;
        }
        int b=undoCopyBank, pd=undoCopyPad;
        // desfaz so a parte que a copia mexeu (ajuste feito depois na
        // outra parte nao se perde)
        if(undoCopyMode!=2){
            System.arraycopy(undoEqType,0,engine.eqType[b][pd],0,8);
            System.arraycopy(undoEqFreq,0,engine.eqFreq[b][pd],0,8);
            System.arraycopy(undoEqGain,0,engine.eqGainDb[b][pd],0,8);
            System.arraycopy(undoEqQ,0,engine.eqQ[b][pd],0,8);
            System.arraycopy(undoEqOn,0,engine.eqOn[b][pd],0,8);
            engine.recomputeEq(b,pd); saveEq(b,pd);
        }
        if(undoCopyMode!=1){
            System.arraycopy(undoFx,0,engine.padFx[b][pd],0,8);
            engine.padVol[b][pd]=undoPadVol;
            engine.snapPadFx(); savePadFx(b,pd); saveVolumes();
        }
        hasCopyUndo=false; refreshCopyUndoBtn();
        refreshEqUi(); refreshParamLabels();
        setStatus("↩ Cópia desfeita: "+padTag(b,pd)+" voltou ao que era antes da cópia");
    }
    View buildEqOverlay(){
        LinearLayout ov=new LinearLayout(this); ov.setOrientation(LinearLayout.VERTICAL);
        ov.setBackgroundColor(C_BG); ov.setPadding(dp(8),dp(8),dp(8),dp(8));
        LinearLayout head=rowOf(ov,44);
        Button back=keyBtn(head,"← Voltar",0.8f); back.setTextSize(13);
        back.setOnClickListener(v->{ eqOverlay.setVisibility(View.GONE); refreshLabels(); });
        eqTitle=new TextView(this); eqTitle.setTextSize(16); eqTitle.setTextColor(C_TEXT);
        eqTitle.setTypeface(null,android.graphics.Typeface.BOLD);
        eqTitle.setGravity(Gravity.CENTER); eqTitle.setSingleLine(true);
        eqTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        eqTitle.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1.8f));
        head.addView(eqTitle);
        eqModePill=new TextView(this); eqModePill.setTextSize(11);
        eqModePill.setTypeface(null,android.graphics.Typeface.BOLD);
        eqModePill.setGravity(Gravity.CENTER); eqModePill.setSingleLine(true);
        LinearLayout.LayoutParams emp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1.1f);
        emp.setMargins(dp(2),dp(2),dp(2),dp(2)); eqModePill.setLayoutParams(emp);
        head.addView(eqModePill);
        Button eqHelp=keyBtn(head,"?",0.4f); eqHelp.setTextColor(C_MUTED);
        eqHelp.setOnClickListener(v->helpDialog("eq"));
        Button ouvir=keyBtn(head,"▶ Ouvir",0.8f); ouvir.setTextSize(13);
        ouvir.setOnClickListener(v->engine.auditionPad(eqBank,eqPad));
        eqView=new EqView(this);
        LinearLayout.LayoutParams evLp=new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,0,1f);
        evLp.setMargins(0,dp(6),0,dp(6)); eqView.setLayoutParams(evLp);
        ov.addView(eqView);
        eqBandInfo=new TextView(this); eqBandInfo.setTextSize(14);
        eqBandInfo.setTextColor(C_ACCENT); eqBandInfo.setGravity(Gravity.CENTER);
        eqBandInfo.setSingleLine(true); eqBandInfo.setEllipsize(android.text.TextUtils.TruncateAt.END);
        eqBandInfo.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,dp(24)));
        ov.addView(eqBandInfo);
        LinearLayout bands=rowOf(ov,40);
        for(int i=0;i<8;i++){
            final int bi=i;
            eqBandBtns[i]=keyBtn(bands,String.valueOf(i+1),1f);
            eqBandBtns[i].setTextSize(14);
            // v2.35: toque simples no botao/luzinha da banda liga/desliga
            // (e seleciona, pra curva/info mostrarem ela). Sem segurar,
            // sem knob um por um. Arrastar o ponto na curva so seleciona
            // e ajusta, sem desligar.
            eqBandBtns[i].setOnClickListener(v->{ eqBand=bi;
                engine.eqOn[eqBank][eqPad][bi]=!engine.eqOn[eqBank][eqPad][bi];
                eqChanged(true);
                setStatus("Banda "+(bi+1)+(engine.eqOn[eqBank][eqPad][bi]
                    ?" ligada ●":" desligada ○")+" · "+eqBandText()); });
            eqBandBtns[i].setOnLongClickListener(v->{ eqBand=bi;
                engine.eqOn[eqBank][eqPad][bi]=!engine.eqOn[eqBank][eqPad][bi];
                eqChanged(true); return true; });
        }
        LinearLayout ctl=rowOf(ov,42);
        eqTypeBtn=keyBtn(ctl,"Tipo: Bell",1.5f); eqTypeBtn.setTextSize(12.5f);
        eqTypeBtn.setOnClickListener(v->{
            engine.eqType[eqBank][eqPad][eqBand]=
                (engine.eqType[eqBank][eqPad][eqBand]+1)%6;
            eqChanged(true); });
        eqOnBtn=keyBtn(ctl,"Banda ligada ●",1.5f); eqOnBtn.setTextSize(12.5f);
        eqOnBtn.setOnClickListener(v->{
            engine.eqOn[eqBank][eqPad][eqBand]=!engine.eqOn[eqBank][eqPad][eqBand];
            eqChanged(true); });
        Button qMinus=keyBtn(ctl,"Q −",0.7f); qMinus.setTextSize(13);
        qMinus.setOnClickListener(v->{
            engine.eqQ[eqBank][eqPad][eqBand]=
                clamp(engine.eqQ[eqBank][eqPad][eqBand]/1.3f,0.1f,18f);
            eqChanged(true); });
        Button qPlus=keyBtn(ctl,"Q +",0.7f); qPlus.setTextSize(13);
        qPlus.setOnClickListener(v->{
            engine.eqQ[eqBank][eqPad][eqBand]=
                clamp(engine.eqQ[eqBank][eqPad][eqBand]*1.3f,0.1f,18f);
            eqChanged(true); });
        Button reset=keyBtn(ctl,"Zerar EQ",1f); reset.setTextSize(12.5f);
        reset.setOnClickListener(v->{ engine.resetEq(eqBank,eqPad); saveEq(eqBank,eqPad);
            refreshEqUi(); setStatus("EQ do PAD"+(eqPad+1)+" zerado"); });
        // copiar EQ/FX de outro pad pra este + desfazer a copia
        LinearLayout copyRow=rowOf(ov,42);
        eqCopyBtn=keyBtn(copyRow,"⧉ Copiar de outro pad",1.6f);
        eqCopyBtn.setTextSize(13); eqCopyBtn.setTypeface(null,android.graphics.Typeface.BOLD);
        eqCopyBtn.setOnClickListener(v->copyEqFxDialog(eqBank,eqPad));
        eqUndoCopyBtn=keyBtn(copyRow,"↩ Desfazer cópia",1.2f);
        eqUndoCopyBtn.setTextSize(12.5f);
        eqUndoCopyBtn.setOnClickListener(v->undoCopyEqFx());
        refreshCopyUndoBtn();
        return ov;
    }
    /** Curva do EQ: grade log 20Hz-20kHz x ±15dB, curva total azul-claro,
     *  pontos numerados arrastaveis (frequencia/ganho), banda desligada
     *  cinza vazada. A curva usa a resposta real dos biquads do Engine. */
    class EqView extends View {
        EqView(android.content.Context c){ super(c); }
        float plotL(){ return dp(34); } float plotR(){ return getWidth()-dp(10); }
        float plotT(){ return dp(12); } float plotB(){ return getHeight()-dp(22); }
        float xOf(double freq){
            double t=(Math.log10(Math.max(20,Math.min(20000,freq)))-Math.log10(20))
                    /(Math.log10(20000)-Math.log10(20));
            return (float)(plotL()+(plotR()-plotL())*t);
        }
        double freqOf(float x){
            double t=(x-plotL())/Math.max(1,plotR()-plotL());
            t=Math.max(0,Math.min(1,t));
            return Math.pow(10,Math.log10(20)+t*(Math.log10(20000)-Math.log10(20)));
        }
        float yOf(double db){
            double t=(15-Math.max(-15,Math.min(15,db)))/30.0;
            return (float)(plotT()+(plotB()-plotT())*t);
        }
        double dbOf(float y){
            double t=(y-plotT())/Math.max(1,plotB()-plotT());
            return Math.max(-15,Math.min(15,15-t*30));
        }
        float pointY(int i){
            int type=engine.eqType[eqBank][eqPad][i];
            if(type==Engine.EQ_LOWCUT||type==Engine.EQ_HIGHCUT||type==Engine.EQ_NOTCH)
                return yOf(0);
            return yOf(engine.eqGainDb[eqBank][eqPad][i]);
        }
        protected void onDraw(Canvas cv){
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(C_PANEL);
            cv.drawRoundRect(new android.graphics.RectF(0,0,getWidth(),getHeight()),dp(8),dp(8),p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1); p.setColor(C_BORDER);
            cv.drawRoundRect(new android.graphics.RectF(0,0,getWidth(),getHeight()),dp(8),dp(8),p);
            p.setStyle(Paint.Style.FILL);
            // grade de frequencia
            double[] gridF={50,100,200,500,1000,2000,5000,10000};
            String[] gridL={"50","100","200","500","1k","2k","5k","10k"};
            p.setTextSize(dp(9)); p.setTextAlign(Paint.Align.CENTER);
            for(int i=0;i<gridF.length;i++){
                float x=xOf(gridF[i]);
                p.setColor(0xFF2E3038); cv.drawLine(x,plotT(),x,plotB(),p);
                p.setColor(C_MUTED); cv.drawText(gridL[i],x,getHeight()-dp(8),p);
            }
            // grade de dB
            p.setTextAlign(Paint.Align.RIGHT);
            for(int db=-12;db<=12;db+=6){
                float y=yOf(db);
                p.setColor(db==0?0xFF4A4D59:0xFF2E3038);
                cv.drawLine(plotL(),y,plotR(),y,p);
                p.setColor(C_MUTED);
                cv.drawText((db>0?"+":"")+db,plotL()-dp(4),y+dp(3),p);
            }
            // curvas por banda (fracas) + total (forte, preenchida ate 0dB)
            int steps=90;
            for(int band=-1;band<8;band++){
                if(band>=0&&!engine.eqOn[eqBank][eqPad][band]) continue;
                android.graphics.Path path=new android.graphics.Path();
                for(int i=0;i<=steps;i++){
                    double f=freqOf(plotL()+(plotR()-plotL())*i/steps);
                    float x=xOf(f), y=yOf(engine.eqResponseDb(eqBank,eqPad,band,f));
                    if(i==0) path.moveTo(x,y); else path.lineTo(x,y);
                }
                if(band<0){
                    android.graphics.Path fill=new android.graphics.Path(path);
                    fill.lineTo(plotR(),yOf(0)); fill.lineTo(plotL(),yOf(0)); fill.close();
                    p.setColor(0x337FC7E8); cv.drawPath(fill,p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2.2f));
                    p.setColor(C_PAD_LIT); cv.drawPath(path,p);
                    p.setStyle(Paint.Style.FILL);
                }else{
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1);
                    p.setColor(band==eqBand?0x88E8A33D:0x445FA8CC);
                    cv.drawPath(path,p); p.setStyle(Paint.Style.FILL);
                }
            }
            // pontos numerados
            p.setTextAlign(Paint.Align.CENTER);
            for(int i=0;i<8;i++){
                float x=xOf(engine.eqFreq[eqBank][eqPad][i]), y=pointY(i);
                boolean on=engine.eqOn[eqBank][eqPad][i], sel=i==eqBand;
                float r=dp(sel?13:10.5f);
                p.setColor(on?(sel?C_AMBER:C_ACCENT):0xFF3A3B44);
                cv.drawCircle(x,y,r,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(sel?2.2f:1.2f));
                p.setColor(sel?0xFFFFFFFF:0xFF141518);
                cv.drawCircle(x,y,r,p); p.setStyle(Paint.Style.FILL);
                p.setColor(on?0xFF141518:C_MUTED); p.setTextSize(dp(11));
                p.setFakeBoldText(true);
                cv.drawText(String.valueOf(i+1),x,y+dp(4),p);
                p.setFakeBoldText(false);
            }
        }
        int dragBand=-1; long lastTapMs=0; int lastTapBand=-1;
        public boolean onTouchEvent(MotionEvent e){
            float x=e.getX(), y=e.getY();
            switch(e.getAction()){
                case MotionEvent.ACTION_DOWN: {
                    int best=-1; double bestD=1e18;
                    for(int i=0;i<8;i++){
                        float px=xOf(engine.eqFreq[eqBank][eqPad][i]), py=pointY(i);
                        double d=(x-px)*(x-px)+(y-py)*(y-py);
                        if(d<bestD){ bestD=d; best=i; }
                    }
                    dragBand=best; eqBand=best;
                    long now=System.currentTimeMillis();
                    if(lastTapBand==best&&now-lastTapMs<350){
                        engine.eqGainDb[eqBank][eqPad][best]=0f; // 2 toques: zera ganho
                        eqChanged(true); lastTapMs=0; lastTapBand=-1;
                    }else{ lastTapMs=now; lastTapBand=best; refreshEqUi(); }
                    return true;
                }
                case MotionEvent.ACTION_MOVE:
                    if(dragBand>=0){
                        engine.eqFreq[eqBank][eqPad][dragBand]=
                            clamp((float)freqOf(x),20f,20000f);
                        int type=engine.eqType[eqBank][eqPad][dragBand];
                        if(type==Engine.EQ_BELL||type==Engine.EQ_LOWSHELF
                                ||type==Engine.EQ_HIGHSHELF)
                            engine.eqGainDb[eqBank][eqPad][dragBand]=(float)dbOf(y);
                        eqChanged(false); // audio ao vivo, salva no soltar
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if(dragBand>=0) saveEq(eqBank,eqPad);
                    dragBand=-1; refreshEqUi();
                    return true;
            }
            return true;
        }
    }

    void mainMenuDialog(){
        android.content.SharedPreferences flipPrefs=getSharedPreferences("pads",MODE_PRIVATE);
        String preset=midi==null?"Padrão":midi.preset();
        String[] items={
            "● Gravar loop",
            "Trilha gravada (editar o loop)",
            "Volume do pad escolhido (toca num pad + knob 7)",
            "Biblioteca ZIP / Beats",
            "Montar kit / Kits",
            "Steps",
            trocarSom?"Trocar som ● (toca num pad)":"Trocar som",
            "Gravar voz (Banco C)",
            "Patterns de bateria (boom bap)",
            "Limpar padrão",
            "Exportar WAV",
            "Projetos",
            "Preset: "+preset+" (toca pra trocar)",
            "Pressão: "+new String[]{"Filtro","Chop","Off"}[engine.pressureMode],
            monitorOn?"Monitor MIDI ●":"Monitor MIDI",
            "Inverter pads ↕"+(MidiIn.flipV?" ✓":""),
            "Inverter pads ↔"+(MidiIn.flipH?" ✓":""),
            engine.fullVelocity?"FULL LEVEL ● (velocity maxima)":"FULL LEVEL ○ (velocity maxima)",
            engine.retriggerSamePad?"Reiniciar mesmo pad ●":"Reiniciar mesmo pad",
            Engine.autoTrim?"✂ Cortar silêncio ●":"✂ Cortar silêncio",
            Engine.autoNormalize?"Normalizar volume ● (-1dB)":"Normalizar volume (-1dB)",
            "Luz dos pads do SMC: "+LED_NAMES[ledColorIdx]
                +(midi!=null?" ("+midi.ledState()+")":"")+"  (toca pra trocar a cor)",
            "Backup SMC",
            "Zerar FX do pad escolhido ("+"ABCD".charAt(engine.currentBank)+"·PAD"+(lastPad+1)+")",
            "Sampler — cortar áudio nos pads",
            "♪ Loops — cordas+baixo · Banco B · meus loops",
            "Sobre — SMC Pad Player · @unha.wav"};
        new AlertDialog.Builder(this).setTitle("Mais").setItems(items,(d,w)->{
            switch(w){
                case 0: liveOverlay.setVisibility(View.VISIBLE); refreshLiveUi(); break;
                case 1: openTrackEditor(); break;
                case 2: refreshSelPadLabel();
                    setStatus("FX e volume por pad: toca no pad pra escolher, os 8 knobs mexem so nele · Master e o geral"); break;
                case 3: pickZip(); break;
                case 4: kitsDialog(); break;
                case 5: showSteps(true); break;
                case 6: trocarSom=!trocarSom;
                    setStatus(trocarSom?"Trocar som: toca num pad pra escolher o sample dele":"Trocar som off"); break;
                case 7: recordVoice(); break;
                case 8: patternsDialog(); break;
                case 9: clearPattern(); break;
                case 10: exportDialog(); break;
                case 11: projectsDialog(); break;
                case 12: { String next=preset.equals("Padrão")?"NiFox":preset.equals("NiFox")?"DAW":"Padrão";
                    if(midi!=null)midi.setPreset(next); setStatus("Preset "+next+" (manual)"); } break;
                case 13: engine.pressureMode=(engine.pressureMode+1)%3;
                    setStatus("Pressão: "+new String[]{"Filtro","Chop","Off"}[engine.pressureMode]); break;
                case 14: monitorOn=true;
                    monitorOverlay.setVisibility(View.VISIBLE);
                    onMonitor("— monitor ligado —"); break;
                case 15: MidiIn.flipV=!MidiIn.flipV;
                    flipPrefs.edit().putBoolean("flipV",MidiIn.flipV).apply();
                    setStatus("Pads invertidos vertical: "+(MidiIn.flipV?"sim":"não")); break;
                case 16: MidiIn.flipH=!MidiIn.flipH;
                    flipPrefs.edit().putBoolean("flipH",MidiIn.flipH).apply();
                    setStatus("Pads invertidos horizontal: "+(MidiIn.flipH?"sim":"não")); break;
                case 17: setFullLevel(!engine.fullVelocity); break;
                case 18: engine.retriggerSamePad=!engine.retriggerSamePad;
                    flipPrefs.edit().putBoolean("retriggerSamePad",engine.retriggerSamePad).apply();
                    setStatus(engine.retriggerSamePad?"Reiniciar mesmo pad ligado: clicar de novo corta e reinicia só aquele pad":"Reiniciar mesmo pad desligado: mesmo pad toca por cima (polifônico)"); break;
                case 19: Engine.autoTrim=!Engine.autoTrim;
                    flipPrefs.edit().putBoolean("autoTrim",Engine.autoTrim).apply();
                    if(library!=null)library.clearCache();
                    setStatus(Engine.autoTrim?"Cortar silêncio ligado (-50dB, 2ms de cabeça) — vale pros próximos loads":"Cortar silêncio desligado — vale pros próximos loads"); break;
                case 20: Engine.autoNormalize=!Engine.autoNormalize;
                    flipPrefs.edit().putBoolean("autoNormalize",Engine.autoNormalize).apply();
                    if(library!=null)library.clearCache();
                    setStatus(Engine.autoNormalize?"Normalizar ligado (pico -1dB, teto +18dB) — vale pros próximos loads":"Normalizar desligado — vale pros próximos loads"); break;
                case 21: ledColorIdx=(ledColorIdx+1)%LED_NAMES.length;
                    getSharedPreferences("pads",MODE_PRIVATE).edit()
                        .putInt("ledColor",ledColorIdx).apply();
                    applyLedSetting();
                    setStatus(ledColorIdx<LED_RGB.length-1
                        ?"Luz dos pads: "+LED_NAMES[ledColorIdx]
                            +" · repouso apagado, acende ao tocar (Bluetooth)"
                        :"Luz dos pads desligada — cores salvas do SMC de volta");
                    break;
                case 22: backupDialog(); break;
                case 23: { int b=engine.currentBank;
                    engine.resetPadFx(b,lastPad); savePadFx(b,lastPad);
                    refreshSelPadLabel();
                    setStatus("FX do "+selPadTag()+" zerado (seco) · os outros pads nao mudaram"); } break;
                case 24: sampler.open(); break;
                case 25: loopsDialog(0); break;
                case 26: aboutDialog(); break;
            }
        }).show();
    }
    int dp(int v){ return (int)(v*getResources().getDisplayMetrics().density+0.5f); }
    float dp(float v){ return v*getResources().getDisplayMetrics().density; }
    void headerChild(View v,int widthDp,float weight){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(
            weight>0?0:dp(widthDp),ViewGroup.LayoutParams.MATCH_PARENT,weight);
        lp.setMargins(dp(3),0,dp(3),0); v.setLayoutParams(lp);
        if(v instanceof TextView){ TextView t=(TextView)v;
            t.setSingleLine(true); t.setMaxLines(1);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER_VERTICAL); t.setPadding(6,0,6,0); }
        if(v instanceof Button){ Button b=(Button)v;
            b.setMinWidth(0); b.setMinimumWidth(0);
            b.setMinHeight(0); b.setMinimumHeight(0); b.setPadding(2,0,2,0); }
    }
    View buildMonitorOverlay(){
        LinearLayout ov=new LinearLayout(this); ov.setOrientation(LinearLayout.VERTICAL);
        ov.setBackgroundColor(C_BG); ov.setPadding(12,10,12,10);
        LinearLayout bar=new LinearLayout(this); bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(48)));
        TextView title=new TextView(this); title.setText("Monitor MIDI");
        title.setTextSize(15); title.setTextColor(C_TEXT);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f));
        bar.addView(title);
        Button close=smallBtn(bar,"Voltar"); headerChild(close,84,0f);
        close.setOnClickListener(v->{ monitorOn=false; monitorOverlay.setVisibility(View.GONE); });
        ov.addView(bar);
        monitor=new TextView(this); monitor.setTextSize(12);
        monitor.setTypeface(android.graphics.Typeface.MONOSPACE);
        monitor.setTextColor(C_TEXT); monitor.setBackgroundColor(C_PANEL);
        monitor.setPadding(10,8,10,8); monitor.setGravity(Gravity.BOTTOM);
        monitor.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
        ov.addView(monitor);
        return ov;
    }
    // ---- design system: corpo branco/lilas do SMC, botoes pill compactos ----
    // Pads ficam grandes; botoes de interface menores, cantos arredondados,
    // borda sutil, sombra leve, roxo = ativo, vermelho so REC.
    GradientDrawable pillBg(int fill,int stroke,int radiusDp){
        GradientDrawable g=new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill); g.setCornerRadius(dp(radiusDp));
        g.setStroke(Math.max(1,dp(1)),stroke);
        return g;
    }
    StateListDrawable pillState(int fill,int pressed,int stroke,int radiusDp){
        StateListDrawable st=new StateListDrawable();
        st.addState(new int[]{android.R.attr.state_pressed},pillBg(pressed,stroke,radiusDp));
        st.addState(new int[]{},pillBg(fill,stroke,radiusDp));
        return st;
    }
    void styleLight(Button b,boolean active){
        // tecla DAW: retangulo compacto, sem bolha; ativo = azul, texto claro
        b.setBackground(active?pillState(C_ACCENT,0xFF4A86BE,C_ACCENT,6)
                              :pillState(C_PANEL2,0xFF31343E,C_BORDER,6));
        b.setTextColor(active?0xFFFFFFFF:C_TEXT);
        b.setElevation(0); b.setStateListAnimator(null);
    }
    void styleDark(Button b,int activeFill){ // activeFill=0 -> neutro
        if(activeFill!=0){ b.setBackground(pillState(activeFill,activeFill,activeFill,6));
            b.setTextColor(0xFFFFFFFF); }
        else { b.setBackground(pillState(C_PANEL2,0xFF31343E,C_BORDER,6));
            b.setTextColor(C_TEXT); }
        b.setElevation(0); b.setStateListAnimator(null);
    }
    /** Botao de copiar compasso (v2.37): SEMPRE visivel e obvio — ambar
     *  cheio quando da pra copiar, contorno ambar quando nao da (compasso
     *  da ponta / sem loop). Nada de alpha 0.45: apagado ele "sumia". */
    void styleCopyBtn(Button b,boolean ready){
        if(b==null)return;
        b.setAlpha(1f);
        b.setTypeface(null,Typeface.BOLD);
        if(ready){ b.setBackground(pillState(C_AMBER,0xFFC9822A,C_AMBER,6));
            b.setTextColor(0xFF1B1C20); }
        else { b.setBackground(pillState(C_PANEL2,0xFF31343E,C_AMBER,6));
            b.setTextColor(C_AMBER); }
        b.setElevation(0); b.setStateListAnimator(null);
    }
    TextView chip(LinearLayout parent,String text){
        TextView t=new TextView(this); t.setText(text); t.setTextSize(12); t.setTextColor(C_TEXT);
        t.setSingleLine(true); t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(8,4,8,4); t.setBackground(panelBg(C_PANEL2,6)); t.setTextColor(C_TEXT);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(3,3,3,3); t.setLayoutParams(lp); parent.addView(t); return t;
    }
    Button smallBtn(LinearLayout parent,String text){
        Button b=new Button(this); b.setText(text); b.setTextSize(11.5f);
        b.setAllCaps(false); b.setSingleLine(true); b.setMaxLines(1);
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(0); b.setMinimumHeight(0); b.setPadding(10,5,10,5);
        styleLight(b,false);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(4,4,4,4); b.setLayoutParams(lp); parent.addView(b); return b;
    }
    void editBpm(){
        EditText input=new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setText(String.valueOf((int)engine.bpm));
        input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
            .setTitle("BPM (40-240)")
            .setView(input)
            .setPositiveButton("OK",(d,w)->{
                try{
                    double v=Double.parseDouble(input.getText().toString().replace(',','.'));
                    engine.bpm=Math.max(40,Math.min(240,v));
                    refreshLabels(); setStatus("BPM "+(int)engine.bpm);
                }catch(Exception e){ setStatus("BPM inválido"); }
            })
            .setNegativeButton("Cancelar",null)
            .show();
        input.requestFocus();
    }
    void refreshLabels(){
        ui.post(()->{
            if(kitLabel!=null) kitLabel.setText(kitName());
            if(bpmLabel!=null) bpmLabel.setText(String.valueOf((int)engine.bpm));
            if(stepBpmBtn!=null) stepBpmBtn.setText("BPM "+(int)engine.bpm);
            if(quantLabel!=null) quantLabel.setText(engine.quantize==0?"Quant Livre":"Quant 1/"+engine.quantize);
            for(int i=0;i<16;i++) if(pads[i]!=null) pads[i].invalidate();
            for(int i=0;i<9;i++){ if(knobs[i]!=null) knobs[i].invalidate();
                if(paramLabels[i]!=null)paramLabels[i].setText(paramName(i));
                if(paramValues[i]!=null)paramValues[i].setText(paramDisplay(i)); }
            if(trackBtn!=null)trackBtn.setText(engine.liveMode&&engine.liveHitCount()>0
                ?"Trilha·"+engine.liveHitCount():"Trilha");
        });
        refreshSelPadLabel();
        refreshFullLevelBtn();
        updateRightButtons();
    }
    void setStatus(String s){ ui.post(()->{ if(status!=null)status.setText(s);
        // na tela Gravar o status da principal fica escondido: a frase
        // aparece la em cima por alguns segundos e depois volta o estado
        if(liveOverlay!=null&&liveOverlay.getVisibility()==View.VISIBLE){
            liveMsg=s; liveMsgMs=System.currentTimeMillis();
            if(liveMsgClear!=null)ui.removeCallbacks(liveMsgClear);
            liveMsgClear=()->refreshLiveUi(); ui.postDelayed(liveMsgClear,4600);
            refreshLiveUi();
        }
        // idem na Trilha: sem isso o resultado do copiar nao aparecia la
        if(trackOverlay!=null&&trackOverlay.getVisibility()==View.VISIBLE){
            trackMsg=s; trackMsgMs=System.currentTimeMillis();
            if(trackMsgClear!=null)ui.removeCallbacks(trackMsgClear);
            trackMsgClear=()->refreshTrackUi(); ui.postDelayed(trackMsgClear,4600);
            refreshTrackUi();
        }
        if(sampler!=null&&sampler.visible()) sampler.showStatus(s);
        }); }

    /** Aviso sutil do knob girando (v2.38): "Knob 5 · BPM 98" numa pilula
     *  no topo, em qualquer tela — ele mudou o BPM sem saber o que o knob
     *  fazia. Some ~1,4 s depois de parar de girar. */
    void showKnobHud(String txt){
        ui.post(()->{
            if(knobHud==null)return;
            if(!txt.equals(knobHud.getText().toString()))knobHud.setText(txt);
            knobHud.setVisibility(View.VISIBLE);
            knobHud.animate().cancel();
            knobHud.animate().alpha(1f).setDuration(90).start();
            if(knobHudClear!=null)ui.removeCallbacks(knobHudClear);
            knobHudClear=()->knobHud.animate().alpha(0f).setDuration(350)
                .withEndAction(()->knobHud.setVisibility(View.INVISIBLE)).start();
            ui.postDelayed(knobHudClear,1400);
        });
    }
    /** Agulha suave (v2.38): redesenha a grade a cada frame enquanto toca
     *  com a Trilha/Gravar aberta; a posicao vem fracionaria do audio
     *  (Engine.playheadAbs32), nao do passo inteiro — sem teleportar. */
    void kickPlayheadLoop(){
        if(playheadLoopOn)return;
        playheadLoopOn=true;
        android.view.Choreographer.getInstance().postFrameCallback(new android.view.Choreographer.FrameCallback(){
            public void doFrame(long t){
                boolean track=trackVisible();
                boolean live=liveOverlay!=null&&liveOverlay.getVisibility()==View.VISIBLE;
                if(engine.playing&&(track||live)){
                    if(track&&trackView!=null)trackView.invalidate();
                    if(live&&liveGridView!=null)liveGridView.invalidate();
                    android.view.Choreographer.getInstance().postFrameCallback(this);
                } else playheadLoopOn=false;
            }
        });
    }
    static final String[] BANK_NAMES={"A: bateria","B: loops (liga/desliga no compasso)","C: voz & chop","D: melodia/chop extra"};
    void flashButton(int idx){
        ui.post(()->{ Button b=rightBtns[idx]; if(b==null)return;
            styleLight(b,true);
            ui.postDelayed(()->updateRightButtons(),260); });
    }
    void updateRightButtons(){
        ui.post(()->{
            String[] labels={
                "BT"+(midi!=null&&midi.bleConnected()?" ●":" ○"),
                "Banco "+"ABCD".charAt(engine.currentBank),
                "", // 2 = pilula de modo (sem botao)
                "< Kit","Kit >",
                engine.pausedAll?"▶ Continuar":engine.playing?"❚❚ Pausa":"▶ Play",
                "■ Stop",
                engine.countInActive?"● REC…":engine.liveRecording?"● REC ON":"● REC",
                shift?"SHIFT ●":"SHIFT",
                (engine.noteRepeat?"REP ● 1/":"REP 1/")+engine.repeatDiv};
            for(int i=0;i<10;i++){ Button b=rightBtns[i]; if(b==null)continue;
                b.setText(labels[i]);
                boolean active=(i==1&&engine.currentBank>0)
                    ||(i==5&&(engine.playing||engine.pausedAll))
                    ||(i==7&&(engine.liveRecording||engine.countInActive))
                    ||(i==8&&shift)||(i==9&&engine.noteRepeat)
                    ||(i==0&&midi!=null&&midi.bleConnected());
                styleLight(b,active);
                if(i==7){ b.setTextColor(0xFFFFFFFF);
                    if(!active)b.setBackground(pillState(0xFF3A2226,0xFF4A2A2E,0xFF6E3438,6)); }
                if(i==5&&engine.playing&&!engine.pausedAll)b.setTextColor(0xFFFFFFFF);
            }
            for(int i=0;i<16;i++)if(pads[i]!=null)pads[i].invalidate();
            for(int i=0;i<9;i++)if(knobs[i]!=null)knobs[i].invalidate();
            refreshKnobModePills();
        });
    }
    /** Pilulas de modo (principal/Trilha/EQ): FX (bank A) ou TRILHA (B).
     *  So leitura — quem troca e o KNOB BANK fisico, detectado pelo CC. */
    void refreshKnobModePills(){
        String txt=knobBank2?"KNOBS: TRILHA ●":"KNOBS: FX";
        int fill=knobBank2?0xFF7A5A00:C_PANEL2, fg=knobBank2?0xFFFFFFFF:C_ACCENT;
        for(TextView t:new TextView[]{knobModePill,trackModePill,eqModePill}){
            if(t==null)continue;
            t.setText(txt); t.setTextColor(fg);
            t.setBackground(pillState(fill,fill,knobBank2?C_AMBER:C_BORDER,6));
        }
    }
    void setPadBank(int bank,String why){
        engine.currentBank=((bank%4)+4)%4;
        String extra=engine.currentBank==1?" — toca num pad pra ligar/desligar o loop dele"
            :engine.currentBank==2?" — voz/chop (vazio ate gravar ou trocar som)"
            :engine.currentBank==3?" — melodia/chop extra (vazio ate trocar som)":"";
        setStatus("Banco "+BANK_NAMES[engine.currentBank]+extra+why);
        updateRightButtons(); refreshLabels();
    }
    /** KNOB BANK fisico virou: A = FX do pad, B = trilha (qualquer tela).
     *  Detectado pela pagina de CC (o botao nao manda MIDI). */
    void setKnobMode(boolean bank2){
        if(knobBank2==bank2){ ui.post(this::refreshKnobModePills); return; }
        knobBank2=bank2;
        showKnobHud(knobBank2?"Knobs: TRILHA — 1 zoom · 2 ↔ · 3 ↕ · 4 compasso · 5 BPM · 6 swing · 7 master · 8 loop"
                             :"Knobs: FX do pad selecionado");
        setStatus(knobBank2
            ?"KNOBS: TRILHA (KNOB BANK B) — 1 zoom · 2 ↔ · 3 ↕ · 4 compasso · 5 BPM · 6 swing · 7 master · 8 compassos do loop"
            :"KNOBS: FX (KNOB BANK A) — knobs mexem no FX do "+selPadTag());
        ui.post(()->{ refreshKnobModePills(); applyGridView(); refreshTrackUi(); });
    }
    /** Pause/Play: 1 toque = transporte (loops segurados); 2 toques = pausa/continua
     *  TODOS os sons. O toque unico espera ~300ms pra distinguir do duplo;
     *  pads nao passam por aqui, retrigger do mesmo pad nao conflita. */
    void pauseButtonTap(){
        long now=System.currentTimeMillis();
        if(pendingPauseSingle!=null && now-lastPauseTapMs<380){
            ui.removeCallbacks(pendingPauseSingle); pendingPauseSingle=null; lastPauseTapMs=0;
            if(engine.pausedAll){ engine.resumeAll();
                setStatus("▶ Continuando — todos os sons de volta do mesmo ponto"); }
            else { engine.togglePauseAll();
                setStatus("⏸ Pausado — 2x pra continuar (todos os sons congelados: vozes, loops e sequência)"); }
            updateRightButtons(); refreshLiveUi();
            return;
        }
        lastPauseTapMs=now;
        pendingPauseSingle=()->{
            pendingPauseSingle=null;
            if(engine.pausedAll){ engine.resumeAll(); engine.setPlaying(true);
                setStatus("▶ Continuando — todos os sons de volta do mesmo ponto"); }
            else { engine.setPlaying(!engine.playing);
                setStatus(engine.playing?"▶ Tocando · "+patternState()+" · hits encaixam no tempo"
                    :"⏸ Transporte pausado (loops segurados, vozes terminam) — 2x no Pause pausa todos os sons"); }
            updateRightButtons(); refreshLiveUi();
        };
        ui.postDelayed(pendingPauseSingle,320);
    }
    void rightButton(int idx){
        flashButton(idx);
        boolean sh=shift;
        switch(idx){
            case 0: setStatus(midi!=null&&midi.bleConnected()
                        ?"BT: SMC já conectado — procurando de novo pra confirmar"
                        :"BT: procurando o SMC…");
                if(midi!=null) guard("Bluetooth",()->midi.scanBluetooth());
                else setStatus("BT: MIDI indisponível"); break;
            case 1: setPadBank(engine.currentBank+(sh?-1:1),sh?" (SHIFT: volta)":""); break;
            case 2: break; // sem botao: modo e o KNOB BANK fisico (pilula so mostra)
            case 3: if(sh){ engine.bpm=Math.max(40,engine.bpm-5); refreshLabels(); setStatus("SHIFT+< : BPM "+(int)engine.bpm); }
                    else cycleKit(-1); break;
            case 4: if(sh){ engine.bpm=Math.min(240,engine.bpm+5); refreshLabels(); setStatus("SHIFT+> : BPM "+(int)engine.bpm); }
                    else cycleKit(1); break;
            case 5: if(sh){ if(pendingPauseSingle!=null){ui.removeCallbacks(pendingPauseSingle);pendingPauseSingle=null;}
                        engine.resumeAll(); engine.setPlaying(false); engine.stopAllLoops();
                        setStatus("SHIFT+Play: parado, loops desligados"); }
                    else pauseButtonTap(); // tela e PLAY do hardware (CC27/MMC/Mackie) caem aqui
                    break;
            case 6: if(pendingPauseSingle!=null){ui.removeCallbacks(pendingPauseSingle);pendingPauseSingle=null;}
                    engine.resumeAll(); engine.setPlaying(false); engine.stopAllLoops();
                    setStatus("⏹ Stop: parado, loops desligados"); break;
            case 7: if(sh){ // SHIFT+REC: apagar explicito, mas desfazivel
                        if(engine.liveMode&&engine.liveHitCount()>0){
                            int gone=engine.clearLiveUndoable();
                            setStatus("SHIFT+REC: "+gone+" hits apagados · ↩ Undo na tela Record volta tudo");
                        } else { for(int pp=0;pp<16;pp++)for(int st=0;st<32;st++)engine.pattern[pp][st]=false;
                            setStatus("SHIFT+REC: padrão limpo"); }
                        refreshLiveUi(); }
                    else if(engine.countInActive){
                        setStatus("● Contagem rolando — "+engine.liveHitCount()+" hits guardados, gravação já começa"); }
                    else if(engine.liveMode&&engine.liveHitCount()>0){
                        // BUG CORRIGIDO v2.30: parar, voltar pra inicial e apertar
                        // REC de novo chamava startLiveLoop(clear=true) e apagava
                        // a bateria inteira sem avisar. Agora REC retoma o overdub
                        // por cima do que ja foi gravado, parado ou tocando.
                        // Sequencia nova so no REC da tela Record, com confirmacao.
                        boolean wasPlaying=engine.playing;
                        engine.currentBank=0;
                        overdubMode=true;
                        engine.setLiveRecording(!engine.liveRecording||!wasPlaying);
                        if(!wasPlaying)liveOverlay.setVisibility(View.VISIBLE);
                        setStatus(engine.liveRecording
                            ?"● Overdub gravando por cima — "+engine.liveHitCount()+" hits mantidos"
                            :"Overdub pausado, loop tocando ("+engine.liveHitCount()+" hits mantidos)");
                        refreshLiveUi(); }
                    else if(!engine.liveMode&&patternHits()>0){
                        // padrao montado nos Steps vira compasso 1, nao se perde
                        engine.currentBank=0; liveOverlay.setVisibility(View.VISIBLE);
                        overdubMode=true;
                        engine.startLiveLoop(liveBarsSel,1f,liveMetro,false,liveCountIn);
                        engine.adoptPatternAsLiveBar0();
                        setStatus("● Gravando por cima do padrão ("+engine.liveHitCount()+" hits mantidos)");
                        refreshLiveUi(); }
                    else { engine.currentBank=0; liveOverlay.setVisibility(View.VISIBLE);
                        overdubMode=false; engine.startLiveLoop(liveBarsSel,1f,liveMetro,true,liveCountIn);
                        setStatus("● REC: contagem de 1 compasso, depois monta a bateria — ela repete em loop"); }
                    break;
            case 8: shift=!shift;
                    setStatus(shift?"SHIFT ● ativo: na tela Gravar, SHIFT+seta copia o compasso (▶ próximo, ◀ anterior) · SHIFT+pad apaga o pad no compasso atual · </> BPM · Play para tudo · REC limpa groove · REPEAT muda taxa"
                                   :"SHIFT off"); break;
            case 9: if(sh){ int[] divs={4,8,16,32};
                        int cur=java.util.Arrays.binarySearch(divs,engine.repeatDiv);
                        engine.repeatDiv=divs[(cur+1)%4]; engine.noteRepeat=true;
                        setStatus("SHIFT+REPEAT: taxa 1/"+engine.repeatDiv+" (ligado)"); }
                    else { engine.noteRepeat=!engine.noteRepeat;
                        setStatus(engine.noteRepeat?"REPEAT ● 1/"+engine.repeatDiv+" — segura um pad tocando"
                                                   :"REPEAT off"); }
                    break;
        }
        if(sh&&idx!=8&&idx!=1){ /* combo usado: mantém SHIFT pra testar, usuário desliga */ }
        updateRightButtons(); refreshLabels();
    }
    public void onBankDetected(int padBank,boolean knobB,int note){
        // Synchronous bank switch BEFORE onPad routes the hit (MidiIn calls
        // this first), so the very first pad after hardware PAD BANK already
        // sounds/looks like the new bank. UI updates post inside setPadBank.
        if(padBank>=0&&padBank!=engine.currentBank){
            engine.currentBank=padBank;
            setStatus("Banco "+BANK_NAMES[padBank]+" (PAD BANK do SMC, nota "+note+")"
                +(padBank==1?" — toca num pad pra ligar/desligar o loop":""));
            updateRightButtons(); refreshLabels();
        }
        if(knobB!=knobBank2) ui.post(()->setKnobMode(knobB));
    }
    int patternHits(){
        int n=0;
        if(engine.liveMode){ for(int b=0;b<engine.liveBars;b++)for(int i=0;i<16;i++)for(int st=0;st<32;st++)
            if(engine.livePattern[b][i][st])n++; }
        else for(int i=0;i<16;i++)for(int st=0;st<32;st++) if(engine.pattern[i][st])n++;
        return n;
    }
    String patternState(){ int n=patternHits();
        return n==0?"padrão vazio (silêncio)":"padrão com "+n+" hits"; }
    void clearPattern(){
        if(engine.liveMode&&engine.liveHitCount()>0){
            int gone=engine.clearLiveUndoable();
            setStatus("Padrão limpo: "+gone+" hits fora · ↩ Undo na tela Record/Trilha volta tudo");
        } else {
            for(int i=0;i<16;i++)java.util.Arrays.fill(engine.pattern[i],false);
            setStatus("Padrão limpo — PLAY toca só transporte/metronomo, silêncio");
        }
        refreshLabels(); refreshLiveUi();
    }
    /** Biblioteca de patterns (v2.40): boom bap simples so com
     *  kick+snare+hihat (ele incrementa) + os grooves antigos de kit
     *  inteiro. Aplica num toque no compasso mostrado; se o compasso
     *  ja tem hit, NUNCA apaga sem confirmar — da pra substituir so
     *  esse compasso ou somar por cima sem apagar nada. */
    void patternsDialog(){
        final int targetBar=engine.liveMode?liveGridBar():0;
        String[] items=new String[Synth.BB_NAMES.length+5];
        for(int i=0;i<Synth.BB_NAMES.length;i++)
            items[i]="Boom bap · "+Synth.BB_NAMES[i]+" — "+Synth.BB_DESC[i];
        String[] grooves={"Groove Boombap (kit inteiro)","Groove Trap (kit inteiro)",
            "Groove Funk (kit inteiro)","Groove Eletrônico (kit inteiro)","Groove Bounce (kit inteiro)"};
        System.arraycopy(grooves,0,items,Synth.BB_NAMES.length,grooves.length);
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle(engine.liveMode
                ?"Patterns de bateria — compasso "+(targetBar+1)+" de "+engine.liveBars
                :"Patterns de bateria")
            .setItems(items,(d,w)->{
                if(w<Synth.BB_NAMES.length) boomBapFlow(w,targetBar);
                else grooveFlow(w-Synth.BB_NAMES.length,targetBar);
            }).create();
        showDarkDialog(dlg);
    }
    int barHits(int bar){
        int n=0;
        if(engine.liveMode){ for(int i=0;i<16;i++)for(int st=0;st<32;st++)
            if(engine.livePattern[bar][i][st])n++; }
        else for(int i=0;i<16;i++)for(int st=0;st<32;st++) if(engine.pattern[i][st])n++;
        return n;
    }
    /** Grava pat/vel no compasso alvo (ou no pattern dos Steps sem
     *  live). Desfazivel no live: snapshot antes de mexer. */
    void commitBar(int bar,boolean[][] pat,float[][] vel){
        if(engine.liveMode){
            engine.pushLiveUndo();
            for(int i=0;i<16;i++){
                System.arraycopy(pat[i],0,engine.livePattern[bar][i],0,32);
                System.arraycopy(vel[i],0,engine.liveVel[bar][i],0,32);
            }
            if(bar==engine.liveBar) engine.syncPatternFromLive();
        }else{
            for(int i=0;i<16;i++){
                System.arraycopy(pat[i],0,engine.pattern[i],0,32);
                System.arraycopy(vel[i],0,engine.patternVel[i],0,32);
            }
        }
        refreshLabels(); refreshLiveUi(); refreshTrackUi();
    }
    boolean[][] barCopy(int bar,float[][] velOut){
        boolean[][] pat=new boolean[16][32];
        for(int i=0;i<16;i++){
            System.arraycopy(engine.liveMode?engine.livePattern[bar][i]:engine.pattern[i],0,pat[i],0,32);
            System.arraycopy(engine.liveMode?engine.liveVel[bar][i]:engine.patternVel[i],0,velOut[i],0,32);
        }
        return pat;
    }
    void boomBapFlow(int idx,int targetBar){
        int hits=barHits(targetBar);
        if(hits==0){ applyBoomBap(idx,targetBar,false); return; }
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle("Pattern no compasso "+(targetBar+1)+"?")
            .setMessage("Esse compasso já tem "+hits+" hits teus. Substituir apaga só "
                +"esse compasso (os outros ficam intactos); Somar mantém tudo e "
                +"adiciona o kick+snare+hat por cima."
                +(engine.liveMode?" Dá pra voltar com ↩ Undo na Gravar/Trilha.":""))
            .setPositiveButton("Substituir compasso",(d,w)->applyBoomBap(idx,targetBar,false))
            .setNeutralButton("Somar por cima",(d,w)->applyBoomBap(idx,targetBar,true))
            .setNegativeButton("Cancelar",null).create();
        showDarkDialog(dlg);
    }
    void applyBoomBap(int idx,int targetBar,boolean merge){
        float[][] vel=new float[16][32];
        boolean[][] pat=merge?barCopy(targetBar,vel):new boolean[16][32];
        int n=Synth.boomBap(pat,vel,idx,merge);
        commitBar(targetBar,pat,vel);
        swingPct=Synth.BB_SWING[idx];
        engine.swing=(swingPct-50)/50f;
        setStatus("Pattern Boom bap · "+Synth.BB_NAMES[idx]
            +(engine.liveMode?" no compasso "+(targetBar+1):"")
            +(merge?" somado sem apagar nada":"")
            +" — só kick+snare+hat ("+n+" hits novos), swing "+swingPct
            +"% · incrementa nos pads ou na Gravar"
            +(engine.liveMode?" · ↩ Undo volta":""));
    }
    void grooveFlow(int w,int targetBar){
        String[] names={"Groove Boombap","Groove Trap","Groove Funk","Groove Eletrônico","Groove Bounce"};
        Runnable load=()->{
            boolean[][] pat=new boolean[16][32];
            float[][] vel=new float[16][32];
            Synth.groove(pat,new int[]{2,0,1,3,1}[w]);
            for(int i=0;i<16;i++)for(int st=0;st<32;st++) if(pat[i][st]) vel[i][st]=0.9f;
            commitBar(targetBar,pat,vel);
            setStatus(names[w]+" carregado"
                +(engine.liveMode?" no compasso "+(targetBar+1):"")
                +" ("+patternHits()+" hits)"
                +(engine.liveMode?" · ↩ Undo volta":" — Limpar padrão apaga"));
        };
        int hits=barHits(targetBar);
        if(hits>0){
            AlertDialog dlg=new AlertDialog.Builder(this)
                .setTitle("Groove por cima do compasso "+(targetBar+1)+"?")
                .setMessage("O groove substitui esse compasso inteiro ("+hits
                    +" hits teus saem; os outros compassos ficam)."
                    +(engine.liveMode?" Dá pra voltar com ↩ Undo.":""))
                .setPositiveButton("Carregar groove",(d,ww)->load.run())
                .setNegativeButton("Cancelar",null).create();
            showDarkDialog(dlg);
        } else load.run();
    }
    void cycleKit(int dir){
        java.util.List<Integer> order=new java.util.ArrayList<>();
        for(int i=0;i<5;i++)order.add(i);
        if(hasImported)order.add(5);
        for(int i=0;i<customKitNames().size();i++)order.add(100+i);
        int pos=order.indexOf(kitIndex);
        if(pos<0)pos=dir>0?-1:0;
        applyKit(order.get(((pos+dir)%order.size()+order.size())%order.size()));
        setStatus("Kit: "+kitName()+" · "+patternState());
    }
    void padHit(int pad,float vel){ padHit(pad,vel,0f); }
    void padHit(int pad,float vel,float ageMs){ lastPad=pad; selectedTrack=pad;
        lightRow(pad); // linha inteira do pad acende na grade (v2.35)
        if(midi!=null) midi.flashLedPad(engine.currentBank,pad);
        if(eqOverlay!=null&&eqOverlay.getVisibility()==View.VISIBLE
                &&(eqPad!=pad||eqBank!=engine.currentBank)){
            eqBank=engine.currentBank; eqPad=pad; refreshEqUi();
        }
        // Todo toque acende NA HORA (tela ou SMC, qualquer velocity, mesmo
        // pad vazio/mudo): prova visual de que o toque chegou. O som pode
        // vir quantizado depois; o flash nao espera.
        ui.post(()->{ if(pads[pad]!=null)pads[pad].flash(false);
            if(liveOverlay!=null&&liveOverlay.getVisibility()==View.VISIBLE
                    &&padGridBtns[pad]!=null){
                padGridBtns[pad].setBackgroundColor(C_PAD_LIT);
                ui.postDelayed(this::refreshLiveUi,320);
            } });
        refreshSelPadLabel();
        // Tela do sampler aberta no banco das fatias: pad fisico toca a
        // fatia na hora (sem quantize/loop), igual cue do Serato.
        if(sampler!=null&&sampler.handlePhysicalPad(pad,vel)) return;
        if(!padHasSound(engine.currentBank,pad))
            setStatus("PAD "+(pad+1)+" do Banco "+"ABCD".charAt(engine.currentBank)
                +" esta vazio (sem som) — segura o pad pra escolher um som");
        if((shift||borracha)&&engine.liveMode){
            int bar=engine.liveBar;
            int n=engine.erasePadInBar(pad,bar);
            setStatus(n>0?("🧹 PAD"+(pad+1)+" apagado no compasso "+(bar+1)+": "+n+" hit(s) fora · restam "+engine.liveHitCount()+" · ↩ Desfazer volta")
                         :("🧹 PAD"+(pad+1)+" já estava limpo no compasso "+(bar+1)));
            refreshLiveUi(); return;
        }
        if(borracha){ setStatus("🧹 Borracha ligada — grava um loop ao vivo pra apagar hits com os pads"); return; }
        if(shift){
            boolean any=false; for(int s=0;s<32;s++) if(engine.pattern[pad][s]) any=true;
            if(any){ for(int s=0;s<32;s++) engine.pattern[pad][s]=false; setStatus("Linha do PAD"+(pad+1)+" desligada"); }
            else { engine.pattern[pad][0]=true; engine.pattern[pad][16]=true; setStatus("Linha do PAD"+(pad+1)+" ligada"); }
            return;
        }
        engine.hit(pad,vel,ageMs);
    }

    // ---------- Loops (v2.41): biblioteca obvia de loops ----------
    // Os loops dele eram dificeis de achar (enterrados em Biblioteca >
    // Categorias > Loop, e atribuir um loop voltava a tela pro Banco A).
    // Agora: botao ♪ Loops na principal com 3 abas e busca —
    // Cordas + Baixo (pares de STEMS SEPARADOS, mesmo tom/BPM: melodia
    // num pad, baixo no vizinho, tune/filtro independentes), Banco B
    // (os 16 pads de loop atuais) e Meus loops (zip dele + salvos).
    static final String[][] CORDAS={
        {"cordas01","Noite em Am","Am","90","Am9 – Fmaj7 – Cmaj7 – G6"},
        {"cordas02","Andaluza Dm","Dm","86","Dm9 – Bbmaj7 – Fmaj7 – A7"},
        {"cordas03","Cinema Cm","Cm","92","Cm9 – Abmaj7 – Ebmaj7 – G7"},
        {"cordas04","Verde Em","Em","88","Em9 – Cmaj7 – Gmaj7 – B7"},
        {"cordas05","Fumaça Gm","Gm","94","Gm9 – Ebmaj7 – Bbmaj7 – F9"},
        {"cordas06","Bossa F","F","96","Fmaj9 – Dm9 – Gm9 – C9 · com harpa"},
        {"cordas07","Pizzicato Am","Am","98","Am7 – Dm7 – E7 – Am7 · pizzicato"},
        {"cordas08","Dourada Dm","Dm","84","Dm9 – Gm9 – A7b9 – Dm9"}};
    Library.Item cordasItem(int idx,String stem){
        if(library==null)library=new Library(this);
        return library.byId("asset|loops/"+CORDAS[idx][0]+"-"+stem+".ogg");
    }
    void aboutDialog(){
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle("SMC Pad Player v2.41")
            .setMessage("Feito por @unha.wav — dj unha.\n\n"
                +"Sampler de pads pro SMC-PAD 16: bateria, loops, chop estilo "
                +"Serato, gravação em compassos e patterns boom bap.\n\n"
                +"Cordas + Baixo (♪ Loops): arranjos próprios de cordas reais "
                +"da VSCO-2 CE (Versilian Studios), licença CC0 1.0 — uso livre, "
                +"inclusive comercial. Kits embutidos também CC0 "
                +"(Boochi44 + Fischer TR-808).")
            .setPositiveButton("Fechar",null).create();
        showDarkDialog(dlg);
    }
    void loopsDialog(int initialTab){
        if(library==null)library=new Library(this);
        final int[] tab={initialTab>=0&&initialTab<3?initialTab:0};
        final AlertDialog[] dlgRef={null};
        @SuppressWarnings("unchecked") final java.util.List<Library.Item>[] shownMine=
            new java.util.List[]{new java.util.ArrayList<>()};
        final java.util.List<Integer> shownPairs=new java.util.ArrayList<>();
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(16,8,16,8);
        TextView hint=new TextView(this); hint.setTextSize(13.5f);
        box.addView(hint);
        LinearLayout tabRow=new LinearLayout(this); tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,dp(46)));
        box.addView(tabRow);
        EditText search=new EditText(this);
        search.setHint("Buscar loop… (ex.: am, 90, pizz, drums, stem)");
        box.addView(search);
        ListView list=new ListView(this);
        list.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            (int)(getResources().getDisplayMetrics().heightPixels*0.52)));
        box.addView(list);
        Button goB=new Button(this); styleLight(goB,false); goB.setAllCaps(false);
        goB.setText("Ir pro Banco B (tocar os loops nos pads)");
        goB.setOnClickListener(v->{ if(dlgRef[0]!=null)dlgRef[0].dismiss();
            stopPreviewUi(null); setPadBank(1,""); });
        box.addView(goB);
        final Button[] tabBtns=new Button[3];
        Runnable refill=()->{
            for(int ti=0;ti<3;ti++)if(tabBtns[ti]!=null)styleLight(tabBtns[ti],tab[0]==ti);
            goB.setVisibility(tab[0]==1?View.VISIBLE:View.GONE);
            String q=search.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
            java.util.List<String> labels=new java.util.ArrayList<>();
            if(tab[0]==0){
                shownPairs.clear();
                for(int i=0;i<CORDAS.length;i++){
                    String[] c=CORDAS[i];
                    String hay=(c[1]+" "+c[2]+" "+c[3]+" bpm "+c[4]+" cordas melodia baixo")
                        .toLowerCase(java.util.Locale.ROOT);
                    if(!q.isEmpty()&&!hay.contains(q))continue;
                    shownPairs.add(i);
                    labels.add("♪ "+c[1]+" · "+c[2]+" · "+c[3]+" BPM"
                        +"\n"+c[4]+"\nmelodia + baixo separados (stems) · CC0 · toca pra abrir");
                }
                if(labels.isEmpty())labels.add("Nenhum par nessa busca");
                hint.setText("Cordas + Baixo: "+shownPairs.size()+" pares · melodia e baixo "
                    +"são faixas separadas no mesmo tom/BPM — tune/filtro de cada uma é independente");
            }else if(tab[0]==1){
                for(int pad=0;pad<16;pad++){
                    Engine.Sound snd=engine.bankB[pad];
                    String nm=snd==null?"vazio":padDisplayName(1,pad);
                    if(!q.isEmpty()&&!(("pad"+(pad+1)+" "+nm).toLowerCase(java.util.Locale.ROOT).contains(q)))
                        continue;
                    labels.add("PAD"+(pad+1)+" · "+nm
                        +(engine.isLoopOn(pad)?" · ● ligado":"")
                        +(snd!=null&&snd.nativeBpm>0?" · "+(int)snd.nativeBpm+" BPM":"")
                        +(snd==null?"":"\ntoca pra ouvir"));
                }
                if(labels.isEmpty())labels.add("Nenhum pad nessa busca");
                hint.setText("Banco B agora: os 16 loops dos pads (liga/desliga no compasso tocando no pad)");
            }else{
                shownMine[0]=new java.util.ArrayList<>();
                for(Library.Item it:library.all()){
                    if(it.source.equals("asset"))continue; // embutido CC0 fica na aba Cordas
                    if(it.cat!=Importer.Cat.LOOP&&!library.isDerived(it))continue;
                    String hay=(it.name+" "+it.entry).toLowerCase(java.util.Locale.ROOT);
                    if(!q.isEmpty()&&!hay.contains(q))continue;
                    shownMine[0].add(it);
                }
                shownMine[0].sort((a,b)->a.name.compareToIgnoreCase(b.name));
                for(Library.Item it:shownMine[0]){
                    String origem=library.isDerived(it)?"salvo no app":"do teu zip";
                    labels.add(it.name+(it.bpm>0?" · "+(int)it.bpm+" BPM":"")
                        +"\n"+origem+" · toca pra ouvir / pôr no Banco B / chopar");
                }
                if(labels.isEmpty())labels.add(library.hasImported()
                    ?"Nenhum loop teu nessa busca"
                    :"Nenhum loop teu ainda — importa teu ZIP na Biblioteca que os loops dele aparecem aqui");
                hint.setText("Meus loops: "+shownMine[0].size()
                    +" loops/stems do teu zip e salvos no app");
            }
            list.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels));
        };
        String[] tabNames={"Cordas + Baixo","Banco B","Meus loops"};
        for(int ti=0;ti<3;ti++){ final int t=ti;
            Button tb=new Button(this); tb.setText(tabNames[ti]); tb.setTextSize(12.5f);
            tb.setAllCaps(false); tb.setSingleLine(true);
            tb.setMinWidth(0); tb.setMinimumWidth(0); tb.setMinHeight(0); tb.setMinimumHeight(0);
            tb.setPadding(dp(2),0,dp(2),0); styleLight(tb,tab[0]==t);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(
                0,ViewGroup.LayoutParams.MATCH_PARENT,1f);
            lp.setMargins(dp(3),dp(4),dp(3),dp(4)); tb.setLayoutParams(lp);
            tb.setOnClickListener(v->{ stopPreviewUi(null); tab[0]=t; refill.run(); });
            tabBtns[ti]=tb; tabRow.addView(tb);
        }
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){ refill.run(); }
            public void afterTextChanged(android.text.Editable s){}
        });
        list.setOnItemClickListener((parent,view,pos,id)->{
            if(tab[0]==0){
                if(pos>=shownPairs.size())return;
                if(dlgRef[0]!=null)dlgRef[0].dismiss();
                cordasPairDialog(shownPairs.get(pos));
            }else if(tab[0]==1){
                // pos e o indice na lista filtrada; acha o pad pelo rotulo
                String label=String.valueOf(list.getAdapter().getItem(pos));
                try{
                    int pad=Integer.parseInt(label.substring(3,label.indexOf(' ')))-1;
                    Engine.Sound snd=engine.bankB[pad];
                    if(snd==null){ setStatus("PAD"+(pad+1)+" do Banco B está vazio — "
                        +"põe um loop da aba Cordas + Baixo ou Meus loops"); return; }
                    engine.previewSound(snd);
                    setStatus("Ouvindo PAD"+(pad+1)+" do Banco B: "+padDisplayName(1,pad));
                }catch(Exception ignored){}
            }else{
                if(pos>=shownMine[0].size())return;
                Library.Item it=shownMine[0].get(pos);
                previewLoopItem(it);
                myLoopActions(it,dlgRef);
            }
        });
        refill.run();
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle("♪ Loops")
            .setView(box)
            .setNegativeButton("Fechar",null).create();
        dlg.setOnDismissListener(dd->stopPreviewUi(null));
        dlgRef[0]=dlg; safeShow(dlg);
        if(dlg.getWindow()!=null)dlg.getWindow().setLayout(
            (int)(getResources().getDisplayMetrics().widthPixels*0.94),
            (int)(getResources().getDisplayMetrics().heightPixels*0.94));
    }
    void previewLoopItem(Library.Item it){
        setStatus("Ouvindo: "+it.name);
        new Thread(()->{ Engine.Sound snd=library.decode(it,true);
            ui.post(()->{ if(snd!=null){ engine.previewSound(snd);
                    setStatus("Ouvindo: "+it.name+snd.procInfo()); }
                else setStatus("Não consegui decodificar "+it.name); }); }).start();
    }
    void myLoopActions(Library.Item it,AlertDialog[] parentDlg){
        String lic=it.license!=null&&!it.license.isEmpty()
            ?"\nLicença: "+it.license+(it.creator!=null?" · "+it.creator:""):"";
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle(it.name+(it.bpm>0?" · "+(int)it.bpm+" BPM":""))
            .setMessage((library.isDerived(it)?"Loop salvo no app.":"Loop/stem do teu zip.")+lic)
            .setItems(new String[]{"▶ Ouvir de novo","Pôr no Banco B…",
                "Chopar no Sampler (16 fatias)"},(d,w)->{
                if(w==0)previewLoopItem(it);
                else if(w==1){ if(parentDlg[0]!=null)parentDlg[0].dismiss(); choosePadFor(it); }
                else { if(parentDlg[0]!=null)parentDlg[0].dismiss(); chopLoopItem(it); }
            })
            .setNegativeButton("Voltar",null).create();
        showDarkDialog(dlg);
    }
    /** Manda o loop inteiro pro Sampler (16 fatias nos pads, pitch por pad). */
    void chopLoopItem(Library.Item it){
        stopPreviewUi(null);
        setStatus("Carregando "+it.name+" no Sampler…");
        new Thread(()->{ Engine.Sound snd=library.decodeFull(it);
            ui.post(()->{
                if(snd==null){ setStatus("Não consegui decodificar "+it.name); return; }
                sampler.setSource(snd,it.name,null);
                sampler.open();
                setStatus("Sampler: "+it.name+" · 16 fatias pro Banco "
                    +"ABCD".charAt(sampler.bank)+" — arrasta os cortes na waveform");
                sampler.applyToBank(sampler.bank,true,null);
            }); }).start();
    }
    void cordasPairDialog(int idx){
        String[] c=CORDAS[idx];
        String[] items={"▶ Ouvir melodia (cordas)","▶ Ouvir baixo",
            "▶ Ouvir os dois juntos",
            "Pôr o par no Banco B (melodia + baixo em pads vizinhos)…",
            "Só a melodia no Banco B…","Só o baixo no Banco B…",
            "Chopar a melodia no Sampler","Chopar o baixo no Sampler"};
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle("♪ "+c[1]+" · "+c[2]+" · "+c[3]+" BPM")
            .setMessage(c[4]+"\n4 compassos. Melodia e baixo são faixas SEPARADAS "
                +"no mesmo tom/BPM: cada uma vai pro seu pad e o tune/filtro/FX "
                +"de cada pad é independente. Licença CC0 1.0 (cordas VSCO-2 CE, "
                +"Versilian Studios) — uso livre, inclusive comercial.")
            .setItems(items,(d,w)->{
                Library.Item mel=cordasItem(idx,"melodia"), bas=cordasItem(idx,"baixo");
                if(mel==null||bas==null){ setStatus("Loop embutido não achei — reinstala o app"); return; }
                switch(w){
                    case 0: previewLoopItem(mel); cordasPairDialog(idx); break;
                    case 1: previewLoopItem(bas); cordasPairDialog(idx); break;
                    case 2: previewCordasPair(idx); cordasPairDialog(idx); break;
                    case 3: choosePairPad(idx); break;
                    case 4: choosePadFor(mel); break;
                    case 5: choosePadFor(bas); break;
                    case 6: chopLoopItem(mel); break;
                    case 7: chopLoopItem(bas); break;
                }
            })
            .setNegativeButton("Voltar",(d,w)->loopsDialog(0)).create();
        showDarkDialog(dlg);
    }
    /** Preview dos dois stems somados SO pra ouvir; nos pads continuam separados. */
    void previewCordasPair(int idx){
        setStatus("Ouvindo "+CORDAS[idx][1]+" (melodia + baixo)…");
        new Thread(()->{
            Engine.Sound mel=library.decodeFull(cordasItem(idx,"melodia"));
            Engine.Sound bas=library.decodeFull(cordasItem(idx,"baixo"));
            ui.post(()->{
                if(mel==null||bas==null){ setStatus("Não consegui decodificar o par"); return; }
                int frames=Math.min(mel.frames(),bas.frames());
                float[] mix=new float[frames*2];
                for(int i=0;i<frames;i++)for(int ch=0;ch<2;ch++){
                    float a=mel.data[(mel.offset()+i)*mel.channels+Math.min(ch,mel.channels-1)];
                    float b=bas.data[(bas.offset()+i)*bas.channels+Math.min(ch,bas.channels-1)];
                    mix[i*2+ch]=Math.max(-1f,Math.min(1f,a+b));
                }
                Engine.Sound s=new Engine.Sound(mix,2,CORDAS[idx][1]);
                try{ s.nativeBpm=Double.parseDouble(CORDAS[idx][3]); }catch(Exception ignored){}
                engine.previewSound(s);
            }); }).start();
    }
    void choosePairPad(int idx){
        String[] labels=new String[15];
        for(int pad=0;pad<15;pad++){
            String a=engine.bankB[pad]==null?"vazio":padDisplayName(1,pad);
            String b=engine.bankB[pad+1]==null?"vazio":padDisplayName(1,pad+1);
            labels[pad]="PAD"+(pad+1)+" melodia + PAD"+(pad+2)+" baixo  ("+a+" / "+b+")";
        }
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle(CORDAS[idx][1]+" → quais pads do Banco B?")
            .setItems(labels,(d,w)->assignCordasPair(idx,w))
            .setNegativeButton("Voltar",(d,w)->cordasPairDialog(idx)).create();
        showDarkDialog(dlg);
    }
    void assignCordasPair(int idx,int pad){
        stopPreviewUi(null);
        Library.Item mel=cordasItem(idx,"melodia"), bas=cordasItem(idx,"baixo");
        setStatus("Carregando "+CORDAS[idx][1]+" no Banco B…");
        new Thread(()->{
            Engine.Sound ms=library.decode(mel,true), bs=library.decode(bas,true);
            ui.post(()->{
                if(ms==null||bs==null){ setStatus("Não consegui decodificar o par"); return; }
                engine.bankB[pad]=ms; engine.bankB[pad+1]=bs;
                assignments.put("1_"+pad,mel.id); assignmentSounds.put("1_"+pad,ms);
                assignments.put("1_"+(pad+1),bas.id); assignmentSounds.put("1_"+(pad+1),bs);
                persistAssignments();
                engine.restartLoopIfOn(pad); engine.restartLoopIfOn(pad+1);
                engine.currentBank=1; lastPad=pad;
                try{ engine.bpm=Double.parseDouble(CORDAS[idx][3]); }catch(Exception ignored){}
                refreshLabels();
                setStatus("♪ "+CORDAS[idx][1]+" no Banco B: PAD"+(pad+1)+" melodia + PAD"
                    +(pad+2)+" baixo ("+CORDAS[idx][2]+" "+CORDAS[idx][3]+" BPM, BPM ajustado) "
                    +"— toca nos pads pra ligar/desligar; tune/filtro de cada um é independente");
                engine.previewSound(ms);
            }); }).start();
    }

    // ---------- import / biblioteca ----------
    void pickZip(){
        if(library==null) library=new Library(this);
        // Já importado: abre o menu da biblioteca em vez de reimportar em silêncio.
        if(library.hasImported()&&pickerPad<0){ openLibrary(); return; }
        pickZipForce();
    }
    void pickZipForce(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*"); i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/zip","application/x-zip-compressed","audio/*"});
        try{ startActivityForResult(i,42); }
        catch(Exception e){ showImportError("Não consegui abrir o seletor de arquivos: "+e.getMessage()); }
    }
    void showImportError(String msg){
        ui.post(()->{ setStatus("Erro importando: "+msg);
            Toast.makeText(this,"Erro importando: "+msg,Toast.LENGTH_LONG).show();
            new AlertDialog.Builder(this).setTitle("Importação falhou")
                .setMessage(msg+"\n\nConfere se é o .zip do pack e tenta de novo pelo botão Biblioteca ZIP.")
                .setPositiveButton("OK",null).show(); });
    }
    /** Menu da biblioteca: categorias com contagem, busca, preview, atribuir/montar. */
    void openLibrary(){ openLibrary(-1); }
    void openLibrary(int initialTab){
        if(library==null) library=new Library(this);
        final Importer.Cat[] selCat={Importer.Cat.KICK};
        final Library.Item[] chosen={null};
        final int[] tab={initialTab>=0&&initialTab<3?initialTab:(library.hasImported()?1:0)}; // 0 Categorias 1 Beats 2 Kits
        final java.util.List<Library.Group> groups=library.groups();
        final AlertDialog[] libDlg={null};
        @SuppressWarnings("unchecked") final java.util.List<Library.Group>[] shownGroups=new java.util.List[]{new java.util.ArrayList<>()};
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(16,8,16,8);
        TextView hint=new TextView(this); hint.setTextSize(14);
        hint.setText(library.hasImported()
            ? "Biblioteca · "+library.importedCount()+" samples"
            : "Sem zip importado");
        box.addView(hint);
        LinearLayout tabRow=new LinearLayout(this); tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tabRowLp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(46));
        tabRowLp.setMargins(0,dp(6),0,dp(6)); tabRow.setLayoutParams(tabRowLp);
        box.addView(tabRow);
        EditText search=new EditText(this); search.setHint("Buscar sample… (ex.: kick, snare, moog, loop)");
        box.addView(search);
        HorizontalScrollView catScroll=new HorizontalScrollView(this);
        catScroll.setHorizontalScrollBarEnabled(false);
        catScroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(42)));
        LinearLayout catRow=new LinearLayout(this); catRow.setOrientation(LinearLayout.HORIZONTAL);
        catRow.setGravity(Gravity.CENTER_VERTICAL);
        catRow.setLayoutParams(new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.MATCH_PARENT));
        catScroll.addView(catRow); box.addView(catScroll);
        ListView list=new ListView(this);
        list.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            (int)(getResources().getDisplayMetrics().heightPixels*0.52)));
        box.addView(list);
        @SuppressWarnings("unchecked") final java.util.List<Library.Item>[] shown=new java.util.List[]{new java.util.ArrayList<>()};
        final Button[] tabBtns=new Button[3];
        Runnable refill=()->{
            for(int ti=0;ti<3;ti++) if(tabBtns[ti]!=null) styleLight(tabBtns[ti],tab[0]==ti);
            if(tab[0]>0){
                String q=search.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
                shownGroups[0]=new java.util.ArrayList<>();
                for(Library.Group g:groups){
                    if(tab[0]==2&&!g.beat)continue;
                    if(!q.isEmpty()&&!g.title.toLowerCase(java.util.Locale.ROOT).contains(q))continue;
                    shownGroups[0].add(g);
                }
                java.util.List<String> gl=new java.util.ArrayList<>();
                String flow=getSharedPreferences("flow",MODE_PRIVATE).getString("title","");
                for(Library.Group g:shownGroups[0]){
                    int loops=0,hits=0;
                    for(Library.Item it:g.items){ if(it.cat==Importer.Cat.LOOP)loops++; else hits++; }
                    gl.add((g.title.equals(flow)?"● ":"")+(g.beat?"♪ ":"📁 ")+g.title
                        +(g.bpm>0?" · "+(int)g.bpm+" BPM":"")
                        +"\n"+g.items.size()+" elementos · "+hits+" hits · "+loops+" loops/stems que casam");
                }
                if(gl.isEmpty())gl.add(library.hasImported()?"Nenhum beat/pasta nessa busca":"Importa o zip pra ver os Beats pré-montados do pack");
                final java.util.List<Library.Group> rowGroups=new java.util.ArrayList<>(shownGroups[0]);
                list.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,gl){
                    public android.view.View getView(int pos,android.view.View cv,android.view.ViewGroup parent){
                        LinearLayout row=new LinearLayout(MainActivity.this);
                        row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                        TextView tv=new TextView(MainActivity.this); tv.setText(gl.get(pos)); tv.setTextSize(15);
                        tv.setPadding(16,14,8,14);
                        row.addView(tv,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
                        if(pos<rowGroups.size()){
                            Button load=new Button(MainActivity.this); styleLight(load,false); load.setTextSize(12); load.setMinHeight(0); load.setMinimumHeight(0); load.setText("▶ Carregar"); load.setAllCaps(false);
                            final Library.Group g=rowGroups.get(pos);
                            load.setOnClickListener(v->guard("carregar "+g.title,()->{
                                if(libDlg[0]!=null)libDlg[0].dismiss(); loadGroup(g); }));
                            row.addView(load);
                        }
                        return row;
                    }});
                hint.setText((tab[0]==1
                    ? "Beats/Pastas do pack: toca num fluxo pra ver os elementos que casam"
                    : "Kits prontos: cada Beat carrega kick/snare/hat/loops combinando num toque")
                    +" · "+shownGroups[0].size()+" fluxos · "+library.importedCount()+" samples importados"
                    +(shownGroups[0].isEmpty()?" · lista vazia: "+(library.hasImported()?"nenhum fluxo nessa busca":"zip ainda não importado"):""));
                return;
            }
            shown[0]=library.filter(selCat[0],search.getText().toString());
            java.util.List<String> labels=new java.util.ArrayList<>();
            for(Library.Item it:shown[0]){
                String folder=it.entry.contains("/")?it.entry.substring(0,it.entry.lastIndexOf('/')):"";
                if(folder.length()>42)folder="…"+folder.substring(folder.length()-41);
                labels.add(it.name+(it.bpm>0?" · "+(int)it.bpm+" BPM":"")
                    +(it.source.equals("asset")?" · embutido CC0":"")
                    +(folder.isEmpty()||it.source.equals("asset")?"":"\n"+folder));
            }
            if(labels.isEmpty())labels.add("Nenhum sample nessa categoria/busca");
            list.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels));
            hint.setText((selCat[0]==null?"Todas":catLabel(selCat[0]))+": "+shown[0].size()
                +" opções · toca pra ouvir · depois 'Usar num pad'");
        };
        String[] tabNames={"Categorias","Beats","Kits"};
        for(int ti=0;ti<3;ti++){ final int t=ti;
            Button tb=new Button(this); tb.setText(tabNames[ti]); tb.setTextSize(12.5f);
            tb.setAllCaps(false); tb.setSingleLine(true); tb.setMaxLines(1);
            tb.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tb.setMinWidth(0); tb.setMinimumWidth(0); tb.setMinHeight(0); tb.setMinimumHeight(0);
            tb.setPadding(dp(2),0,dp(2),0);
            styleLight(tb,tab[0]==t);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f);
            lp.setMargins(dp(3),0,dp(3),0); tb.setLayoutParams(lp);
            tb.setOnClickListener(v->{ stopPreviewUi(null); tab[0]=t; refill.run(); });
            tabBtns[ti]=tb; tabRow.addView(tb);
        }
        refill.run(); // aplica estado ativo das abas recem-criadas
        java.util.Map<Importer.Cat,Integer> counts=library.counts();
        Button allBtn=new Button(this); styleLight(allBtn,false); allBtn.setTextSize(12); allBtn.setMinHeight(0); allBtn.setMinimumHeight(0); allBtn.setText("Todas ("+library.all().size()+")"); allBtn.setTextSize(12);
        allBtn.setOnClickListener(v->{ tab[0]=0; selCat[0]=null; refill.run(); }); catRow.addView(allBtn);
        for(Importer.Cat c:catOrder()){
            int n=counts.getOrDefault(c,0); if(n==0)continue;
            Button cb=new Button(this); styleLight(cb,false); cb.setTextSize(12); cb.setMinHeight(0); cb.setMinimumHeight(0); cb.setText(catLabel(c)+" ("+n+")"); cb.setTextSize(12);
            cb.setOnClickListener(v->{ tab[0]=0; selCat[0]=c; refill.run(); }); catRow.addView(cb);
        }
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){ refill.run(); }
            public void afterTextChanged(android.text.Editable s){}
        });
        list.setOnItemClickListener((parent,view,pos,id)->{
            if(tab[0]>0){ if(pos<shownGroups[0].size()){ Library.Group g=shownGroups[0].get(pos);
                if(libDlg[0]!=null)libDlg[0].dismiss();
                guard("abrir "+g.title,()->openGroup(g)); } return; }
            if(pos>=shown[0].size())return;
            Library.Item it=shown[0].get(pos); chosen[0]=it; setStatus("Ouvindo: "+it.name);
            new Thread(()->{ Engine.Sound snd=library.decode(it,it.cat==Importer.Cat.LOOP);
                ui.post(()->{ if(snd!=null){ engine.previewSound(snd); setStatus("Ouvindo: "+it.name+snd.procInfo()); }
                    else setStatus("Não consegui decodificar "+it.name); }); }).start();
        });
        refill.run();
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle("Biblioteca de samples")
            .setView(box)
            .setPositiveButton("Usar num pad",(d,w)->{
                if(chosen[0]==null){ setStatus("Toca num sample primeiro pra ouvir e escolher"); openLibrary(); }
                else choosePadFor(chosen[0]);
            })
            .setNeutralButton("Montar kit",(d,w)->kitsDialog())
            .setNegativeButton("Fechar",null)
            .create();
        // Botão extra de importar outro zip dentro do menu
        dlg.setOnShowListener(dd->{
            Button impBtn=new Button(this); styleLight(impBtn,false); impBtn.setTextSize(12); impBtn.setMinHeight(0); impBtn.setMinimumHeight(0); impBtn.setText(library.hasImported()?"Importar outro ZIP":"Importar ZIP");
            impBtn.setOnClickListener(v->{ dlg.dismiss(); pickZipForce(); });
            catRow.addView(impBtn,0);
        });
        dlg.setOnDismissListener(dd->stopPreviewUi(null));
        libDlg[0]=dlg; safeShow(dlg);
        if(dlg.getWindow()!=null)dlg.getWindow().setLayout(
            (int)(getResources().getDisplayMetrics().widthPixels*0.94),
            (int)(getResources().getDisplayMetrics().heightPixels*0.94));
    }

    final java.util.concurrent.atomic.AtomicInteger previewToken=new java.util.concurrent.atomic.AtomicInteger();
    void stopPreviewUi(String why){ previewToken.incrementAndGet(); engine.stopPreview();
        if(why!=null)setStatus(why); }
    byte[] wavBytes(Engine.Sound s){
        int ch=s.channels, frames=s.frames(), dataLen=frames*ch*2;
        java.io.ByteArrayOutputStream bos=new java.io.ByteArrayOutputStream();
        try{
            bos.write(new byte[]{'R','I','F','F'}); write32(bos,36+dataLen);
            bos.write(new byte[]{'W','A','V','E','f','m','t',' '});
            write32(bos,16); write16(bos,1); write16(bos,ch);
            write32(bos,Engine.SR); write32(bos,Engine.SR*ch*2);
            write16(bos,ch*2); write16(bos,16);
            bos.write(new byte[]{'d','a','t','a'}); write32(bos,dataLen);
            int base=s.offset()*ch;
            for(int i=base;i<base+frames*ch;i++){
                int x=(int)(Math.max(-1f,Math.min(1f,s.data[i]))*32767f); write16(bos,x); }
        }catch(Exception ignored){}
        return bos.toByteArray();
    }
    void write16(java.io.ByteArrayOutputStream b,int v){ b.write(v&0xff); b.write((v>>8)&0xff); }
    void write32(java.io.ByteArrayOutputStream b,int v){ write16(b,v); write16(b,v>>16); }
    void choosePadFor(Library.Item it){
        boolean loop=it.cat==Importer.Cat.LOOP;
        String[] labels=new String[16];
        for(int i=0;i<16;i++) labels[i]="PAD"+(i+1)+(loop?" · Loop":" · "+PAD_ROLES[i]);
        new AlertDialog.Builder(this)
            .setTitle(it.name+" → qual pad? (Banco "+(loop?"B":"A")+")")
            .setItems(labels,(d,w)->assignSample(loop?1:0,w,it))
            .setNegativeButton("Voltar",(d,w)->openLibrary()).show();
    }
    /** Detalhe de um fluxo (Beat/pasta): elementos, preview, carregar inteiro. */
    void openGroup(Library.Group g){
        final Library.Item[] chosen={null};
        java.util.List<String> labels=new java.util.ArrayList<>();
        for(Library.Item it:g.items)
            labels.add(roleLabel(it)+" · "+it.name+(it.bpm>0?" · "+(int)it.bpm+" BPM":""));
        ListView list=new ListView(this);
        list.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels));
        list.setOnItemClickListener((parent,view,pos,id)->{
            if(pos<0||pos>=g.items.size())return;
            Library.Item it=g.items.get(pos); chosen[0]=it; setStatus("Ouvindo: "+it.name);
            new Thread(()->{ Engine.Sound snd=library.decode(it,it.cat==Importer.Cat.LOOP);
                ui.post(()->{ if(snd!=null){ engine.previewSound(snd); setStatus("Ouvindo: "+it.name+snd.procInfo()); } }); }).start();
        });
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.addView(list,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,(int)(getResources().getDisplayMetrics().heightPixels*0.55)));
        Button useBtn=new Button(this); styleLight(useBtn,false); useBtn.setTextSize(12); useBtn.setMinHeight(0); useBtn.setMinimumHeight(0); useBtn.setText("Usar elemento num pad"); useBtn.setAllCaps(false);
        box.addView(useBtn);
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle((g.beat?"♪ ":"📁 ")+g.title+(g.bpm>0?" · "+(int)g.bpm+" BPM":""))
            .setView(box)
            .setPositiveButton("Carregar beat inteiro",(d,w)->guard("carregar "+g.title,()->loadGroup(g)))
            .setNeutralButton("Ouvir conjunto",(d,w)->previewGroup(g))
            .setNegativeButton("Voltar",(d,w)->openLibrary())
            .create();
        useBtn.setOnClickListener(v->{ if(chosen[0]==null)setStatus("Toca num elemento primeiro pra ouvir/escolher");
            else { dlg.dismiss(); choosePadFor(chosen[0]); } });
        dlg.setOnDismissListener(dd->stopPreviewUi(null));
        safeShow(dlg);
        if(dlg.getWindow()!=null)dlg.getWindow().setLayout(
            (int)(getResources().getDisplayMetrics().widthPixels*0.94),
            (int)(getResources().getDisplayMetrics().heightPixels*0.9));
    }
    String roleLabel(Library.Item it){
        String n=it.name.toLowerCase(java.util.Locale.ROOT);
        if(n.contains("fullmix")||n.contains("full mix"))return "Full Mix";
        if(n.contains("drums"))return "Drums (loop)";
        switch(it.cat){
            case KICK:return "Kick"; case SNARE:return "Snare"; case CLAP:return "Clap";
            case HAT:return "Hat"; case OHAT:return "Open Hat"; case SHAKER:return "Shaker";
            case PERC:return "Perc"; case BASS:return "Bass/808"; case STAB:return "Stab";
            case MELO:return "Melodia"; case LOOP:return "Loop/Stem"; case TEXTURE:return "Textura";
            case VOCAL:return "Vocal"; default:return "Elemento";
        }
    }

    /** Limpa um banco inteiro: sons, loops ligados e atribuições salvas dele.
     *  Sem isso, carregar um beat/kit novo só sobrescrevia os pads com
     *  categoria exata e o resto ficava com rótulo/som do kit anterior. */
    void clearBank(int bank){
        Engine.Sound[] arr=bankArray(bank);
        if(bank==1)engine.suspendLoopsForBankSwap(); // ligado continua ligado
        for(int i=0;i<16;i++){
            arr[i]=null;
            assignments.remove(bank+"_"+i);
            assignmentSounds.remove(bank+"_"+i);
        }
    }
    /** Limpa os 4 bancos A-D de uma vez (sons, loops, atribuicoes salvas). */
    void clearAllBanks(){ for(int b=0;b<4;b++) clearBank(b); }
    /** Fatia um stem em one-shot (chop) pra completar o Banco A. */
    Engine.Sound sliceSound(Engine.Sound snd,int idx,int parts,String name){
        if(snd==null||snd.frames()<2048) return null;
        int frames=snd.frames(), ch=snd.channels;
        int start=(int)((long)frames*(idx%parts)/parts);
        int end=(int)((long)frames*((idx%parts)+1)/parts);
        if(end-start<1024) return null;
        float[] d=new float[(end-start)*ch];
        System.arraycopy(snd.data,(snd.offset()+start)*ch,d,0,d.length);
        int fade=Math.min(256,(end-start)/4);
        for(int f=0;f<fade;f++){ float g=(float)f/fade;
            for(int c=0;c<ch;c++){ d[f*ch+c]*=g; d[d.length-(f+1)*ch+c]*=g; } }
        return Decode.finish(new Engine.Sound(d,ch,name));
    }
    /** Categoria efetiva pelo nome (stems melódicos viram função no Banco A). */
    Importer.Cat effectiveCat(Library.Item it){
        String n=it.name.toLowerCase(java.util.Locale.ROOT);
        if(n.contains("huh")||n.contains("vox")||n.contains("vocal"))return Importer.Cat.VOCAL;
        if(n.contains("bass")||n.contains("sub"))return Importer.Cat.BASS;
        if(n.contains("ep")||n.contains("guitar")||n.contains("keys")||n.contains("piano")
            ||n.contains("horn")||n.contains("string")||n.contains("chord"))return Importer.Cat.MELO;
        if(n.contains("crackle")||n.contains("sauce")||n.contains("atmos"))return Importer.Cat.TEXTURE;
        return it.cat;
    }
    boolean isStemOnly(Library.Item it){
        String n=it.name.toLowerCase(java.util.Locale.ROOT);
        return n.contains("fullmix")||n.contains("full mix")||n.contains("drums");
    }
    /** Pads preferidos por função; extras caem no próximo pad livre da lista. */
    int[] padPrefs(Importer.Cat c){
        switch(c){
            case KICK:return new int[]{0,1};
            case SNARE:return new int[]{2,3};
            case CLAP:return new int[]{3,2};
            case HAT:return new int[]{4,5,6,7};
            case OHAT:return new int[]{5,4,6};
            case SHAKER:return new int[]{6,7,5};
            case PERC:return new int[]{7,6,3};
            case VOCAL:return new int[]{7,12,13,3};
            case BASS:return new int[]{8,9,10,11};
            case STAB:return new int[]{12,13,14};
            case MELO:return new int[]{13,14,12,15};
            case TEXTURE:return new int[]{15,14,13};
            default:return new int[]{7,12,13,14,15,3,6};
        }
    }
    /** Carrega o fluxo inteiro: LIMPA Bancos A+B, hits por função no A
     *  (extras e stems melódicos preenchem pads livres; o que sobra fica
     *  vazio rotulado pela função), stems/loops no B, BPM do beat. */
    void loadGroup(Library.Group g){
        engine.stopPreview();
        if(g==null||g.items.isEmpty()){ setStatus("Esse fluxo está vazio — importa o zip de novo"); return; }
        final int gen=loadGen.incrementAndGet();
        // limpa já na tela: nenhum rótulo do kit anterior sobrevive ao load,
        // em nenhum banco (A-D); C/D ficam vazios por funcao
        clearAllBanks();
        kitIndex=5; customKitName=g.title; engine.currentBank=0;
        persistAssignments(); refreshLabels();
        setStatus("Carregando "+g.title+"… (bancos A-D limpos, foco no Banco A)");
        new Thread(()->{ try{
            java.util.List<Library.Item> hits=new java.util.ArrayList<>();
            java.util.List<Library.Item> melodicStems=new java.util.ArrayList<>();
            java.util.List<Library.Item> loops=new java.util.ArrayList<>();
            for(Library.Item it:g.items){
                boolean loopCat=it.cat==Importer.Cat.LOOP;
                if(loopCat)loops.add(it);
                if(isStemOnly(it))continue;              // FullMix/Drums: só Banco B
                if(loopCat)melodicStems.add(it);         // EP/Guitar/Bass: também preenchem o A
                else hits.add(it);
            }
            loops.sort((a,b)->Integer.compare(loopRank(a),loopRank(b)));
            // Banco A: hits primeiro, stems melódicos depois; todo elemento
            // ganha um pad (preferido ou próximo livre), nada fica de fora.
            Engine.Sound[] newA=new Engine.Sound[16];
            String[] newAssignA=new String[16];
            hits.sort((a,b)->a.name.compareToIgnoreCase(b.name)); // Hat01 antes de Hat02
            java.util.List<Library.Item> queue=new java.util.ArrayList<>(hits);
            queue.addAll(melodicStems);
            int filled=0;
            java.util.Set<String> usedIds=new java.util.HashSet<>();
            java.util.List<Engine.Sound> stemSounds=new java.util.ArrayList<>();
            java.util.List<String> stemNames=new java.util.ArrayList<>();
            for(Library.Item it:queue){
                int pad=-1;
                for(int cand:padPrefs(effectiveCat(it))) if(newA[cand]==null){ pad=cand; break; }
                if(pad<0) for(int cand=0;cand<16;cand++) if(newA[cand]==null){ pad=cand; break; }
                if(pad<0)break;
                Engine.Sound snd=library.decode(it,false); if(snd==null)continue;
                newA[pad]=snd; newAssignA[pad]=it.id; filled++; usedIds.add(it.id);
                if(it.cat==Importer.Cat.LOOP){ stemSounds.add(snd); stemNames.add(it.name); }
            }
            // ---- Completar o Banco A ate 16 pads, musicalmente ----
            // 1) itens relacionados do mesmo beat fora do grupo (ex.: Bonus_Beat_05)
            String prefix=g.title.replaceAll("\\(.*$","").trim();
            if(filled<16&&prefix.length()>=4){
                for(Library.Item it:library.all()){
                    if(filled>=16)break;
                    if(usedIds.contains(it.id)||it.source.equals("asset"))continue;
                    if(!(it.entry.contains(prefix)||it.name.contains(prefix)))continue;
                    if(it.cat==Importer.Cat.LOOP&&isStemOnly(it))continue;
                    int pad=-1;
                    for(int cand:padPrefs(effectiveCat(it))) if(newA[cand]==null){ pad=cand; break; }
                    if(pad<0)continue;
                    Engine.Sound snd=library.decode(it,false); if(snd==null)continue;
                    newA[pad]=snd; newAssignA[pad]=it.id; filled++; usedIds.add(it.id);
                    if(it.cat==Importer.Cat.LOOP){ stemSounds.add(snd); stemNames.add(it.name); }
                }
            }
            // 2) chops dos stems (bass/melodia) pros pads melodicos vazios
            for(int pad=0;pad<16&&filled<16;pad++){
                if(newA[pad]!=null)continue;
                Importer.Cat c=PAD_CATS_A[pad];
                if(!(c==Importer.Cat.BASS||c==Importer.Cat.MELO||c==Importer.Cat.STAB||c==Importer.Cat.TEXTURE))continue;
                // stem preferido: bass pros pads de bass, melodia pros demais
                int si=-1;
                for(int i=0;i<stemNames.size();i++){
                    String n=stemNames.get(i).toLowerCase(java.util.Locale.ROOT);
                    boolean bassStem=n.contains("bass")||n.contains("sub");
                    if(c==Importer.Cat.BASS?bassStem:!bassStem){ si=i; break; }
                }
                if(si<0&&!stemSounds.isEmpty())si=0;
                if(si<0)break;
                String nm=stemNames.get(si)+" chop "+(pad+1);
                Engine.Sound slice=sliceSound(stemSounds.get(si),pad,4,
                    nm.length()>18?nm.substring(0,18):nm);
                if(slice==null)continue;
                newA[pad]=slice; filled++;
                try{ Library.Item saved=library.addDerived(wavBytes(slice),nm,c,
                        null,null,"derived://"+g.key+"/pad"+pad,"wav");
                    newAssignA[pad]=saved.id;
                }catch(Exception ignored){}
            }
            // 3) funcao que falta vem da biblioteca (Drum_Hits/Multis/Special_Sauce
            //    do pack primeiro, embutido por ultimo) — vazio so se nao houver nada
            for(int pad=0;pad<16&&filled<16;pad++){
                if(newA[pad]!=null)continue;
                java.util.List<Library.Item> cand=library.filter(PAD_CATS_A[pad],"");
                cand.sort((a,b)->{
                    int ra=a.entry.contains("Drum_Hits")||a.entry.contains("Multis")||a.entry.contains("Special_Sauce")?0:1;
                    int rb=b.entry.contains("Drum_Hits")||b.entry.contains("Multis")||b.entry.contains("Special_Sauce")?0:1;
                    return Integer.compare(ra,rb); });
                for(Library.Item it:cand){
                    if(usedIds.contains(it.id))continue;
                    Engine.Sound snd=library.decode(it,false); if(snd==null)continue;
                    newA[pad]=snd; newAssignA[pad]=it.id; filled++; usedIds.add(it.id);
                    break;
                }
            }
            // Banco B: stems/loops em ordem, resto vazio
            Engine.Sound[] newB=new Engine.Sound[16];
            String[] newAssignB=new String[16];
            int loopFilled=0;
            for(int pad=0;pad<16&&pad<loops.size();pad++){
                Library.Item it=loops.get(pad);
                Engine.Sound snd=library.decode(it,true); if(snd==null)continue;
                newB[pad]=snd; newAssignB[pad]=it.id; loopFilled++;
            }
            final int ff=filled, lf=loopFilled;
            ui.post(()->{
                if(gen!=loadGen.get())return; // outro load tomou o lugar
                clearAllBanks(); engine.currentBank=0; // foco sempre no Banco A
                for(int i=0;i<16;i++){
                    engine.bankA[i]=newA[i]; engine.bankB[i]=newB[i];
                    if(newAssignA[i]!=null){ assignments.put("0_"+i,newAssignA[i]);
                        assignmentSounds.put("0_"+i,newA[i]); }
                    if(newAssignB[i]!=null){ assignments.put("1_"+i,newAssignB[i]);
                        assignmentSounds.put("1_"+i,newB[i]); }
                }
                importedA=engine.bankA; importedB=engine.bankB; hasImported=true;
                persistAssignments();
                engine.refreshLivePadSounds(); engine.resumeLoopsAfterBankSwap();
                if(g.bpm>0)engine.bpm=g.bpm;
                getSharedPreferences("flow",MODE_PRIVATE).edit()
                    .putString("key",g.key).putString("title",g.title).putFloat("bpm",(float)g.bpm).apply();
                refreshLabels();
                if(ff==0&&lf==0){
                    setStatus("⚠ "+g.title+": 0/"+g.items.size()+" decodificados (biblioteca: "
                        +library.importedCount()+" samples no zip) — reimporta o ZIP na Biblioteca");
                    Toast.makeText(this,"0 samples decodificados de "+g.title+" — reimporta o ZIP",Toast.LENGTH_LONG).show();
                }else{
                    setStatus("♪ "+g.title+" carregado: Banco A "+ff+"/16"
                        +(ff<16?" ("+(16-ff)+" vazios, sem material)":" completo ✓")
                        +" · Banco B "+lf+"/16 loops/stems · C/D vazios"
                        +(g.bpm>0?" · BPM "+(int)g.bpm:"")+" — tela no Banco A, PAD BANK alterna");
                    Toast.makeText(this,g.title+" carregado ✓",Toast.LENGTH_LONG).show();
                }
            });
            }catch(Throwable e){ ui.post(()->setStatus("Falha carregando "+g.title+": "+e)); }
        }).start();
    }
    int loopRank(Library.Item it){
        String n=it.name.toLowerCase(java.util.Locale.ROOT);
        if(n.contains("fullmix")||n.contains("full mix"))return 0;
        if(n.contains("drums_full")||n.contains("drums full"))return 1;
        if(n.contains("drums"))return 2;
        if(n.contains("bass"))return 3;
        return 4;
    }
    /** Ouvir conjunto: FullMix se existir, senão elementos em sequência. */
    void previewGroup(Library.Group g){
        final int tok=previewToken.incrementAndGet(); engine.stopPreview();
        for(Library.Item it:g.items){
            String n=it.name.toLowerCase(java.util.Locale.ROOT);
            if(n.contains("fullmix")||n.contains("full mix")){
                setStatus("Ouvindo conjunto: "+it.name);
                new Thread(()->{ Engine.Sound snd=library.decode(it,true);
                    ui.post(()->{ if(snd!=null)engine.previewSound(snd); }); }).start();
                openGroup(g); return;
            }
        }
        setStatus("Ouvindo elementos de "+g.title+" em sequência…");
        new Thread(()->{
            for(Library.Item it:g.items){
                if(tok!=previewToken.get())return;
                Engine.Sound snd=library.decode(it,it.cat==Importer.Cat.LOOP);
                if(snd!=null)ui.post(()->{ if(tok==previewToken.get()){ engine.previewSound(snd); setStatus("♪ "+it.name); } });
                try{ Thread.sleep(900); }catch(Exception ignored){}
            }
        }).start();
        openGroup(g);
    }
    protected void onActivityResult(int req,int res,Intent data){
        super.onActivityResult(req,res,data);
        if(req==43&&res==RESULT_OK&&data!=null&&data.getData()!=null&&pendingExport!=null){
            new Thread(()->{
                try(java.io.InputStream in=new java.io.FileInputStream(pendingExport);
                    java.io.OutputStream out=getContentResolver().openOutputStream(data.getData())){
                    byte[] buf=new byte[65536]; int n;
                    while((n=in.read(buf))>0)out.write(buf,0,n);
                    setStatus("WAV salvo");
                }catch(Exception e){ setStatus("Erro salvando WAV: "+e.getMessage()); }
            }).start();
            return;
        }
        if(req==44&&res==RESULT_OK&&data!=null&&data.getData()!=null&&pendingSpc!=null){
            new Thread(()->{
                try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData())){
                    out.write(pendingSpc); setStatus("Backup .spc salvo");
                }catch(Exception e){ setStatus("Erro salvando .spc: "+e.getMessage()); }
            }).start();
            return;
        }
        if(req==Sampler.REQ_PICK){
            if(res==RESULT_OK&&data!=null&&data.getData()!=null) sampler.onPicked(data.getData());
            else setStatus("Sampler: nenhum áudio escolhido");
            return;
        }
        if(req!=42) return;
        if(res!=RESULT_OK||data==null||data.getData()==null){
            setStatus("Importação cancelada — nenhum arquivo escolhido"); return; }
        Uri uri=data.getData();
        try{ getContentResolver().takePersistableUriPermission(uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION); }catch(Exception ignored){}
        LinearLayout pbox=new LinearLayout(this); pbox.setOrientation(LinearLayout.VERTICAL);
        pbox.setPadding(32,16,32,16);
        TextView ptxt=new TextView(this); ptxt.setTextSize(16);
        ptxt.setText("Copiando e indexando o pack…");
        ProgressBar pbar=new ProgressBar(this); pbar.setIndeterminate(true);
        pbox.addView(ptxt); pbox.addView(pbar);
        AlertDialog prog=new AlertDialog.Builder(this).setTitle("Importando ZIP")
            .setView(pbox).setCancelable(false).create();
        prog.show();
        setStatus("Importando pack pra biblioteca…");
        new Thread(()->{
            try{
                if(library==null) library=new Library(this);
                int added=library.importZip(uri,mb->ui.post(()->{
                    ptxt.setText("Copiando pack pra biblioteca… "+mb+" MB");
                    setStatus("Copiando pack pra biblioteca… "+mb+" MB"); }));
                hasImported=library.hasImported();
                if(added==0&&!hasImported) throw new java.io.IOException("nenhum áudio reconhecido nesse zip");
                if(hasImported) buildImportedBanks();
                ui.post(()->{ prog.dismiss();
                    if(hasImported) applyKit(5);
                    setStatus(added>0
                        ? "Biblioteca pronta: "+added+" samples novos ("+library.importedCount()+" no total)"
                        : "Esse pack já estava importado ("+library.importedCount()+" samples)");
                    Toast.makeText(this,"Biblioteca pronta: "+library.importedCount()+" samples",Toast.LENGTH_LONG).show();
                    if(pickerPad>=0){ int pp=pickerPad, bb=pickerBank; pickerPad=-1; openPicker(bb,pp); }
                    else openLibrary();
                });
            }catch(Exception e){ ui.post(prog::dismiss);
                showImportError(e.getMessage()==null?e.toString():e.getMessage()); }
        }).start();
    }
    /** Kit "Importado" defaults from library: first of each pad category + loops. */
    void buildImportedBanks(){
        Engine.Sound[] a=new Engine.Sound[16], b=new Engine.Sound[16];
        System.arraycopy(engine.bankA,0,a,0,16); System.arraycopy(engine.bankB,0,b,0,16);
        java.util.Map<Importer.Cat,Integer> used=new java.util.EnumMap<>(Importer.Cat.class);
        for(int pad=0;pad<16;pad++){
            Importer.Cat c=PAD_CATS_A[pad];
            java.util.List<Library.Item> list=library.filter(c,"");
            int idx=used.getOrDefault(c,0);
            while(idx<list.size() && list.get(idx).source.equals("asset")) idx++;
            if(idx<list.size()){ Engine.Sound snd=library.decode(list.get(idx),false);
                if(snd!=null)a[pad]=snd; used.put(c,idx+1); }
        }
        java.util.List<Library.Item> loops=library.filter(Importer.Cat.LOOP,"");
        loops.sort((x,y)->{ boolean xe=x.entry.toLowerCase().contains("exportados"),
            ye=y.entry.toLowerCase().contains("exportados");
            if(xe!=ye)return xe?-1:1; return Double.compare(y.bpm,x.bpm); });
        int li=0;
        for(int pad=0;pad<16&&li<loops.size();pad++){
            if(loops.get(li).source.equals("asset")){ li++; pad--; continue; }
            Engine.Sound snd=library.decode(loops.get(li++),true);
            if(snd!=null)b[pad]=snd;
        }
        importedA=a; importedB=b;
    }
    // ---------- sample picker / assignments ----------
    android.content.SharedPreferences assignPrefs(){ return getSharedPreferences("padassign",MODE_PRIVATE); }
    void loadAssignments(){
        assignments.clear();
        for(java.util.Map.Entry<String,?> e:assignPrefs().getAll().entrySet())
            if(e.getValue() instanceof String) assignments.put(e.getKey(),(String)e.getValue());
    }
    void persistAssignments(){
        android.content.SharedPreferences.Editor ed=assignPrefs().edit(); ed.clear();
        for(java.util.Map.Entry<String,String> e:assignments.entrySet()) ed.putString(e.getKey(),e.getValue());
        ed.apply();
    }
    Engine.Sound[] bankArray(int bank){
        return bank==0?engine.bankA:bank==1?engine.bankB:bank==2?engine.bankC:engine.bankD;
    }
    void reapplyAssignmentSounds(){
        for(java.util.Map.Entry<String,Engine.Sound> e:assignmentSounds.entrySet()){
            String[] kp=e.getKey().split("_");
            int bank=Integer.parseInt(kp[0]);
            if(bank==0&&kitIndex>=100) continue; // custom/blank kit owns bank A
            bankArray(bank)[Integer.parseInt(kp[1])]=e.getValue();
        }
    }
    void applyAssignmentsAsync(){
        if(library==null||assignments.isEmpty())return;
        new Thread(()->{
            int total=0,decoded=0;
            for(java.util.Map.Entry<String,String> e:new java.util.HashMap<>(assignments).entrySet()){
                total++;
                Library.Item it=library.byId(e.getValue()); if(it==null)continue;
                String[] kp=e.getKey().split("_");
                int bank=Integer.parseInt(kp[0]), pad=Integer.parseInt(kp[1]);
                Engine.Sound snd=library.decode(it,bank==1);
                if(snd!=null){ decoded++; assignmentSounds.put(e.getKey(),snd);
                    if(!(bank==0&&kitIndex>=100)) bankArray(bank)[pad]=snd; }
            }
            final int tt=total,dd=decoded;
            ui.post(()->{ refreshLabels();
                if(tt>0&&dd==0) setStatus("⚠ Atribuições salvas: 0/"+tt+" decodificadas (biblioteca: "
                    +library.importedCount()+" samples no zip) — reimporta o ZIP, nada foi apagado");
                else if(tt>0&&dd<tt) setStatus("Atribuições: "+dd+"/"+tt+" samples restaurados"); });
        }).start();
    }
    void assignSample(int bank,int pad,Library.Item it){
        stopPreviewUi(null);
        setStatus("Carregando "+it.name+"…");
        new Thread(()->{
            Engine.Sound snd=library.decode(it,bank==1);
            ui.post(()->{
                if(snd==null){ setStatus("Não consegui decodificar "+it.name); return; }
                String key=bank+"_"+pad;
                assignments.put(key,it.id); assignmentSounds.put(key,snd);
                bankArray(bank)[pad]=snd; persistAssignments();
                if(bank==1) engine.restartLoopIfOn(pad);
                if(bank==0) engine.refreshLivePadSounds();
                engine.currentBank=bank; // fica no banco do pad (loop no B continua visivel no B)
                refreshLabels();
                setStatus("PAD"+(pad+1)+" (Banco "+"ABCD".charAt(bank)+") = "+it.name+snd.procInfo()+" ✓ salvo");
                engine.previewSound(snd);
            });
        }).start();
    }
    void openPicker(int bank,int pad){ openPicker(bank,pad,null); }
    void openPicker(int bank,int pad,java.util.function.Consumer<Library.Item> onChoose){
        if(library==null) library=new Library(this);
        final Importer.Cat[] selCat={padCategory(bank,pad)};
        final Library.Item[] chosen={null};
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(16,8,16,8);
        TextView hint=new TextView(this); hint.setTextSize(13);
        hint.setText("PAD"+(pad+1)+(library.hasImported()?"":" · kit embutido"));
        box.addView(hint);
        EditText search=new EditText(this); search.setHint("Buscar sample… (ex.: kick 03, moog, loop)");
        box.addView(search);
        HorizontalScrollView catScroll=new HorizontalScrollView(this);
        catScroll.setHorizontalScrollBarEnabled(false);
        catScroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(42)));
        LinearLayout catRow=new LinearLayout(this); catRow.setOrientation(LinearLayout.HORIZONTAL);
        catRow.setGravity(Gravity.CENTER_VERTICAL);
        catRow.setLayoutParams(new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.MATCH_PARENT));
        catScroll.addView(catRow); box.addView(catScroll);
        ListView list=new ListView(this);
        list.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,(int)(getResources().getDisplayMetrics().heightPixels*0.52)));
        box.addView(list);
        @SuppressWarnings("unchecked") final java.util.List<Library.Item>[] shown=new java.util.List[]{new java.util.ArrayList<>()};
        @SuppressWarnings("unchecked") final ArrayAdapter<String>[] adapter=new ArrayAdapter[]{null};
        Runnable refill=()->{
            shown[0]=library.filter(selCat[0],search.getText().toString());
            java.util.List<String> labels=new java.util.ArrayList<>();
            String curId=assignments.get(bank+"_"+pad);
            for(Library.Item it:shown[0]){
                String folder=it.entry.contains("/")?it.entry.substring(0,it.entry.lastIndexOf('/')):"";
                if(folder.length()>42)folder="…"+folder.substring(folder.length()-41);
                labels.add((it.id.equals(curId)?"● ":"")+it.name
                    +(it.bpm>0?" · "+(int)it.bpm+" BPM":"")
                    +(it.source.equals("asset")?" · embutido":"")
                    +(folder.isEmpty()?"":"\n"+folder));
            }
            if(labels.isEmpty())labels.add("Nenhum sample nessa categoria/busca");
            adapter[0]=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels);
            list.setAdapter(adapter[0]);
            hint.setText(catLabel(selCat[0])+": "+shown[0].size()+" opções · toca pra ouvir");
        };
        java.util.Map<Importer.Cat,Integer> counts=library.counts();
        for(Importer.Cat c:catOrder()){
            int n=counts.getOrDefault(c,0); if(n==0)continue;
            Button cb=new Button(this); styleLight(cb,false); cb.setTextSize(12); cb.setMinHeight(0); cb.setMinimumHeight(0); cb.setText(catLabel(c)+" ("+n+")"); cb.setTextSize(12);
            cb.setOnClickListener(v->{ selCat[0]=c; refill.run(); });
            catRow.addView(cb);
        }
        Button allBtn=new Button(this); styleLight(allBtn,false); allBtn.setTextSize(12); allBtn.setMinHeight(0); allBtn.setMinimumHeight(0); allBtn.setText("Todas"); allBtn.setTextSize(12);
        allBtn.setOnClickListener(v->{ selCat[0]=null; refill.run(); });
        catRow.addView(allBtn,0);
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){ refill.run(); }
            public void afterTextChanged(android.text.Editable s){}
        });
        list.setOnItemClickListener((parent,view,pos,id)->{
            if(pos>=shown[0].size())return;
            Library.Item it=shown[0].get(pos); chosen[0]=it;
            setStatus("Ouvindo: "+it.name);
            new Thread(()->{ Engine.Sound snd=library.decode(it,bank==1);
                ui.post(()->{ if(snd!=null){ engine.previewSound(snd); setStatus("Ouvindo: "+it.name+snd.procInfo()); }
                    else setStatus("Não consegui decodificar "+it.name); }); }).start();
        });
        refill.run();
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle("PAD"+(pad+1)+(bank==0?" · "+PAD_ROLES[pad]:"")+" · Banco "+"ABCD".charAt(bank)+" — escolher som ("+catLabel(padCategory(bank,pad))+")")
            .setView(box)
            .setPositiveButton("Usar no PAD"+(pad+1),(d,w)->{
                if(chosen[0]!=null){ if(onChoose!=null)onChoose.accept(chosen[0]);
                    else assignSample(bank,pad,chosen[0]); }
                else setStatus("Toca num sample primeiro pra ouvir e escolher");
            })
            .setNeutralButton("Importar ZIP",(d,w)->{ pickerPad=pad; pickerBank=bank; pickZip(); })
            .setNegativeButton("Cancelar",null)
            .create();
        dlg.setOnDismissListener(dd->stopPreviewUi(null));
        dlg.show();
        if(dlg.getWindow()!=null)dlg.getWindow().setLayout(
            (int)(getResources().getDisplayMetrics().widthPixels*0.92),
            (int)(getResources().getDisplayMetrics().heightPixels*0.92));
    }
    // ---------- gravar ao vivo / sequenciador estilo MPC (workflow, sem assets/marca) ----------
    Button mpcBtn(LinearLayout parent,String text,float weight){
        // (labels curtos; sem corte)
        Button b=new Button(this); b.setText(text); b.setAllCaps(false);
        b.setIncludeFontPadding(false);
        b.setEllipsize(null); // rotulo inteiro, fonte encolhe se apertar
        b.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,
            android.util.TypedValue.COMPLEX_UNIT_SP);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(0); b.setMinimumHeight(0);
        styleDark(b,0); b.setPadding(2,2,2,2);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,weight);
        lp.setMargins(3,3,3,3); b.setLayoutParams(lp); parent.addView(b); return b;
    }
    void startRecNovo(){
        overdubMode=false; engine.currentBank=0;
        engine.startLiveLoop(liveBarsSel,1f,liveMetro,true,liveCountIn);
        setStatus(liveCountIn?"● Contagem de 1 compasso, depois grava do zero ("+liveBarsSel+" compassos) — toca nos pads"
                              :"● Gravando do zero ("+liveBarsSel+" compassos), sem contagem — toca nos pads");
        refreshLiveUi();
    }
    // v2.32: tela Gravar simplificada — só o essencial visível, linguagem
    // clara. Todo o resto (swing, metrônomo, contagem, encaixe, tamanho do
    // loop, grade de notas, mute/solo, limpar, WAV...) mora no "Mais".
    // Setas físicas do SMC (CC25/26, MMC REW/FF, Mackie 46/47) aqui mudam
    // o COMPASSO (na principal mudam o kit). O SHIFT físico NÃO manda MIDI
    // (ver MidiIn), então copiar é SHIFT da tela + seta, ou os botões
    // "Copiar" óbvios logo abaixo do compasso.
    int effectiveBars(){ return Math.max(1,engine.liveMode?engine.liveBars:liveBarsSel); }
    void selectBar(int dir){
        int bars=effectiveBars();
        int cur=Math.min(liveGridBar(),bars-1);
        liveGridBarSel=((cur+dir)%bars+bars)%bars;
        setStatus("Compasso "+(liveGridBarSel+1)+" de "+bars+" · "
            +engine.barHitCount(liveGridBarSel)+" notas — edita ele na grade "
            +"(independente dos outros) · gravando com pads, a nota entra "
            +"no compasso que está tocando · segura o botão pra repetir só ele");
        refreshLiveUi();
    }
    void copyBar(int dir){ copyBarFrom(dir,-1); }
    /** Copia o compasso pro vizinho. fromExplicit>=0 = fonte CONGELADA
     *  (a que o rotulo do botao mostrava): antes a fonte era o compasso
     *  tocando no instante do toque, o loop andava entre ler e tocar e a
     *  copia saia do compasso errado por cima de outro (bug v2.38).
     *  Copiar pro proximo a partir do ultimo compasso faz o loop crescer
     *  1 compasso (ate 8) em vez de morrer na ponta. */
    void copyBarFrom(int dir,int fromExplicit){
        int bars=effectiveBars();
        int from=fromExplicit>=0?Math.min(fromExplicit,bars-1)
                                :Math.min(liveGridBar(),bars-1);
        int to=from+dir;
        if(!engine.liveMode){
            setStatus("Grava um loop primeiro (● Gravar novo) — aí dá pra copiar o compasso");
            refreshLiveUi(); refreshTrackUi(); return;
        }
        if(to<0){
            setStatus("O compasso 1 é o primeiro — pra colar nele, usa Copiar compasso + Colar na Trilha");
            refreshLiveUi(); refreshTrackUi(); return;
        }
        if(to>=8){
            setStatus("Loop já tem 8 compassos (máximo) — não dá pra crescer mais");
            refreshLiveUi(); refreshTrackUi(); return;
        }
        int destBefore=to<bars?engine.barHitCount(to):0;
        int n=engine.copyLiveBar(from,to);
        if(n==0){
            setStatus("Compasso "+(from+1)+" está vazio — nada pra copiar");
            refreshLiveUi(); refreshTrackUi(); return;
        }
        if(n<0){ setStatus("Não deu pra copiar esse compasso");
            refreshLiveUi(); refreshTrackUi(); return; }
        boolean grew=to>=bars;
        if(grew)liveBarsSel=engine.liveBars;
        liveGridBarSel=to; // mostra o resultado na hora
        if(shift){ shift=false; updateRightButtons(); }
        setStatus("⧉ Compasso "+(from+1)+" copiado pro "+(to+1)+" ("+n+" notas"
            +(destBefore>0?", substituiu "+destBefore:"")
            +(grew?", loop cresceu pra "+engine.liveBars+" compassos":"")
            +") · ↩ Desfazer volta");
        refreshLiveUi(); refreshTrackUi();
    }
    /** Seta esquerda/direita: tela ou SMC físico. Com SHIFT da tela ligado, copia. */
    void arrowAction(int dir){
        if(shift) copyBar(dir); else selectBar(dir);
    }
    /** Compasso-fonte na Trilha: o selecionado, ou o que esta tocando. */
    int trackSourceBar(){
        int bars=effectiveBars();
        return Math.max(0,Math.min(liveGridBar(),bars-1));
    }
    /** Setas da fileira de copiar da Trilha: escolhe o compasso. */
    void selectTrackBar(int dir){
        int bars=effectiveBars();
        int next=((trackSourceBar()+dir)%bars+bars)%bars;
        liveGridBarSel=next;
        trackFollow=false;
        scrollTrackToBar(next);
        setStatus("Compasso "+(next+1)+" de "+bars+" — Copiar guarda ele, Colar manda a cópia pra ele");
        refreshTrackUi(); refreshLiveUi();
    }
    /** Rola a janela da Trilha o minimo pra o compasso aparecer. */
    void scrollTrackToBar(int bar){
        int colsPerBar=gridRes;
        int first=bar*colsPerBar, last=first+colsPerBar-1;
        int vis=trackView!=null?trackView.colsVisible():colsPerBar;
        if(first<trackFirstCol)trackFirstCol=first;
        else if(last>=trackFirstCol+vis)trackFirstCol=Math.max(first,last-vis+1);
        if(trackView!=null)trackView.clampWindow();
    }
    /** Copiar compasso (Trilha): guarda a fonte congelada na copia. */
    void copyBarToClipboardUi(){
        int from=shownCopyBarTrack>=0?Math.min(shownCopyBarTrack,effectiveBars()-1)
                                     :trackSourceBar();
        if(!engine.liveMode){
            setStatus("Grava um loop primeiro — aí dá pra copiar o compasso");
            refreshTrackUi(); return;
        }
        int n=engine.copyBarToClipboard(from);
        if(n==0)setStatus("Compasso "+(from+1)+" está vazio — nada pra copiar");
        else if(n<0)setStatus("Não deu pra copiar esse compasso");
        else setStatus("⧉ Compasso "+(from+1)+" copiado ("+n+" notas) — escolhe o destino nas setas e toca em Colar");
        refreshTrackUi();
    }
    /** Colar (Trilha): a copia guardada vai por cima do compasso escolhido. */
    void pasteBarUi(){
        int to=trackSourceBar();
        if(!engine.hasClipboard()){
            setStatus("Nada copiado ainda — toca em Copiar compasso primeiro");
            refreshTrackUi(); return;
        }
        int destBefore=engine.barHitCount(to);
        int n=engine.pasteClipboardToBar(to);
        if(n<0){ setStatus("Não deu pra colar"); refreshTrackUi(); return; }
        liveGridBarSel=to;
        setStatus("Colado no compasso "+(to+1)+": "+n+" notas do compasso "
            +(engine.clipFromBar+1)
            +(destBefore>0?" (substituiu "+destBefore+")":"")
            +" · ↩ Desfazer volta");
        refreshTrackUi(); refreshLiveUi();
    }
    /** Duplicar (Trilha): copia o compasso mostrado pro proximo, crescendo
     *  o loop se ele era o ultimo. Fonte congelada = a do rotulo. */
    void duplicateBarUi(){
        copyBarFrom(1,shownCopyBarTrack);
        scrollTrackToBar(liveGridBarSel>=0?liveGridBarSel:trackSourceBar());
        refreshTrackUi();
    }
    /** Humanizar a linha selecionada (hihat): velocity com acento musical
     *  + variacao aleatoria, desfazivel. Segurar o botao escolhe a forca. */
    void humanizeUi(float amount,String label){
        int pad=selectedTrack;
        int n=engine.humanizePadVelocity(pad,amount,System.nanoTime());
        if(n==0)setStatus("P"+(pad+1)+" "+PAD_ROLES[pad]
            +" está vazio neste loop — toca no nome da linha do hihat e humaniza ela");
        else setStatus("Humanizado P"+(pad+1)+" "+PAD_ROLES[pad]+": "+n
            +" notas com velocity variada ("+label+") · swing continua por cima"
            +" · ↩ Desfazer volta");
        refreshTrackUi();
    }
    /** Loop brace: texto curto "compasso.tempo" pro rotulo/status. */
    String loopRangeLabel(){
        if(engine.loopIsFull())return "Loop inteiro ("+effectiveBars()+" comp)";
        int st=engine.loopStartEff(), en=engine.loopEndEff();
        return "Loop "+posLabel(st/32,st%32)+" → "+posLabel((en-1)/32,(en-1)%32);
    }
    void setLoopRangeUi(int start32,int end32,String why){
        engine.setLoopRange(start32,end32);
        setStatus(loopRangeLabel()+(engine.loopIsFull()
            ?" — toca tudo":" — repete só esse trecho")+" · "+why);
        refreshTrackUi();
    }
    // ---------- linha do pad acesa + grade (v2.35/v2.36) ----------
    boolean liveVisible(){ return liveOverlay!=null&&liveOverlay.getVisibility()==View.VISIBLE; }
    static int clampInt(int v,int lo,int hi){ return Math.max(lo,Math.min(hi,v)); }
    /** Tocar num pad acende a LINHA inteira dele na grade por ~1 s (tipo
     *  clicar na tecla do Ableton): da pra ver onde o toque caiu sem
     *  procurar, antes de gravar ou gravando. Se o zoom escondeu a linha,
     *  a vista rola o minimo pra ela aparecer. So toque DELE acende —
     *  nota do loop tocando sozinha nao (senao a grade vira pisca-pisca). */
    void lightRow(int pad){
        litRowPad=pad; litRowUntil=System.currentTimeMillis()+950;
        if(gridZoom>1){
            int idx=15-pad, rows=16/gridZoom;
            if(idx<gridFirstRow) gridFirstRow=idx;
            else if(idx>=gridFirstRow+rows) gridFirstRow=idx-rows+1;
        }
        // so repinta o que esta na tela (hit na principal nao gasta UI
        // redesenhando 256 casas escondidas no meio do fingerdrumming)
        ui.post(()->{ if(liveVisible()){ applyGridView(); refreshLiveUi(); }
            if(trackView!=null&&trackOverlay!=null
                    &&trackOverlay.getVisibility()==View.VISIBLE)trackView.invalidate(); });
        if(litRowClear!=null)ui.removeCallbacks(litRowClear);
        litRowClear=()->{ if(liveVisible())refreshLiveUi();
            if(trackView!=null&&trackOverlay!=null
                    &&trackOverlay.getVisibility()==View.VISIBLE)trackView.invalidate(); };
        ui.postDelayed(litRowClear,980);
    }
    // ---------- v2.36: grade 1/4..1/32, loop 1/2/4/8, knobs da trilha ----------
    boolean trackVisible(){ return trackOverlay!=null&&trackOverlay.getVisibility()==View.VISIBLE; }
    int gridStride(){ return 32/gridRes; }          // passos de 1/32 por coluna
    int gridWindow32(){ return 32/gridZoom; }       // janela horizontal em 1/32
    int gridColsVisible(){ return gridRes/gridZoom; }
    int gridRowsVisible(){ return 16/gridZoom; }
    /** Posicao tipo Ableton: compasso.tempo(.semicolcheia(.32 avo)). */
    String posLabel(int bar,int step32){
        String base=(bar+1)+"."+(step32/8+1);
        if(gridRes>=16||step32%8!=0) base+="."+((step32%8)/2+1);
        if(gridRes>=32||step32%2!=0) base+="."+(step32%2+1);
        return base;
    }
    /** Faixa da grade: modo dos knobs + janela atual na regua. */
    void applyGridView(){
        gridFirst32=clampInt(gridFirst32,0,32-gridWindow32());
        gridFirstRow=clampInt(gridFirstRow,0,16-gridRowsVisible());
        ui.post(()->{
            if(liveKnobHint!=null){
                int bar=Math.min(liveGridBar(),effectiveBars()-1);
                String txt=(knobBank2?"KNOBS: TRILHA":"KNOBS: FX (KNOB BANK B = trilha)")
                    +" · grade 1/"+gridRes+" zoom "+gridZoom+"× · "
                    +posLabel(bar,gridFirst32)+"–"
                    +posLabel(bar,Math.min(31,gridFirst32+gridWindow32()-gridStride()))
                    +" · P"+(16-gridFirstRow)+"–P"+(16-gridFirstRow-gridRowsVisible()+1);
                if(!txt.equals(liveKnobHint.getText().toString())){
                    liveKnobHint.setText(txt);
                    styleDark(liveKnobHint,knobBank2?0xFF7A5A00:0);
                }
            }
            for(int i=0;i<4;i++)
                if(gridSegBtns[i]!=null)styleLight(gridSegBtns[i],RES_OPTS[i]==gridRes);
            if(loopCountBtn!=null)loopCountBtn.setText(effectiveBars()==1
                ?"1 compasso":effectiveBars()+" compassos");
            if(trackBarsBtn!=null)trackBarsBtn.setText("Compassos: "+effectiveBars());
            if(trackResBtn!=null)trackResBtn.setText("Grade 1/"+gridRes);
            if(liveGridView!=null)liveGridView.invalidate();
            if(trackView!=null&&trackVisible())trackView.invalidate();
        });
    }
    /** Zoom 1/2/4 centrado na janela e no pad selecionado. */
    boolean setGridZoom(int z){
        z=z<2?1:z<4?2:4;
        if(z==gridZoom)return false;
        int center=gridFirst32+gridWindow32()/2;
        gridZoom=z;
        gridFirst32=clampInt(center-gridWindow32()/2,0,32-gridWindow32());
        gridFirst32=(gridFirst32/gridStride())*gridStride();
        gridFirstRow=clampInt((15-lastPad)-gridRowsVisible()/2,0,16-gridRowsVisible());
        applyGridView(); refreshLiveUi();
        return true;
    }
    /** Resolucao da grade (1/4, 1/8, 1/16, 1/32). O zoom acompanha pra
     *  celula continuar tocavel, e o encaixe ao gravar (TC) segue a grade:
     *  hihat em 1/32 grava em 1/32. Notas fora da grade continuam la e
     *  aparecem como marquinha na coluna vizinha. */
    void setGridRes(int res){
        if(res!=4&&res!=8&&res!=16&&res!=32)return;
        trackFirstCol=trackFirstCol*gridRes/res; // janela da Trilha acompanha
        gridRes=res; engine.liveTcDiv=res;
        getSharedPreferences("pads",MODE_PRIVATE).edit().putInt("gridRes",res).apply();
        if(res==32&&gridZoom<2){ gridZoom=2;
            gridFirstRow=clampInt((15-lastPad)-gridRowsVisible()/2,0,16-gridRowsVisible()); }
        if(res<=8){ gridZoom=1; gridFirst32=0; gridFirstRow=0; }
        gridFirst32=clampInt((gridFirst32/gridStride())*gridStride(),0,32-gridWindow32());
        gridFirstRow=clampInt(gridFirstRow,0,16-gridRowsVisible());
        setStatus("Grade 1/"+res+" — "+res+" colunas por compasso, encaixe ao gravar 1/"+res
            +(res==32?" · zoom "+gridZoom+"× pra enxergar os 32 avos":""));
        applyGridView(); refreshLiveUi(); refreshTrackUi();
        if(stepView!=null&&stepOverlay!=null&&stepOverlay.getVisibility()==View.VISIBLE)
            stepView.invalidate();
    }
    /** Quantos compassos a sequencia tem: 1..8, qualquer numero (v2.39).
     *  1 = o compasso atual repete sozinho. Aumentar cria os novos do
     *  zero (copyFrom=-2) ou copiando o compasso indicado; cada um e
     *  independente depois. Diminuir esconde os ultimos. */
    void setLoopBars(int bars){ setLoopBars(bars,-2); }
    void setLoopBars(int bars,int copyFrom){
        if(bars<1||bars>8)return;
        int old=effectiveBars();
        liveBarsSel=bars;
        if(engine.liveMode)engine.resizeLiveBars(bars,copyFrom);
        if(liveGridBarSel>=bars)liveGridBarSel=bars-1;
        if(trackView!=null)trackView.clampWindow();
        if(stepBar>=bars)stepBar=bars-1;
        if(bars>old&&engine.liveMode)liveGridBarSel=old; // mostra o primeiro novo
        setStatus(bars==1?"1 compasso — ele repete sozinho · + Novo compasso cria outro"
            :bars+" compassos na sequência, cada um independente"
            +(bars>old?(copyFrom>=0?" · novos copiados do compasso "+(copyFrom+1)
                                    :" · novos vazios, do zero")
                      :bars<old?" · últimos escondidos (notas guardadas)":""));
        applyGridView(); refreshLiveUi(); refreshTrackUi(); refreshLabels();
    }
    /** Garante modo loop pra criar/escolher compasso sem gravar antes:
     *  pattern dos Steps vira compasso 1, resto vazio. */
    void ensureLiveForBars(){
        if(engine.liveMode)return;
        engine.prepareLiveFromPattern(liveBarsSel);
        liveBarsSel=engine.liveBars;
    }
    /** Escolher quantos compassos (1..8). Aumentar pergunta copiar/zero. */
    void chooseBarsDialog(){
        ensureLiveForBars();
        int cur=effectiveBars();
        String[] items=new String[8];
        for(int i=0;i<8;i++)items[i]=(i+1)+(i==0?" compasso — repete ele sozinho"
            :" compassos")+(i+1==cur?" ● atual":"")
            +(i<cur?" · "+engine.barHitCount(i)+" notas no compasso "+(i+1):"");
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle("Quantos compassos na sequência?")
            .setItems(items,(d,w)->{
                int n=w+1;
                if(n==cur){ setStatus(n==1?"1 compasso repetindo sozinho"
                    :n+" compassos na sequência"); return; }
                if(n<cur){ setLoopBars(n); return; }
                int src=trackVisible()?trackSourceBar():liveGridBar();
                AlertDialog dlg2=new AlertDialog.Builder(this)
                    .setTitle("Compassos novos ("+(cur+1)+"–"+n+")")
                    .setItems(new String[]{
                        "Começar do zero — vazios, cada um do seu jeito",
                        "Copiar o compasso "+(src+1)+" pra eles — depois mexe em cada um independente"},
                        (dd,ww)->setLoopBars(n,ww==1?src:-2))
                    .setNegativeButton("Cancelar",null).create();
                showDarkDialog(dlg2);
            })
            .setNegativeButton("Cancelar",null).create();
        showDarkDialog(dlg);
    }
    /** + Novo compasso: cria o proximo no fim, copiando o compasso que
     *  voce esta vendo ou do zero. Nasce selecionado e repetindo
     *  sozinho pra montar com os pads; independente dos outros. */
    void addBarDialog(){
        ensureLiveForBars();
        if(engine.liveBars>=8){
            setStatus("Sequência já tem 8 compassos (máximo) — diminui em Compassos pra abrir espaço");
            refreshLiveUi(); refreshTrackUi(); return;
        }
        int src=trackVisible()?trackSourceBar():liveGridBar();
        int nb=engine.liveBars; // indice do novo
        AlertDialog dlg=new AlertDialog.Builder(this)
            .setTitle("Novo compasso "+(nb+1))
            .setItems(new String[]{
                "Copiar o compasso "+(src+1)+" — depois mexe nele independente",
                "Começar do zero — compasso vazio"},
                (d,w)->{
                    int created=engine.addLiveBar(w==0?src:-1);
                    if(created<0){ setStatus("Não deu pra criar o compasso"); return; }
                    liveBarsSel=engine.liveBars;
                    liveGridBarSel=created; stepBar=created;
                    trackFollow=false;
                    if(trackVisible())scrollTrackToBar(created);
                    setStatus("Compasso "+(created+1)+" criado "
                        +(w==0?"copiando o "+(src+1):"do zero")
                        +" e repetindo sozinho pra você montar ele — "
                        +"mexer nele não muda os outros · segura o botão "
                        +"Compasso (ou Loop inteiro na Trilha) pra ouvir a sequência toda");
                    applyGridView(); refreshLiveUi(); refreshTrackUi(); refreshLabels();
                })
            .setNegativeButton("Cancelar",null).create();
        showDarkDialog(dlg);
    }
    /** Segurar o botao Compasso: repete so o compasso selecionado
     *  (pra montar/gravar nele com os pads) ou volta pra sequencia toda. */
    void toggleRepeatSelectedBar(){
        ensureLiveForBars();
        int bar=trackVisible()?trackSourceBar():liveGridBar();
        boolean onlyThis=engine.loopStartEff()==bar*32
            &&engine.loopEndEff()==(bar+1)*32&&engine.liveBars>1;
        if(onlyThis){
            engine.setLoopRange(0,engine.loopTotal32());
            setStatus("Sequência inteira: "+engine.liveBars
                +" compassos tocando na ordem, cada um do seu jeito");
        }else{
            liveGridBarSel=bar;
            engine.setLoopRange(bar*32,(bar+1)*32);
            setStatus("Repetindo só o compasso "+(bar+1)
                +" — grava/edita ele com os pads · segura de novo pra ouvir a sequência toda");
        }
        refreshLiveUi(); refreshTrackUi();
    }
    /** Knobs no modo TRILHA (KNOB BANK B, CC38-45), em qualquer tela:
     *  1 zoom · 2 lateral · 3 vertical · 4 compasso · 5 BPM · 6 swing ·
     *  7 master · 8 compassos do loop. */
    void trackKnob(int knob,float delta){
        flashKnob(knob);
        String msg=null;
        switch(knob){
            case 0: { // zoom
                gridZoomAcc+=delta;
                if(trackVisible()){
                    while(gridZoomAcc>0.03f){ gridZoomAcc-=0.03f;
                        if(trackZoomLevel<3)trackZoomLevel++; else { gridZoomAcc=0; break; } }
                    while(gridZoomAcc<-0.03f){ gridZoomAcc+=0.03f;
                        if(trackZoomLevel>0)trackZoomLevel--; else { gridZoomAcc=0; break; } }
                    if(trackView!=null)trackView.clampWindow();
                    refreshTrackUi();
                    msg="Knob 1 · Zoom da trilha "+(trackZoomLevel+1)+"/4 · grade 1/"+gridRes;
                } else {
                    while(gridZoomAcc>0.03f){ gridZoomAcc-=0.03f;
                        if(!setGridZoom(gridZoom*2)){ gridZoomAcc=0; break; } }
                    while(gridZoomAcc<-0.03f){ gridZoomAcc+=0.03f;
                        if(gridZoom>1){ if(!setGridZoom(gridZoom/2)){ gridZoomAcc=0; break; } }
                        else { gridZoomAcc=0; break; } }
                    applyGridView(); refreshLiveUi();
                    msg="Knob 1 · Zoom "+gridZoom+"× grade 1/"+gridRes+" · knob 2 ↔ · knob 3 ↕";
                }
                break; }
            case 1: { // lateral
                if(trackVisible()){
                    gridScrollXAcc+=delta;
                    boolean scrolledX=false;
                    while(gridScrollXAcc>0.012f){ gridScrollXAcc-=0.012f; trackFirstCol++; scrolledX=true; }
                    while(gridScrollXAcc<-0.012f){ gridScrollXAcc+=0.012f; trackFirstCol--; scrolledX=true; }
                    if(scrolledX)trackFollow=false; // rolou na mao: agulha nao puxa de volta
                    if(trackView!=null)trackView.clampWindow();
                    refreshTrackUi();
                    int col32=trackFirstCol*gridStride();
                    msg="Knob 2 · ↔ trilha a partir de "+posLabel(col32/32,col32%32);
                } else if(gridZoom==1){
                    // compasso inteiro na tela: knob 2 vai pro lado entre
                    // compassos (pattern 1 -> 2 -> 3...), fixando o escolhido
                    gridScrollXAcc+=delta; int dir=0;
                    while(gridScrollXAcc>0.05f){ gridScrollXAcc-=0.05f; dir++; }
                    while(gridScrollXAcc<-0.05f){ gridScrollXAcc+=0.05f; dir--; }
                    if(dir!=0){
                        int bars=effectiveBars();
                        liveGridBarSel=((liveGridBar()+dir)%bars+bars)%bars;
                        applyGridView(); refreshLiveUi();
                    }
                    msg="Knob 2 · ↔ Compasso "+(liveGridBar()+1)+" de "+effectiveBars()
                        +" · "+engine.barHitCount(liveGridBar())+" notas";
                } else {
                    int max=32-gridWindow32(); boolean moved=false;
                    gridScrollXAcc+=delta;
                    while(gridScrollXAcc>0.012f){ gridScrollXAcc-=0.012f;
                        if(gridFirst32<max){ gridFirst32+=gridStride(); moved=true; }
                        else { // fim do compasso: continua pro proximo
                            int bars=effectiveBars();
                            if(liveGridBar()<bars-1){ liveGridBarSel=liveGridBar()+1;
                                gridFirst32=0; moved=true; }
                            else { gridScrollXAcc=0; break; } } }
                    while(gridScrollXAcc<-0.012f){ gridScrollXAcc+=0.012f;
                        if(gridFirst32>0){ gridFirst32-=gridStride(); moved=true; }
                        else if(liveGridBar()>0){ liveGridBarSel=liveGridBar()-1;
                            gridFirst32=max; moved=true; }
                        else { gridScrollXAcc=0; break; } }
                    if(moved){ applyGridView(); refreshLiveUi(); }
                    int bar=Math.min(liveGridBar(),effectiveBars()-1);
                    msg="Knob 2 · ↔ "+posLabel(bar,gridFirst32)+"–"
                        +posLabel(bar,Math.min(31,gridFirst32+gridWindow32()-gridStride()));
                }
                break; }
            case 2: { // vertical
                gridScrollYAcc+=delta;
                if(trackVisible()){
                    while(gridScrollYAcc>0.012f){ gridScrollYAcc-=0.012f; trackFirstRow++; }
                    while(gridScrollYAcc<-0.012f){ gridScrollYAcc+=0.012f; trackFirstRow--; }
                    if(trackView!=null)trackView.clampWindow();
                    selectedTrack=Math.max(trackFirstRow,
                        Math.min(trackFirstRow+(trackView!=null?trackView.rowsVisible():16)-1,
                                 selectedTrack));
                    refreshTrackUi();
                    msg="Knob 3 · ↕ linhas P"+(trackFirstRow+1)+"–P"
                        +(trackFirstRow+(trackView!=null?trackView.rowsVisible():16));
                } else {
                    int max=16-gridRowsVisible(); boolean moved=false;
                    while(gridScrollYAcc>0.012f){ gridScrollYAcc-=0.012f;
                        if(gridFirstRow<max){ gridFirstRow++; moved=true; }
                        else { gridScrollYAcc=0; break; } }
                    while(gridScrollYAcc<-0.012f){ gridScrollYAcc+=0.012f;
                        if(gridFirstRow>0){ gridFirstRow--; moved=true; }
                        else { gridScrollYAcc=0; break; } }
                    if(moved){ applyGridView(); refreshLiveUi(); }
                    msg=gridZoom==1
                        ?"Knob 3 · ↕: zoom 1× já mostra as 16 linhas — gira o knob 1 pra aproximar"
                        :"Knob 3 · ↕ linhas P"+(16-gridFirstRow)+"–P"
                            +(16-gridFirstRow-gridRowsVisible()+1);
                }
                break; }
            case 3: { // compasso
                trackBarAcc+=delta; int dir=0;
                while(trackBarAcc>0.03f){ trackBarAcc-=0.03f; dir++; }
                while(trackBarAcc<-0.03f){ trackBarAcc+=0.03f; dir--; }
                if(dir!=0){
                    int bars=effectiveBars();
                    int cur=liveGridBar();
                    int next=((cur+dir)%bars+bars)%bars;
                    liveGridBarSel=next;
                    if(trackVisible())scrollTrackToBar(next);
                    applyGridView(); refreshLiveUi(); refreshTrackUi();
                }
                msg="Knob 4 · Compasso "+((liveGridBarSel<0?liveGridBar():liveGridBarSel)+1)
                    +" de "+effectiveBars()+" (fixo; toca no meio da tela Gravar pra seguir)";
                break; }
            case 4: // BPM
                engine.bpm=Math.max(40,Math.min(240,engine.bpm+delta*60));
                refreshLabels(); refreshLiveUi(); refreshTrackUi();
                msg="Knob 5 · BPM "+(int)Math.round(engine.bpm);
                break;
            case 5: { // swing
                swingAcc+=delta*25f;
                int d=(int)swingAcc; swingAcc-=d;
                if(d!=0){ swingPct=clampInt(swingPct+d,50,75);
                    engine.swing=(swingPct-50)/50f; }
                msg="Knob 6 · Swing "+swingPct+"%"
                    +(swingPct==50?" — reto, sem balanço":"");
                break; }
            case 6: // master
                engine.masterVol=clamp01(engine.masterVol+delta);
                if(knobSavePending!=null)ui.removeCallbacks(knobSavePending);
                knobSavePending=()->saveVolumes();
                ui.postDelayed(knobSavePending,700);
                ui.post(()->{ if(knobs[PARAM_MASTER]!=null)knobs[PARAM_MASTER].invalidate();
                    if(paramValues[PARAM_MASTER]!=null)
                        paramValues[PARAM_MASTER].setText(paramDisplay(PARAM_MASTER)); });
                msg="Knob 7 · Master "+Math.round(engine.masterVol*100)+"%";
                break;
            default: { // 8: quantos compassos (1..8, um por vez)
                trackLoopAcc+=delta; int dir=0;
                while(trackLoopAcc>0.06f){ trackLoopAcc-=0.06f; dir++; }
                while(trackLoopAcc<-0.06f){ trackLoopAcc+=0.06f; dir--; }
                if(dir!=0)setLoopBars(clampInt(effectiveBars()+dir,1,8));
                msg="Knob 8 · "+effectiveBars()
                    +(effectiveBars()==1?" compasso repetindo":" compassos na sequência")
                    +" (1–8 · + Novo compasso copia ou começa do zero)";
                break; }
        }
        if(msg!=null){ showKnobHud(msg);
            long now=System.currentTimeMillis();
            if(now-lastKnobStatusMs>120){ lastKnobStatusMs=now; setStatus(msg); } }
    }
    /** Grade da tela Gravar desenhada (canvas): regua compasso.tempo.
     *  subdivisao, linhas = pads, colunas = resolucao escolhida na janela
     *  do zoom. Toque liga/apaga a nota; segurar apaga o pad no loop;
     *  tocar no nome seleciona/ouve, segurar apaga, arrastar apaga no
     *  compasso. Nota fora da resolucao vira marquinha ambar na coluna. */
    class LiveGridView extends View {
        float downX,downY; long downMs; int downPad=-1,downStep=-1; boolean downLabel=false;
        boolean scrolling=false,scrollHoriz=true,paged=false;
        int downFirst32=0,downFirstRow=0,downBar=0; float pageAnchorX=0;
        LiveGridView(android.content.Context c){ super(c); }
        float labelW(){ return getWidth()*0.20f; }
        float headH(){ return dp(30); }
        float cellW(){ return (getWidth()-labelW())/gridColsVisible(); }
        float cellH(){ return (getHeight()-headH())/gridRowsVisible(); }
        protected void onDraw(Canvas cv){
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            float lw=labelW(), hh=headH(), cw=cellW(), ch=cellH();
            int bar=Math.min(liveGridBar(),effectiveBars()-1);
            int stride=gridStride(), cols=gridColsVisible(), rows=gridRowsVisible();
            p.setColor(C_PANEL);
            cv.drawRoundRect(new android.graphics.RectF(0,0,getWidth(),getHeight()),dp(6),dp(6),p);
            // regua: compasso.tempo no tempo, subdivisao embaixo
            p.setTextAlign(Paint.Align.CENTER);
            for(int c=0;c<cols;c++){
                int st=gridFirst32+c*stride;
                float x=lw+c*cw;
                if(st%8==0){
                    p.setColor(C_TEXT); p.setTextSize(dp(gridZoom>=2?12:10.5f));
                    p.setFakeBoldText(true);
                    cv.drawText((bar+1)+"."+(st/8+1),x+cw/2,dp(13),p);
                    p.setFakeBoldText(false);
                }
                if(gridRes>4){
                    int sub=gridRes==8?(st%8)/4+1:gridRes==16?(st%8)/2+1:(st%8)+1;
                    p.setColor(st%8==0?C_ACCENT:0xFF6E7482);
                    p.setTextSize(dp(gridZoom>=2?10:8.5f));
                    cv.drawText(gridRes==32?"."+sub:String.valueOf(sub),x+cw/2,hh-dp(4),p);
                }
                // separador de tempo
                p.setColor(st%8==0?0xFF4A4E5A:0xFF2A2D35);
                cv.drawLine(x,hh,x,getHeight(),p);
            }
            for(int r=0;r<rows;r++){
                int pad=15-(gridFirstRow+r);
                float y=hh+r*ch;
                boolean litRow=pad==litRowPad&&System.currentTimeMillis()<litRowUntil;
                // nome da linha
                p.setColor(litRow?C_PAD_LIT:engine.padMute[pad]?0xFF6D1B1B
                    :engine.padSolo[pad]?0xFF7A5A00:borracha?0xFF5A3D00
                    :pad==lastPad?0xFF2E4A5A:0xFF26282F);
                cv.drawRoundRect(new android.graphics.RectF(dp(1),y+1,lw-dp(2),y+ch-1),dp(3),dp(3),p);
                p.setTextAlign(Paint.Align.LEFT);
                p.setTextSize(dp(gridZoom==1?10.5f:12f));
                p.setFakeBoldText(litRow);
                p.setColor(litRow?0xFF10222E:pad==lastPad?C_PAD_LIT:0xFFE8E8EC);
                String nm="P"+(pad+1)+" "+PAD_ROLES[pad]
                    +(engine.padMute[pad]?" · mudo":engine.padSolo[pad]?" · solo":"");
                while(nm.length()>3&&p.measureText(nm)>lw-dp(9))
                    nm=nm.substring(0,nm.length()-1);
                cv.drawText(nm,dp(5),y+ch*0.68f,p);
                p.setFakeBoldText(false);
                for(int c=0;c<cols;c++){
                    int st=gridFirst32+c*stride;
                    float x=lw+c*cw;
                    boolean on=engine.liveMode?engine.livePattern[bar][pad][st]
                                              :engine.pattern[pad][st];
                    boolean head=engine.playing&&engine.liveMode&&bar==engine.liveBar
                        &&currentStep>=st&&currentStep<st+stride;
                    // nota fora da resolucao dentro desta coluna
                    boolean fine=false;
                    if(stride>1)for(int k=1;k<stride;k++)
                        if(engine.liveMode?engine.livePattern[bar][pad][st+k]
                                          :engine.pattern[pad][st+k]){ fine=true; break; }
                    p.setColor(on?(litRow?C_AMBER:head?0xFFFFFFFF:C_ACCENT)
                        :litRow?C_PAD_LIT:head?0xFF3A4A55
                        :(st%8==0?0xFF26282F:0xFF1E2026));
                    cv.drawRoundRect(new android.graphics.RectF(
                        x+1,y+1,x+cw-1,y+ch-1),dp(3),dp(3),p);
                    p.setTextAlign(Paint.Align.CENTER);
                    if(on){
                        p.setColor(0xFF10222E);
                        p.setTextSize(Math.min(ch,cw)*0.62f);
                        cv.drawText("●",x+cw/2,y+ch*0.72f,p);
                    } else if(fine){
                        p.setColor(C_AMBER);
                        cv.drawCircle(x+cw- dp(5),y+dp(5),dp(2.6f),p);
                    }
                }
            }
            // agulha continua tambem aqui (posicao fracionaria do audio)
            if(engine.playing&&engine.liveMode){
                double abs=engine.playheadAbs32();
                if((int)(abs/32)==bar){
                    float fx=lw+(float)((abs%32-gridFirst32)/(double)stride)*cw;
                    if(fx>=lw&&fx<=getWidth()){
                        p.setColor(C_RED); p.setStrokeWidth(dp(2));
                        cv.drawLine(fx,hh,fx,getHeight(),p); p.setStrokeWidth(1);
                    }
                }
            }
        }
        int[] cellAt(float x,float y){
            if(y<headH())return null;
            int r=(int)((y-headH())/cellH());
            if(r<0||r>=gridRowsVisible())return null;
            int pad=15-(gridFirstRow+r);
            if(x<labelW())return new int[]{pad,-1};
            int c=(int)((x-labelW())/cellW());
            if(c<0||c>=gridColsVisible())return null;
            return new int[]{pad,gridFirst32+c*gridStride()};
        }
        public boolean onTouchEvent(MotionEvent e){
            float x=e.getX(),y=e.getY();
            switch(e.getAction()){
                case MotionEvent.ACTION_DOWN: {
                    int[] c=cellAt(x,y);
                    downX=x; downY=y; downMs=System.currentTimeMillis();
                    downPad=c==null?-2:c[0]; downStep=c==null?-1:c[1]; // -2 = regua
                    downLabel=c!=null&&c[1]<0;
                    scrolling=false; paged=false; pageAnchorX=x;
                    downFirst32=gridFirst32; downFirstRow=gridFirstRow;
                    downBar=Math.min(liveGridBar(),effectiveBars()-1);
                    if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
                    return true; }
                case MotionEvent.ACTION_MOVE: {
                    // Arrastar a grade/regua rola facil pros lados (v2.39):
                    // antes so knob 2 no KNOB BANK B rolava, e arrastar
                    // ainda ligava/apagava a casa no soltar. Toque curto
                    // continua ligando/apagando; arrastar e rolagem.
                    if(downLabel)return true; // nome: swipe apaga (como era)
                    float dx=x-downX, dy=y-downY;
                    if(!scrolling&&Math.max(Math.abs(dx),Math.abs(dy))>dp(10)){
                        scrolling=true; scrollHoriz=Math.abs(dx)>=Math.abs(dy);
                    }
                    if(scrolling&&scrollHoriz){
                        if(gridZoom==1){
                            // compasso inteiro na tela: arrastar troca de
                            // compasso (pattern 1 -> 2 -> 3), um por gesto
                            if(!paged&&Math.abs(x-pageAnchorX)>dp(52)){
                                paged=true;
                                int bars=effectiveBars();
                                int dir=x<pageAnchorX?1:-1;
                                liveGridBarSel=((downBar+dir)%bars+bars)%bars;
                                applyGridView(); refreshLiveUi();
                            }
                        }else{
                            int stride=gridStride(), bars=effectiveBars();
                            int pos=downBar*32+downFirst32
                                +Math.round((downX-x)/cellW())*stride;
                            pos=clampInt(pos,0,Math.max(0,bars*32-gridWindow32()));
                            pos=(pos/stride)*stride;
                            liveGridBarSel=pos/32; gridFirst32=pos%32;
                            applyGridView(); invalidate();
                        }
                    }else if(scrolling&&gridZoom>1){
                        gridFirstRow=clampInt(downFirstRow+Math.round((downY-y)/cellH()),
                            0,16-gridRowsVisible());
                        applyGridView(); invalidate();
                    }
                    return true; }
                case MotionEvent.ACTION_UP: {
                    if(scrolling){
                        scrolling=false; downPad=-1;
                        setStatus("Compasso "+(liveGridBar()+1)+" de "+effectiveBars()
                            +" · "+engine.barHitCount(liveGridBar())+" notas"
                            +(gridZoom>1?" · janela "+posLabel(liveGridBar(),gridFirst32):""));
                        refreshLiveUi(); invalidate();
                        return true;
                    }
                    if(downPad<0)return true;
                    boolean held=System.currentTimeMillis()-downMs>450;
                    if(downLabel){
                        if(Math.abs(x-downX)>dp(60)){
                            int bar=liveGridBar(); int n=engine.erasePadInBar(downPad,bar);
                            setStatus(n>0?("PAD"+(downPad+1)+" apagado no compasso "+(bar+1)
                                +": "+n+" nota(s) fora · restam "+engine.liveHitCount()
                                +" · ↩ Desfazer volta")
                                :("PAD"+(downPad+1)+" já estava limpo no compasso "+(bar+1)));
                        } else if(held) erasePadEverywhereUi(downPad);
                        else { lastPad=downPad; selectedTrack=downPad; lightRow(downPad);
                            engine.auditionPad(0,downPad); refreshSelPadLabel(); }
                    } else if(held) erasePadEverywhereUi(downPad);
                    else toggleLiveCellUi(downPad,downStep);
                    downPad=-1; refreshLiveUi(); invalidate();
                    return true; }
                case MotionEvent.ACTION_CANCEL:
                    downPad=-1; scrolling=false; return true;
            }
            return true;
        }
    }
    View buildLiveOverlay(){
        seqName=getSharedPreferences("smcpad",MODE_PRIVATE).getString("seqName","Sequência 1");
        LinearLayout ov=new LinearLayout(this); ov.setOrientation(LinearLayout.VERTICAL);
        ov.setBackgroundColor(C_BG); ov.setPadding(dp(10),dp(8),dp(10),dp(8));

        // --- topo: voltar + título claro + BPM ---
        LinearLayout head=new LinearLayout(this); head.setOrientation(LinearLayout.HORIZONTAL);
        head.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(44)));
        Button backTop=mpcBtn(head,"← Voltar",0.9f); backTop.setTextSize(15);
        backTop.setOnClickListener(v->{ liveOverlay.setVisibility(View.GONE); refreshLabels(); });
        TextView title=new TextView(this); title.setText("Gravar loop");
        title.setTextSize(21); title.setTextColor(C_TEXT);
        title.setTypeface(null,android.graphics.Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1.6f));
        head.addView(title);
        bpmBigBtn=mpcBtn(head,"92 BPM",0.9f); bpmBigBtn.setTextSize(17);
        bpmBigBtn.setOnClickListener(v->{ editBpm(); refreshLiveUi(); });
        Button liveHelp=mpcBtn(head,"?",0.4f); liveHelp.setTextColor(C_MUTED);
        liveHelp.setOnClickListener(v->helpDialog("gravar"));
        ov.addView(head);

        // --- estado em uma frase clara (ou a última ação, por alguns segundos) ---
        liveStatus=new TextView(this); liveStatus.setTextSize(15); liveStatus.setMaxLines(1);
        liveStatus.setEllipsize(android.text.TextUtils.TruncateAt.END); liveStatus.setTextColor(C_TEXT);
        liveStatus.setGravity(Gravity.CENTER_VERTICAL);
        liveStatus.setPadding(dp(4),0,dp(4),0);
        liveStatus.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(22)));
        ov.addView(liveStatus);

        // --- compasso: setas grandes + onde você está ---
        LinearLayout barRow=new LinearLayout(this); barRow.setOrientation(LinearLayout.HORIZONTAL);
        barRow.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(46)));
        livePrevBarBtn=mpcBtn(barRow,"◀",0.7f); livePrevBarBtn.setTextSize(24);
        livePrevBarBtn.setOnClickListener(v->arrowAction(-1));
        liveBarSelBtn=mpcBtn(barRow,"Compasso 1 de 4",2.2f); liveBarSelBtn.setTextSize(17);
        liveBarSelBtn.setOnClickListener(v->{
            if(liveGridBarSel<0){ liveGridBarSel=liveGridBar();
                setStatus("Compasso "+(liveGridBarSel+1)+" fixo na grade — setas/arrastar mudam ele · segura pra repetir só ele");
            } else { liveGridBarSel=-1;
                setStatus("Seguindo o compasso que está tocando");
            }
            refreshLiveUi(); });
        liveBarSelBtn.setOnLongClickListener(v->{ toggleRepeatSelectedBar(); return true; });
        liveNextBarBtn=mpcBtn(barRow,"▶",0.7f); liveNextBarBtn.setTextSize(24);
        liveNextBarBtn.setOnClickListener(v->arrowAction(1));
        ov.addView(barRow);

        // --- copiar compasso: SHIFT da tela + botões óbvios ---
        LinearLayout copyRow=new LinearLayout(this); copyRow.setOrientation(LinearLayout.HORIZONTAL);
        copyRow.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(48)));
        liveShiftBtn=mpcBtn(copyRow,"SHIFT",0.7f); liveShiftBtn.setTextSize(14);
        liveShiftBtn.setOnClickListener(v->{ shift=!shift; updateRightButtons();
            setStatus(shift
                ?"SHIFT ligado: seta ▶ copia pro próximo, ◀ copia pro anterior (SMC ou tela)"
                :"SHIFT desligado: setas só mudam o compasso");
            refreshLiveUi(); });
        liveCopyPrevBtn=mpcBtn(copyRow,"⧉ Copiar pro anterior",1.45f);
        liveCopyPrevBtn.setSingleLine(false); liveCopyPrevBtn.setMaxLines(2);
        liveCopyPrevBtn.setOnClickListener(v->copyBarFrom(-1,shownCopyBarLive));
        styleCopyBtn(liveCopyPrevBtn,false);
        liveCopyNextBtn=mpcBtn(copyRow,"Copiar pro próximo ⧉",1.45f);
        liveCopyNextBtn.setSingleLine(false); liveCopyNextBtn.setMaxLines(2);
        liveCopyNextBtn.setOnClickListener(v->copyBarFrom(1,shownCopyBarLive));
        styleCopyBtn(liveCopyNextBtn,false);
        liveNewBarBtn=mpcBtn(copyRow,"＋ Novo compasso",1.45f);
        liveNewBarBtn.setSingleLine(false); liveNewBarBtn.setMaxLines(2);
        liveNewBarBtn.setTypeface(null,android.graphics.Typeface.BOLD);
        liveNewBarBtn.setOnClickListener(v->addBarDialog());
        ov.addView(copyRow);

        // --- seletores obvios: compassos do loop + resolucao da grade ---
        LinearLayout selRow=new LinearLayout(this); selRow.setOrientation(LinearLayout.HORIZONTAL);
        selRow.setGravity(Gravity.CENTER_VERTICAL);
        selRow.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(36)));
        TextView loopLab=new TextView(this); loopLab.setText("Loop");
        loopLab.setTextSize(12); loopLab.setTextColor(C_MUTED);
        loopLab.setTypeface(null,android.graphics.Typeface.BOLD);
        loopLab.setGravity(Gravity.CENTER);
        loopLab.setLayoutParams(new LinearLayout.LayoutParams(dp(32),ViewGroup.LayoutParams.MATCH_PARENT));
        selRow.addView(loopLab);
        Button loopMinus=mpcBtn(selRow,"−",0.7f);
        loopMinus.setTextSize(18); loopMinus.setTypeface(null,android.graphics.Typeface.BOLD);
        loopMinus.setOnClickListener(v->setLoopBars(Math.max(1,effectiveBars()-1)));
        loopCountBtn=mpcBtn(selRow,"1 compasso",1.2f);
        loopCountBtn.setTextSize(13);
        loopCountBtn.setTypeface(null,android.graphics.Typeface.BOLD);
        loopCountBtn.setOnClickListener(v->chooseBarsDialog());
        Button loopPlus=mpcBtn(selRow,"＋",0.7f);
        loopPlus.setTextSize(16); loopPlus.setTypeface(null,android.graphics.Typeface.BOLD);
        loopPlus.setOnClickListener(v->addBarDialog());
        TextView gradeLab=new TextView(this); gradeLab.setText("Grade");
        gradeLab.setTextSize(12); gradeLab.setTextColor(C_MUTED);
        gradeLab.setTypeface(null,android.graphics.Typeface.BOLD);
        gradeLab.setGravity(Gravity.CENTER);
        gradeLab.setLayoutParams(new LinearLayout.LayoutParams(dp(38),ViewGroup.LayoutParams.MATCH_PARENT));
        selRow.addView(gradeLab);
        for(int i=0;i<4;i++){
            final int res=RES_OPTS[i];
            gridSegBtns[i]=mpcBtn(selRow,"1/"+res,0.8f);
            gridSegBtns[i].setTextSize(12.5f);
            gridSegBtns[i].setTypeface(null,android.graphics.Typeface.BOLD);
            gridSegBtns[i].setOnClickListener(v->setGridRes(res));
        }
        ov.addView(selRow);

        // --- faixa fixa: modo dos knobs + janela da grade na regua ---
        // Tocar na faixa alterna o zoom (sem SMC), segurar volta pra 1x.
        LinearLayout knobRow=new LinearLayout(this); knobRow.setOrientation(LinearLayout.HORIZONTAL);
        knobRow.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(24)));
        liveKnobHint=mpcBtn(knobRow,"KNOBS: FX (KNOB BANK B = trilha)",1f);
        liveKnobHint.setTextSize(11.5f); liveKnobHint.setSingleLine(true);
        liveKnobHint.setOnClickListener(v->{
            setGridZoom(gridZoom>=4?1:gridZoom*2);
            setStatus("Zoom da grade "+gridZoom+"× — arrasta a grade pra rolar · no KNOB BANK B: knob 1 zoom · 2 ↔ · 3 ↕ · segurar a faixa volta pra 1×");
        });
        liveKnobHint.setOnLongClickListener(v->{
            gridZoom=gridRes==32?2:1; gridFirst32=0; gridFirstRow=0;
            applyGridView(); refreshLiveUi();
            setStatus("Zoom da grade "+gridZoom+"× — compasso inteiro na tela");
            return true; });
        ov.addView(knobRow);

        // --- grade de notas = FOCO da tela (canvas, regua Ableton) ---
        liveGridView=new LiveGridView(this);
        liveGridView.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
        ov.addView(liveGridView);
        applyGridView();

        // --- pads MINI: faixa numerada fina (a grade e o foco) ---
        LinearLayout miniRow=new LinearLayout(this); miniRow.setOrientation(LinearLayout.HORIZONTAL);
        miniRow.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(38)));
        for(int pp=0;pp<16;pp++){
            final int pad=pp;
            Button pb=mpcBtn(miniRow,String.valueOf(pp+1),1f);
            pb.setTextSize(11.5f);
            pb.setOnClickListener(v->screenPadTap(pad));
            pb.setOnLongClickListener(v->{ erasePadEverywhereUi(pad); return true; });
            padGridBtns[pp]=pb;
        }
        ov.addView(miniRow);

        // --- transporte: quatro botões grandes, nome claro ---
        LinearLayout transport=new LinearLayout(this); transport.setOrientation(LinearLayout.HORIZONTAL);
        transport.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(56)));
        livePlayBtn=mpcBtn(transport,"▶\nTocar",1f); livePlayBtn.setTextSize(15);
        livePlayBtn.setOnClickListener(v->{
            long now=System.currentTimeMillis();
            if(pendingPauseSingle!=null && now-lastPauseTapMs<380){
                ui.removeCallbacks(pendingPauseSingle); pendingPauseSingle=null; lastPauseTapMs=0;
                if(engine.pausedAll){ engine.resumeAll(); setStatus("▶ Continuando — todos os sons de volta do mesmo ponto"); }
                else { engine.togglePauseAll(); setStatus("⏸ Pausado — toca 2x pra continuar (todos os sons congelados)"); }
                updateRightButtons(); refreshLiveUi(); return;
            }
            lastPauseTapMs=now;
            pendingPauseSingle=()->{ pendingPauseSingle=null;
                engine.resumeAll(); engine.setPlaying(true);
                setStatus("▶ Tocando do início · "+engine.liveHitCount()+" notas gravadas");
                updateRightButtons(); refreshLiveUi(); };
            ui.postDelayed(pendingPauseSingle,320);
        });
        liveStopBtn=mpcBtn(transport,"■\nParar",1f); liveStopBtn.setTextSize(15);
        liveStopBtn.setOnClickListener(v->{ if(pendingPauseSingle!=null){ui.removeCallbacks(pendingPauseSingle);pendingPauseSingle=null;}
            engine.stopTransport(); engine.stopAllLoops(); overdubMode=false;
            setStatus("■ Parado — volta pro compasso 1"); refreshLiveUi(); });
        liveRecBtn=mpcBtn(transport,"● Gravar\nnovo",1.15f); liveRecBtn.setTextSize(14);
        liveRecBtn.setOnClickListener(v->{
            int n=engine.liveHitCount();
            if(engine.liveMode&&n>0){
                new AlertDialog.Builder(this).setTitle("Gravar novo?")
                    .setMessage("Apaga as "+n+" notas atuais e grava do zero. Pra gravar por cima sem apagar, usa \"Gravar por cima\". Dá pra voltar com ↩ Desfazer.")
                    .setPositiveButton("Gravar novo",(d,w)->startRecNovo())
                    .setNegativeButton("Cancelar",null).show();
            } else startRecNovo(); });
        liveOverdubBtn=mpcBtn(transport,"● Gravar\npor cima",1.25f); liveOverdubBtn.setTextSize(14);
        liveOverdubBtn.setOnClickListener(v->{
            if(engine.liveMode&&engine.liveRecording&&overdubMode){
                engine.setLiveRecording(false);
                setStatus("Gravação pausada — o loop continua tocando ("+engine.liveHitCount()+" notas)");
            } else if(engine.liveMode){
                if(!engine.playing) engine.setPlaying(true);
                overdubMode=true; engine.setLiveRecording(true);
                setStatus("● Gravando por cima — toca nos pads, as notas entram no loop");
            } else {
                overdubMode=true; engine.currentBank=0;
                boolean hadPattern=patternHits()>0;
                engine.startLiveLoop(liveBarsSel,1f,liveMetro,false,liveCountIn);
                if(hadPattern)engine.adoptPatternAsLiveBar0();
                setStatus(hadPattern
                    ?"● Gravando por cima do padrão ("+engine.liveHitCount()+" notas mantidas)"
                    :"● Loop criado — grava por cima sem apagar nada");
            }
            refreshLiveUi(); });
        ov.addView(transport);

        // --- linha fina: desfazer / apagar / no tempo / mais ---
        LinearLayout row2=new LinearLayout(this); row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(42)));
        liveUndoBtn=mpcBtn(row2,"↩ Desfazer",1.1f); liveUndoBtn.setTextSize(14);
        liveUndoBtn.setOnClickListener(v->{ setStatus(engine.undoLiveLayer()
            ?"↩ Desfeito · "+engine.liveHitCount()+" notas":"Nada pra desfazer"); refreshLiveUi(); });
        liveEraseBtn=mpcBtn(row2,"🧹 Apagar",1f); liveEraseBtn.setTextSize(14);
        liveEraseBtn.setOnClickListener(v->{ borracha=!borracha; engine.eraseMode=borracha;
            setStatus(borracha?"🧹 Apagar ligado: toca num pad (SMC ou tela) pra apagar as notas dele no compasso atual"
                              :"Apagar desligado — pads voltam a tocar/gravar");
            refreshLiveUi(); });
        Button fixB=mpcBtn(row2,"No tempo",1f); fixB.setTextSize(14);
        fixB.setOnClickListener(v->fixTimingUi());
        Button maisB=mpcBtn(row2,"☰ Mais",0.9f); maisB.setTextSize(14);
        maisB.setOnClickListener(v->liveMoreDialog());
        ov.addView(row2);
        return ov;
    }
    void fixTimingUi(){
        if(!engine.liveMode||engine.liveHitCount()==0){
            setStatus("Nada gravado pra corrigir — grava com ● Gravar novo ou por cima primeiro");
            refreshLiveUi(); return; }
        int div=engine.liveTcDiv==0?gridRes:engine.liveTcDiv;
        int[] r=engine.quantizeLive(div,1f,0,0,0,false,false);
        setStatus(r[0]>0?("⚡ No tempo: "+r[0]+" de "+r[1]+" notas encaixadas"
                +(r[2]>0?" · "+r[2]+" juntou na mesma casa":"")+" · ↩ Desfazer volta")
                        :"Já estava no tempo — nenhuma nota fora do lugar");
        refreshLiveUi();
    }
    /** Tudo que não é essencial, com o estado atual escrito no item. */
    void liveMoreDialog(){
        String[] padModes={"tocar","calar (mute)","só um (solo)","apagar"};
        String[] items={
            "Quantos compassos: "+effectiveBars()+(effectiveBars()==1?" compasso (repete ele)":" compassos")+"  (toca pra escolher 1–8)",
            "Metrônomo (clique): "+(liveMetro?"ligado":"desligado"),
            "Contagem antes de gravar: "+(liveCountIn?"ligada":"desligada"),
            "Balanço (swing): "+swingPct+"%  (toca pra trocar)",
            "Encaixe ao gravar: "+(engine.liveTcDiv==0?"livre (como tocou)":"1/"+engine.liveTcDiv)+"  (toca pra trocar)",
            "Ajuda desta tela (?)",
            "Pads na tela: "+padModes[padGridMode]+"  (toca pra trocar)",
            "Refazer"+(engine.liveRedoCount()>0?" ("+engine.liveRedoCount()+")":" — nada pra refazer"),
            "Apagar a última nota",
            "Limpar este compasso ("+(liveGridBar()+1)+")",
            "Limpar tudo…",
            "Colocar no tempo com opções…",
            "Nome da sequência: "+seqName,
            "Abrir Steps",
            "Exportar WAV do loop",
            "Salvar projeto",
            "Teste de som (kick + snare)"};
        new AlertDialog.Builder(this).setTitle("Mais — gravar loop")
            .setItems(items,(d,w)->{
                switch(w){
                    case 0: chooseBarsDialog(); break;
                    case 1: liveMetro=!liveMetro; engine.metronome=liveMetro;
                        setStatus("Metrônomo "+(liveMetro?"ligado":"desligado"));
                        refreshLiveUi(); liveMoreDialog(); break;
                    case 2: liveCountIn=!liveCountIn;
                        setStatus("Contagem "+(liveCountIn?"ligada: 1 compasso de contagem antes de gravar novo"
                                                           :"desligada: grava na hora"));
                        refreshLiveUi(); liveMoreDialog(); break;
                    case 3: { int[] opts={50,54,58,62,66,70,75};
                        int i=java.util.Arrays.binarySearch(opts,swingPct);
                        swingPct=opts[(i+1)%opts.length];
                        engine.swing=(swingPct-50)/50f;
                        setStatus("Balanço (swing) "+swingPct+"%"+(swingPct==50?" — reto, sem balanço":""));
                        refreshLiveUi(); liveMoreDialog(); } break;
                    case 4: { int[] opts={4,8,16,32,0};
                        engine.liveTcDiv=opts[(java.util.Arrays.asList(4,8,16,32,0).indexOf(engine.liveTcDiv)+1)%5];
                        setStatus(engine.liveTcDiv==0
                            ?"Encaixe livre: grava o tempo exatamente como tocou"
                            :"Encaixe 1/"+engine.liveTcDiv+": a nota cai na casa mais perto ao gravar");
                        refreshLiveUi(); liveMoreDialog(); } break;
                    case 5: helpDialog("gravar"); break;
                    case 6: { String[] names={
                            "TOCAR — toca/grava (com 🧹 Apagar ligado, apaga)",
                            "CALAR (mute) — toca no pad pra calar/liberar a trilha",
                            "SÓ UM (solo) — só as trilhas marcadas tocam",
                            "APAGAR — toca no pad pra apagar ele no compasso atual"};
                        new AlertDialog.Builder(this).setTitle("Pads na tela fazem o quê?")
                            .setItems(names,(dd,ww)->{ padGridMode=ww;
                                setStatus("Pads na tela: "+names[ww]); refreshLiveUi(); }).show();
                        } break;
                    case 7: setStatus(engine.redoLive()
                            ?"↪ Refeito · "+engine.liveHitCount()+" notas":"Nada pra refazer");
                        refreshLiveUi(); break;
                    case 8: { int[] h=engine.deleteLastHit();
                        setStatus(h!=null?("Última nota apagada: PAD"+(h[1]+1)+" compasso "+(h[0]+1)
                                +" · restam "+engine.liveHitCount()+" notas")
                                         :"Nenhuma nota gravada pra apagar");
                        refreshLiveUi(); } break;
                    case 9: { int bar=liveGridBar(); int n=engine.clearLiveBar(bar);
                        setStatus(n>0?("Compasso "+(bar+1)+" limpo: "+n+" nota(s) fora · restam "
                                +engine.liveHitCount()+" · ↩ Desfazer volta")
                                     :("Compasso "+(bar+1)+" já estava vazio"));
                        refreshLiveUi(); } break;
                    case 10: { int n=engine.liveHitCount();
                        if(n==0){ setStatus("Loop já está vazio"); refreshLiveUi(); break; }
                        new AlertDialog.Builder(this).setTitle("Limpar tudo?")
                            .setMessage("Apaga as "+n+" notas do loop inteiro. Dá pra voltar com ↩ Desfazer.")
                            .setPositiveButton("Limpar tudo",(dd,ww)->{
                                int gone=engine.clearLiveUndoable();
                                setStatus("Loop limpo: "+gone+" notas fora · ↩ Desfazer volta tudo");
                                refreshLiveUi(); })
                            .setNegativeButton("Cancelar",null).show(); } break;
                    case 11: quantizeDialog(); break;
                    case 12: renameSeqDialog(); break;
                    case 13: engine.syncPatternFromLive();
                        liveOverlay.setVisibility(View.GONE); showSteps(true); break;
                    case 14: pendingExport=new java.io.File(getCacheDir(),"beat-export.wav");
                        setStatus("Exportando "+engine.liveBars+" compassos do loop…");
                        engine.startCapture(engine.liveBars,pendingExport); break;
                    case 15: saveProjectDialog(); break;
                    case 16: engine.currentBank=0; overdubMode=false;
                        engine.startLiveLoop(1,1f,false,true,true);
                        engine.livePattern[0][0][0]=engine.livePattern[0][0][16]=true;
                        engine.livePattern[0][2][8]=engine.livePattern[0][2][24]=true;
                        for(int pp=0;pp<16;pp++)for(int st=0;st<32;st++)engine.liveVel[0][pp][st]=0.9f;
                        engine.livePadSound[0]=engine.bankA[0]; engine.livePadSound[2]=engine.bankA[2];
                        setStatus("Teste: contagem, depois kick+snare repetindo — se ouvir, está tocando certo");
                        refreshLiveUi(); break;
                }
            }).show();
    }
    void renameSeqDialog(){
        EditText input=new EditText(this); input.setText(seqName); input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle("Nome da sequência").setView(input)
            .setPositiveButton("Salvar",(d,w)->{
                String n=input.getText().toString().trim();
                if(!n.isEmpty()){ seqName=n;
                    getSharedPreferences("smcpad",MODE_PRIVATE).edit().putString("seqName",n).apply(); }
                setStatus("Sequência: "+seqName); refreshLiveUi(); })
            .setNegativeButton("Cancelar",null).show();
    }
    void quantizeDialog(){
        if(!engine.liveMode||engine.liveHitCount()==0){
            setStatus("Nada gravado pra quantizar — grava com REC/OVERDUB primeiro"); return; }
        final int[] div={engine.liveTcDiv==0?16:engine.liveTcDiv};
        final int[] strength={100};
        final int[] scope={0}; // 0 tudo, 1 compasso da grade, 2 pad selecionado
        final boolean[] swingIn={false};
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(24,12,24,4);
        TextView info=new TextView(this); info.setTextSize(15); box.addView(info);
        Button bDiv=new Button(this); styleLight(bDiv,false); bDiv.setTextSize(12); bDiv.setMinHeight(0); bDiv.setMinimumHeight(0); bDiv.setAllCaps(false); box.addView(bDiv);
        Button bStr=new Button(this); styleLight(bStr,false); bStr.setTextSize(12); bStr.setMinHeight(0); bStr.setMinimumHeight(0); bStr.setAllCaps(false); box.addView(bStr);
        Button bScope=new Button(this); styleLight(bScope,false); bScope.setTextSize(12); bScope.setMinHeight(0); bScope.setMinimumHeight(0); bScope.setAllCaps(false); box.addView(bScope);
        Button bSwing=new Button(this); styleLight(bSwing,false); bSwing.setTextSize(12); bSwing.setMinHeight(0); bSwing.setMinimumHeight(0); bSwing.setAllCaps(false); box.addView(bSwing);
        Runnable upd=()->{
            int bar=liveGridBar();
            int[] r=engine.quantizeLive(div[0],strength[0]/100f,scope[0],bar,lastPad,swingIn[0],true);
            bDiv.setText("Grade (TC): 1/"+div[0]+"  (toca pra trocar 1/4 · 1/8 · 1/16 · 1/32)");
            bStr.setText("Força: "+strength[0]+"%  (50 = metade do caminho, mantém humanidade)");
            bScope.setText("Escopo: "+(scope[0]==0?"tudo (loop inteiro)"
                :scope[0]==1?("compasso "+(bar+1)+" (o da grade)")
                             :("PAD"+(lastPad+1)+" "+PAD_ROLES[lastPad]+" (pad selecionado)")));
            bSwing.setText("Incluir swing "+swingPct+"% no alvo: "+(swingIn[0]
                ?"SIM (grava o swing nos hits e volta o playback pra 50% pra não dobrar)":"não"));
            info.setText("Preview: "+r[0]+" de "+r[1]+" hit(s) vão se mover"
                +(r[0]==0?" — já estão no tempo nessa grade.":" pra grade 1/"+div[0]+" com força "+strength[0]+"%.")
                +" Dá pra voltar com ↩ Undo.");
        };
        bDiv.setOnClickListener(v->{ div[0]=div[0]==4?8:div[0]==8?16:div[0]==16?32:4; upd.run(); });
        bStr.setOnClickListener(v->{ strength[0]=strength[0]==100?50:strength[0]==50?75:100; upd.run(); });
        bScope.setOnClickListener(v->{ scope[0]=(scope[0]+1)%3; upd.run(); });
        bSwing.setOnClickListener(v->{ swingIn[0]=!swingIn[0]; upd.run(); });
        upd.run();
        new AlertDialog.Builder(this).setTitle("Quantizar — colocar no tempo")
            .setView(box)
            .setPositiveButton("Quantizar",(d,w)->{
                int bar=liveGridBar();
                int[] r=engine.quantizeLive(div[0],strength[0]/100f,scope[0],bar,lastPad,swingIn[0],false);
                if(r[0]>0&&swingIn[0]){ swingPct=50; engine.swing=0f; }
                setStatus(r[0]>0?("🎯 Quantizado: "+r[0]+" de "+r[1]+" hits movidos pra grade 1/"+div[0]
                        +" · força "+strength[0]+"%"
                        +(scope[0]==1?" · compasso "+(bar+1):scope[0]==2?" · PAD"+(lastPad+1):" · loop inteiro")
                        +(r[2]>0?" · "+r[2]+" fundido(s)":"")
                        +(swingIn[0]?" · swing gravado nos hits, playback 50%":"")
                        +" · ↩ Undo volta")
                                :"Nenhum hit fora do tempo nessa grade — nada mudou");
                refreshLiveUi(); })
            .setNegativeButton("Cancelar",null).show();
    }
    void screenPadTap(int pad){
        lastPad=pad;
        if(padGridMode!=0)lightRow(pad); // mute/solo/apagar tambem mostra a linha
        switch(padGridMode){
            case 1: engine.padMute[pad]=!engine.padMute[pad];
                setStatus("PAD"+(pad+1)+" ("+PAD_ROLES[pad]+") "+(engine.padMute[pad]?"calado (mute)":"liberado"));
                break;
            case 2: engine.padSolo[pad]=!engine.padSolo[pad];
                setStatus("PAD"+(pad+1)+" ("+PAD_ROLES[pad]+") "+(engine.padSolo[pad]?"solo: só as trilhas marcadas tocam":"solo desligado"));
                break;
            case 3: { int bar=engine.liveMode?engine.liveBar:0;
                int n=engine.liveMode?engine.erasePadInBar(pad,bar):0;
                setStatus(!engine.liveMode?"Grava um loop primeiro (● Gravar novo ou por cima)"
                    :n>0?("PAD"+(pad+1)+" apagado no compasso "+(bar+1)+": "+n+" nota(s) fora · restam "+engine.liveHitCount()+" · ↩ Desfazer volta")
                         :("PAD"+(pad+1)+" já estava limpo no compasso "+(bar+1)));
                break; }
            default: padHit(pad,0.95f); break; // tocar/gravar; com Erase ligado o padHit apaga
        }
        refreshLiveUi(); refreshSelPadLabel();
    }
    int liveGridBar(){
        if(liveGridBarSel>=0) return Math.min(liveGridBarSel,Math.max(0,engine.liveBars-1));
        return engine.liveMode?engine.liveBar:0;
    }
    void toggleLiveCellUi(int pad,int stp){
        selectedTrack=pad; lightRow(pad);
        if(!engine.liveMode){
            engine.pattern[pad][stp]=!engine.pattern[pad][stp];
            setStatus((engine.pattern[pad][stp]?"Nota ligada: ":"Nota apagada: ")+"PAD"+(pad+1)+" em "+posLabel(0,stp));
            refreshLiveUi(); return;
        }
        int bar=liveGridBar();
        int r=engine.toggleLiveCell(bar,pad,stp);
        setStatus(r==1?("Nota ligada: PAD"+(pad+1)+" em "+posLabel(bar,stp)+" · "+engine.liveHitCount()+" notas")
                :r==0?("Nota apagada: PAD"+(pad+1)+" em "+posLabel(bar,stp)+" · restam "+engine.liveHitCount()+" notas · ↩ Desfazer volta")
                      :"Célula fora do loop");
        refreshLiveUi();
    }
    void erasePadEverywhereUi(int pad){
        if(!engine.liveMode){ setStatus("Grava um loop primeiro (● Gravar novo ou por cima)"); return; }
        int n=engine.erasePadEverywhere(pad);
        setStatus(n>0?("PAD"+(pad+1)+" ("+PAD_ROLES[pad]+") apagado no loop todo: "+n+" nota(s) fora · restam "+engine.liveHitCount()+" · ↩ Desfazer volta")
                     :("PAD"+(pad+1)+" já estava limpo no loop"));
        refreshLiveUi();
    }
    void refreshLiveUi(){
        if(liveStatus==null)return;
        ui.post(()->{
            if(bpmBigBtn!=null) bpmBigBtn.setText((int)engine.bpm+" BPM");
            int bars=effectiveBars();
            int gbar=Math.min(liveGridBar(),bars-1);
            boolean recActive=engine.liveRecording&&!overdubMode;
            boolean odActive=engine.liveRecording&&overdubMode;
            if(livePlayBtn!=null){ livePlayBtn.setText(engine.pausedAll?"▶\nSegue":"▶\nTocar");
                styleDark(livePlayBtn,(engine.playing||engine.pausedAll)&&!engine.liveRecording?C_ACCENT:0); }
            if(liveRecBtn!=null){ liveRecBtn.setText(engine.countInActive?"● Contagem…"
                    :recActive?"● Gravando":"● Gravar\nnovo");
                styleDark(liveRecBtn,recActive||engine.countInActive?0xFFC62828:0);
                if(!(recActive||engine.countInActive))liveRecBtn.setTextColor(0xFFFF8A80); }
            if(liveOverdubBtn!=null){ liveOverdubBtn.setText(odActive?"● Gravando\npor cima":"● Gravar\npor cima");
                styleDark(liveOverdubBtn,odActive?C_ACCENT:0); }
            if(liveUndoBtn!=null){ liveUndoBtn.setText("↩ Desfazer");
                liveUndoBtn.setAlpha(engine.liveLayers()>0?1f:0.45f); }
            if(liveEraseBtn!=null){ liveEraseBtn.setText(borracha?"🧹 Apagar ●":"🧹 Apagar");
                styleDark(liveEraseBtn,borracha?C_ACCENT:0); }
            if(liveShiftBtn!=null){ liveShiftBtn.setText(shift?"SHIFT ●":"SHIFT");
                styleDark(liveShiftBtn,shift?C_AMBER:0); }
            if(liveBarSelBtn!=null){
                StringBuilder dots=new StringBuilder();
                for(int b=0;b<bars;b++) dots.append(b==gbar?"●":"○");
                boolean onlyThis=bars>1&&engine.loopStartEff()==gbar*32
                    &&engine.loopEndEff()==(gbar+1)*32;
                liveBarSelBtn.setText("Compasso "+(gbar+1)+" de "+bars+"  "+dots
                    +" · "+engine.barHitCount(gbar)+" notas"
                    +(onlyThis?" · repetindo ele":liveGridBarSel<0?"":" · fixo"));
                styleDark(liveBarSelBtn,onlyThis?C_AMBER:liveGridBarSel<0?C_ACCENT:0); }
            if(loopCountBtn!=null)loopCountBtn.setText(bars==1
                ?"1 compasso":bars+" compassos");
            shownCopyBarLive=gbar; // fonte congelada = a do rotulo (v2.38)
            if(liveCopyPrevBtn!=null){
                liveCopyPrevBtn.setText(gbar>0
                    ?"⧉ Copiar pro anterior\n"+(gbar+1)+" → "+gbar
                    :"⧉ Copiar pro anterior");
                styleCopyBtn(liveCopyPrevBtn,gbar>0&&engine.liveMode); }
            if(liveCopyNextBtn!=null){
                liveCopyNextBtn.setText("Copiar pro próximo ⧉\n"+(gbar+1)+" → "+(gbar+2)
                    +(gbar>=bars-1?" (novo)":""));
                styleCopyBtn(liveCopyNextBtn,bars<8&&engine.liveMode); }
            // estado em frase clara; a última ação fica alguns segundos na frente
            String st;
            if(engine.countInActive) st="Contagem… prepara pra tocar";
            else if(recActive) st="● Gravando · compasso "+(engine.liveBar+1)+" de "+bars;
            else if(odActive) st="● Gravando por cima · compasso "+(engine.liveBar+1)+" de "+bars
                +" · "+engine.liveHitCount()+" notas";
            else if(engine.pausedAll) st="⏸ Pausado — toca 2x em Tocar pra continuar";
            else if(engine.playing&&engine.liveMode) st="▶ Tocando · compasso "+(engine.liveBar+1)
                +" de "+bars+" · "+engine.liveHitCount()+" notas";
            else if(engine.playing) st="▶ Tocando · "+(int)engine.bpm+" BPM";
            else if(engine.liveMode&&engine.liveHitCount()>0) st="Parado · "+engine.liveHitCount()
                +" notas gravadas · Tocar ou Gravar por cima";
            else st="Aperta ● Gravar novo e toca nos pads";
            if(borracha) st+=" · 🧹 Apagar ligado";
            else if(padGridMode==1) st+=" · pads: calar (mute)";
            else if(padGridMode==2) st+=" · pads: só um (solo)";
            else if(padGridMode==3) st+=" · pads: apagar";
            if(liveMsg!=null&&!liveMsg.isEmpty()
                    &&System.currentTimeMillis()-liveMsgMs<4500) st=liveMsg;
            liveStatus.setText(st);
            applyGridView(); // modo/janela/seletores (texto so muda se mudou)
            if(liveGridView!=null)liveGridView.invalidate();
            for(int pad=0;pad<16;pad++){
                boolean litRow=pad==litRowPad
                    &&System.currentTimeMillis()<litRowUntil;
                if(padGridBtns[pad]!=null){
                    padGridBtns[pad].setText(String.valueOf(pad+1));
                    padGridBtns[pad].setTextColor(engine.padMute[pad]?0xFFFF8A80
                        :engine.padSolo[pad]?C_AMBER:pad==lastPad?C_PAD_LIT:C_TEXT);
                    padGridBtns[pad].setBackgroundColor(engine.padMute[pad]?0xFF6D1B1B
                        :engine.padSolo[pad]?0xFF7A5A00
                        :padGridMode==3||borracha?0xFF4A3400
                        :pad==lastPad?0xFF2E4A5A:0xFF2B2C33);
                }
            }
        });
    }
    // ---------- voice ----------
    void recordVoice(){
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},2); return;
        }
        setStatus("Gravando voz 3s… fala aí!");
        new Thread(()->{
            int sr=Engine.SR, len=sr*3;
            int min=AudioRecord.getMinBufferSize(sr,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            AudioRecord rec=new AudioRecord(MediaRecorder.AudioSource.MIC,sr,AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,Math.max(min,sr));
            short[] buf=new short[len]; rec.startRecording();
            int got=0; while(got<len){ int n=rec.read(buf,got,len-got); if(n<=0)break; got+=n; }
            rec.stop(); rec.release();
            float[] all=new float[got]; for(int i=0;i<got;i++)all[i]=buf[i]/32768f;
            int slice=Math.max(1,got/8);
            for(int p=0;p<8;p++){
                float[] d=new float[slice];
                System.arraycopy(all,p*slice,d,0,Math.min(slice,got-p*slice));
                engine.bankC[p]=Decode.finish(new Engine.Sound(d,1,"Voz "+(p+1)));
            }
            for(int p=8;p<16;p++) engine.bankC[p]=null; // sem residuo do kit no resto do C
            engine.currentBank=0;
            ui.post(()->{ refreshLabels(); setStatus("Voz chopada em 8 pads no Banco C (tela no Banco A, PAD BANK pra tocar)"+(engine.bankC[0]!=null?engine.bankC[0].procInfo():"")); });
        }).start();
    }

    // ---------- export WAV ----------
    java.io.File pendingExport;
    void exportDialog(){
        String[] opts={"2 compassos","4 compassos","8 compassos","16 compassos"};
        int[] bars={2,4,8,16};
        new AlertDialog.Builder(this).setTitle("Exportar beat WAV")
            .setItems(opts,(d,w)->{
                pendingExport=new java.io.File(getCacheDir(),"beat-export.wav");
                setStatus("Exportando "+bars[w]+" compassos… toca aí (captura do master com FX)");
                engine.startCapture(bars[w],pendingExport);
            }).show();
    }
    public void onCaptureDone(java.io.File f,boolean ok){
        ui.post(()->{
            if(!ok){ setStatus("Erro exportando WAV"); return; }
            setStatus("Beat pronto, escolhe onde salvar");
            Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.setType("audio/wav"); i.putExtra(Intent.EXTRA_TITLE,"beat-"+(int)engine.bpm+"bpm.wav");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i,43);
        });
    }
    // ---------- projetos ----------
    android.content.SharedPreferences projPrefs(){
        return getSharedPreferences("projetos",MODE_PRIVATE);
    }
    void projectsDialog(){
        java.util.List<String> names=new java.util.ArrayList<>();
        for(String k:projPrefs().getAll().keySet()) if(k.startsWith("p:"))names.add(k.substring(2));
        java.util.Collections.sort(names);
        String[] items=new String[names.size()+1];
        items[0]="＋ Salvar projeto atual…";
        for(int i=0;i<names.size();i++)items[i+1]=names.get(i);
        new AlertDialog.Builder(this).setTitle("Projetos")
            .setItems(items,(d,w)->{
                if(w==0) saveProjectDialog();
                else loadProject(names.get(w-1));
            }).show();
    }
    void saveProjectDialog(){
        EditText input=new EditText(this); input.setHint("nome do beat"); input.setText(seqName); input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle("Salvar projeto").setView(input)
            .setPositiveButton("Salvar",(d,w)->{
                String name=input.getText().toString().trim();
                if(name.isEmpty())name="beat "+new java.text.SimpleDateFormat("dd/MM HH:mm").format(new java.util.Date());
                saveProject(name);
            }).setNegativeButton("Cancelar",null).show();
    }
    void saveProject(String name){
        StringBuilder sb=new StringBuilder();
        sb.append("bpm=").append(engine.bpm).append(";swing=").append(engine.swing)
          .append(";kit=").append(kitIndex).append(";quant=").append(engine.quantize)
          .append(";bank=").append(engine.currentBank).append(";preset=").append(midi==null?"Padrão":midi.preset())
          .append(";vol=").append(engine.masterVol).append(";ring=").append(engine.ringAmt)
          .append(";comb=").append(engine.combAmt).append(";eq=").append(engine.eqLowGain)
          .append(",").append(engine.eqHighGain).append(",").append(engine.eqLowFreq)
          .append(",").append(engine.eqHighFreq).append(";start=").append(engine.sampleStart)
          .append(";len=").append(engine.sampleLength).append(";soloRow=").append(engine.soloRow)
          .append(";pressure=").append(engine.pressureMode).append("\n");
        // fx= (legado) = FX do pad selecionado, pra versao antiga abrir;
        // padfx= = jogo de cada banco x pad (v2.34)
        sb.append("fx="); for(int i=0;i<8;i++)
            sb.append(engine.padFx[engine.currentBank][lastPad][i]).append(",");
        sb.append("\npadfx=");
        for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++)for(int i=0;i<8;i++)
            sb.append(engine.padFx[b][pd][i]).append(",");
        sb.append("\nrowVol="); for(int i=0;i<4;i++)sb.append(engine.rowVol[i]).append(",");
        sb.append("\npadVol="); for(int b=0;b<4;b++)for(int i=0;i<16;i++)sb.append(engine.padVol[b][i]).append(",");
        sb.append("\nrowMute="); for(int i=0;i<4;i++)sb.append(engine.rowMute[i]?1:0);
        sb.append("\nloops="); boolean[] lo=engine.loopState();
        for(int i=0;i<16;i++)sb.append(lo[i]?1:0);
        sb.append("\nsteps=32;gridRes=").append(gridRes);
        sb.append("\nlooprange=").append(engine.loopStartEff())
          .append(";").append(engine.loopEndEff());
        sb.append("\npattern=");
        for(int p=0;p<16;p++)for(int st=0;st<32;st++)sb.append(engine.pattern[p][st]?1:0);
        sb.append("\nassign=");
        for(java.util.Map.Entry<String,String> e:assignments.entrySet()){
            if(sampler!=null&&sampler.excludeAssignmentKey(e.getKey())) continue;
            sb.append(e.getKey()).append("|").append(e.getValue()).append(";;");
        }
        if(sampler!=null) sampler.appendProject(sb);
        sb.append("\nlive=").append(engine.liveMode?1:0).append(";").append(engine.liveBars);
        sb.append("\nlivepat=");
        for(int b=0;b<engine.liveBars;b++)for(int pp=0;pp<16;pp++)for(int st=0;st<32;st++)
            sb.append(engine.livePattern[b][pp][st]?1:0);
        sb.append("\nlivevel=");
        for(int b=0;b<engine.liveBars;b++)for(int pp=0;pp<16;pp++)for(int st=0;st<32;st++)
            sb.append(engine.liveVel[b][pp][st]).append(",");
        sb.append("\nliveoff=");
        for(int b=0;b<engine.liveBars;b++)for(int pp=0;pp<16;pp++)for(int st=0;st<32;st++)
            sb.append(engine.liveOffset[b][pp][st]).append(",");
        sb.append("\nvel=");
        for(int p=0;p<16;p++)for(int st=0;st<32;st++)sb.append(engine.patternVel[p][st]).append(",");
        // chop slices bank C -> wav files
        try{
            java.io.File dir=new java.io.File(getFilesDir(),"projetos/"+name.replaceAll("[^A-Za-z0-9_-]","_"));
            dir.mkdirs();
            if(sampler!=null) sampler.writeProjectSource(dir);
            for(int p=0;p<16;p++){
                Engine.Sound snd=engine.bankC[p]; if(snd==null)continue;
                if(sampler!=null&&sampler.isSlice(2,p,snd))continue; // fonte+cortes ja salvam a fatia
                java.io.File f=new java.io.File(dir,"chop"+p+".wav");
                try(java.io.FileOutputStream fos=new java.io.FileOutputStream(f)){
                    int frames=snd.frames(), base=snd.offset();
                    Engine.writeWavHeader(fos,frames*4);
                    for(int i=0;i<frames;i++){
                        float l=snd.channels==1?snd.data[base+i]:snd.data[(base+i)*2];
                        float r=snd.channels==1?snd.data[base+i]:snd.data[(base+i)*2+1];
                        short sl=(short)(Math.max(-1,Math.min(1,l))*32767);
                        short sr2=(short)(Math.max(-1,Math.min(1,r))*32767);
                        fos.write(sl&0xff);fos.write((sl>>8)&0xff);
                        fos.write(sr2&0xff);fos.write((sr2>>8)&0xff);
                    }
                }
            }
        }catch(Exception ignored){}
        projPrefs().edit().putString("p:"+name,sb.toString()).apply();
        setStatus("Projeto '"+name+"' salvo");
    }
    void loadProject(String name){
        String data=projPrefs().getString("p:"+name,null);
        if(data==null){ setStatus("Projeto não encontrado"); return; }
        java.util.Map<String,String> kv=new java.util.HashMap<>();
        for(String line:data.split("\n"))for(String part:line.split(";")){
            int eq=part.indexOf('='); if(eq>0)kv.put(part.substring(0,eq),part.substring(eq+1));
        }
        try{
            engine.bpm=Double.parseDouble(kv.getOrDefault("bpm","92"));
            engine.swing=Float.parseFloat(kv.getOrDefault("swing","0.1"));
            engine.quantize=Integer.parseInt(kv.getOrDefault("quant","16"));
            engine.masterVol=Float.parseFloat(kv.getOrDefault("vol","0.9"));
            engine.ringAmt=Float.parseFloat(kv.getOrDefault("ring","0"));
            engine.combAmt=Float.parseFloat(kv.getOrDefault("comb","0"));
            engine.sampleStart=Float.parseFloat(kv.getOrDefault("start","0"));
            engine.sampleLength=Float.parseFloat(kv.getOrDefault("len","1"));
            engine.soloRow=Integer.parseInt(kv.getOrDefault("soloRow","-1"));
            engine.pressureMode=Integer.parseInt(kv.getOrDefault("pressure","0"));
            String[] eq=kv.getOrDefault("eq","1,1,0.08,0.35").split(",");
            engine.eqLowGain=Float.parseFloat(eq[0]);engine.eqHighGain=Float.parseFloat(eq[1]);
            engine.eqLowFreq=Float.parseFloat(eq[2]);engine.eqHighFreq=Float.parseFloat(eq[3]);
            String[] pfx=kv.getOrDefault("padfx","").split(",");
            if(pfx.length>=512&&!pfx[0].isEmpty()){
                int n=0;
                for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++)for(int i=0;i<8;i++){
                    if(i!=KNOB_VOLUME&&!pfx[n].isEmpty())
                        engine.padFx[b][pd][i]=clamp01(Float.parseFloat(pfx[n]));
                    n++;
                }
            }else{
                // Projeto antigo: o FX era global. Aplica em todos os pads
                // pra o projeto soar como foi salvo; dali em diante cada
                // pad ajusta o seu (Mais > Zerar FX limpa um por um).
                String[] fx=kv.getOrDefault("fx","").split(",");
                for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++){
                    engine.resetPadFx(b,pd);
                    for(int i=0;i<8&&i<fx.length;i++)
                        if(i!=KNOB_VOLUME&&!fx[i].isEmpty())
                            engine.padFx[b][pd][i]=clamp01(Float.parseFloat(fx[i]));
                }
            }
            engine.snapPadFx(); saveAllPadFx();
            String[] pv=kv.getOrDefault("padVol","").split(",");
            if(pv.length>=64&&!pv[0].isEmpty()){
                for(int b=0;b<4;b++)for(int i=0;i<16;i++)
                    engine.padVol[b][i]=clamp(Float.parseFloat(pv[b*16+i]),0f,PAD_VOL_MAX);
            } else {
                // projeto antigo: volume de fileira vira volume dos pads dela
                String[] rv=kv.getOrDefault("rowVol","").split(",");
                for(int r=0;r<4&&r<rv.length;r++)if(!rv[r].isEmpty()){
                    float g=clamp(Float.parseFloat(rv[r]),0f,PAD_VOL_MAX);
                    for(int i=0;i<4;i++)engine.padVol[0][r*4+i]=g;
                }
            }
            saveVolumes();
            String rm=kv.getOrDefault("rowMute","0000");
            for(int i=0;i<4&&i<rm.length();i++)engine.rowMute[i]=rm.charAt(i)=='1';
            int kit=Integer.parseInt(kv.getOrDefault("kit","0"));
            if((kit>=0&&kit<5)||kit>=100||hasImported)applyKit(kit); // kit salvo de versao antiga fora do mapa cai no padrao
            // v2.36: projeto novo guarda 32 passos/compasso; antigo (16)
            // migra dobrando a posicao (semicolcheia k -> passo 2k)
            boolean legacySteps=!kv.getOrDefault("steps","").equals("32");
            int savedRes=Integer.parseInt(kv.getOrDefault("gridRes","16"));
            if(savedRes==4||savedRes==8||savedRes==16||savedRes==32)setGridRes(savedRes);
            String pat=kv.getOrDefault("pattern","");
            for(int p=0;p<16;p++)for(int st=0;st<32;st++)engine.pattern[p][st]=false;
            for(int p=0;p<16;p++)for(int st=0;st<(legacySteps?16:32);st++){
                int idx=p*(legacySteps?16:32)+st;
                engine.pattern[p][legacySteps?st*2:st]=idx<pat.length()&&pat.charAt(idx)=='1';
            }
            String[] vel=kv.getOrDefault("vel","").split(",");
            for(int p=0;p<16;p++)for(int st=0;st<(legacySteps?16:32);st++){
                int idx=p*(legacySteps?16:32)+st;
                if(idx<vel.length&&!vel[idx].isEmpty())
                    engine.patternVel[p][legacySteps?st*2:st]=Float.parseFloat(vel[idx]);
            }
            String liveHdr=kv.getOrDefault("live","");
            if(!liveHdr.isEmpty()){
                String[] lh=liveHdr.split(";");
                engine.liveMode=lh[0].equals("1");
                engine.liveBars=Math.max(1,Math.min(8,Integer.parseInt(lh[1])));
                liveBarsSel=engine.liveBars;
                String lp=kv.getOrDefault("livepat","");
                String[] lv=kv.getOrDefault("livevel","").split(",");
                String[] lo2=kv.getOrDefault("liveoff","").split(",");
                int idx=0, srcSteps=legacySteps?16:32;
                for(int b=0;b<8;b++)for(int pp=0;pp<16;pp++)for(int st=0;st<32;st++){
                    engine.livePattern[b][pp][st]=false; engine.liveOffset[b][pp][st]=0f; }
                for(int b=0;b<engine.liveBars;b++)for(int pp=0;pp<16;pp++)for(int st=0;st<srcSteps;st++){
                    int dst=legacySteps?st*2:st;
                    engine.livePattern[b][pp][dst]=idx<lp.length()&&lp.charAt(idx)=='1';
                    if(idx<lv.length&&!lv[idx].isEmpty())engine.liveVel[b][pp][dst]=Float.parseFloat(lv[idx]);
                    // offset antigo era fracao de semicolcheia: vira fracao de 1/32
                    if(idx<lo2.length&&!lo2[idx].isEmpty())
                        engine.liveOffset[b][pp][dst]=Float.parseFloat(lo2[idx])*(legacySteps?2f:1f);
                    idx++;
                }
                for(int pp=0;pp<16;pp++)engine.livePadSound[pp]=null; // sons vêm do kit carregado
                engine.liveBar=0; engine.syncPatternFromLive();
                String lr=kv.getOrDefault("looprange","");
                if(!lr.isEmpty()){
                    String[] lrp=lr.split(";");
                    if(lrp.length>=2)engine.setLoopRange(
                        Integer.parseInt(lrp[0]),Integer.parseInt(lrp[1]));
                } else engine.setLoopRange(0,engine.loopTotal32());
            }
            engine.currentBank=Integer.parseInt(kv.getOrDefault("bank","0"));
            if(midi!=null)midi.setPreset(kv.getOrDefault("preset","Padrão"));
            // chop slices
            java.io.File dir=new java.io.File(getFilesDir(),"projetos/"+name.replaceAll("[^A-Za-z0-9_-]","_"));
            for(int p=0;p<16;p++){
                java.io.File f=new java.io.File(dir,"chop"+p+".wav");
                if(f.exists()){
                    byte[] bytes=java.nio.file.Files.readAllBytes(f.toPath());
                    Engine.Sound snd=Decode.fromBytes(bytes,"Chop "+(p+1),16);
                    if(snd!=null)engine.bankC[p]=snd;
                }
            }
            String samplerNote=sampler!=null?sampler.loadProject(kv,dir):"";
            try{ engine.currentBank=Math.max(0,Math.min(3,Integer.parseInt(kv.getOrDefault("bank","0")))); }catch(Exception ignored){}
            String asg=kv.getOrDefault("assign","");
            if(!asg.isEmpty()&&library!=null){
                assignments.clear(); assignmentSounds.clear();
                for(String pair:asg.split(";;")){
                    int bar=pair.indexOf('|'); if(bar<=0)continue;
                    String key=pair.substring(0,bar);
                    if(sampler!=null&&sampler.excludeAssignmentKey(key))continue;
                    assignments.put(key,pair.substring(bar+1));
                }
                persistAssignments(); applyAssignmentsAsync();
            }
            String loops=kv.getOrDefault("loops","");
            boolean[] lo=new boolean[16];
            for(int i=0;i<16&&i<loops.length();i++)lo[i]=loops.charAt(i)=='1';
            engine.restoreLoops(lo);
            refreshLabels();
            setStatus("Projeto '"+name+"' carregado"+samplerNote);
        }catch(Exception e){ setStatus("Erro carregando projeto: "+e.getMessage()); }
    }
    // ---------- Engine.Listener ----------
    public void onPadFlash(int pad,boolean armed){
        if(midi!=null) midi.flashLedPad(engine.currentBank,pad);
        ui.post(()->{ if(pads[pad]!=null){ pads[pad].flash(armed); } });
    }
    public void onStep(int step){ // step de 1/32 (0..31)
        currentStep=step;
        ui.post(this::kickPlayheadLoop);
        ui.post(()->{ for(int i=0;i<16;i++) stepDots[i].setBackgroundColor(i==step/2?C_AMBER:0xFF33363F);
            if(stepView!=null&&stepOverlay.getVisibility()==View.VISIBLE)stepView.invalidate();
            if(liveOverlay!=null&&liveOverlay.getVisibility()==View.VISIBLE)refreshLiveUi();
            if(trackView!=null&&trackOverlay!=null&&trackOverlay.getVisibility()==View.VISIBLE)trackView.invalidate(); });
    }
    void showSteps(boolean show){
        stepOverlay.setVisibility(show?View.VISIBLE:View.GONE);
        if(show){
            if(engine.liveMode){ stepBar=Math.max(0,Math.min(stepBar,engine.liveBars-1)); }
            if(stepBarBtn!=null) stepBarBtn.setText(engine.liveMode
                ?"Compasso "+(stepBar+1)+"/"+engine.liveBars:"Compasso 1");
            stepTitle.setText("Steps — "+patternState()
                +(engine.liveMode?" · hits gravados "+engine.liveHitCount()+" no loop":"")
                +" · trilha: "+trackName(selectedTrack)
                +" · toque nas células · segurar = velocity");
            stepView.invalidate(); }
    }
    String trackName(int pad){
        Engine.Sound s=engine.bankA[pad];
        return "PAD"+(pad+1)+(s!=null?" "+s.name:"");
    }
    View buildStepOverlay(){
        LinearLayout ov=new LinearLayout(this); ov.setOrientation(LinearLayout.VERTICAL);
        ov.setBackgroundColor(C_BG); ov.setPadding(12,8,12,8);
        LinearLayout bar=new LinearLayout(this); bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        stepTitle=new TextView(this); stepTitle.setTextSize(15); stepTitle.setTextColor(C_TEXT);
        stepTitle.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        bar.addView(stepTitle);
        Button viewBtn=smallBtn(bar,"Grade 1/16");
        viewBtn.setOnClickListener(v->{
            int i=java.util.Arrays.binarySearch(RES_OPTS,gridRes);
            setGridRes(RES_OPTS[(i+1)%4]);
            viewBtn.setText("Grade 1/"+gridRes); stepView.invalidate(); });
        Button bpmBtn=smallBtn(bar,"BPM "+(int)engine.bpm);
        bpmBtn.setOnClickListener(v->editBpm());
        stepBpmBtn=bpmBtn;
        stepBarBtn=smallBtn(bar,"Compasso 1");
        stepBarBtn.setOnClickListener(v->{
            int bars=engine.liveMode?engine.liveBars:1;
            stepBar=(stepBar+1)%bars; showSteps(true); });
        Button playBtn=smallBtn(bar,"▶/⏸");
        playBtn.setOnClickListener(v->rightButton(5));
        Button clearBtn=smallBtn(bar,"Limpar");
        clearBtn.setOnClickListener(v->{
            boolean[][] pat=engine.liveMode?engine.livePattern[stepBar]:engine.pattern;
            for(int i=0;i<32;i++)pat[selectedTrack][i]=false;
            stepView.invalidate(); });
        Button closeBtn=smallBtn(bar,"Voltar");
        closeBtn.setOnClickListener(v->showSteps(false));
        ov.addView(bar);
        stepView=new StepView(this);
        stepView.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
        ov.addView(stepView);
        return ov;
    }
    class StepView extends View {
        long downMs; float downX,downY;
        StepView(android.content.Context c){ super(c); }
        float labelW(){ return 92f; } float headH(){ return 30f; }
        float cellW(){ return (getWidth()-labelW())/gridRes; }
        float cellH(){ return (getHeight()-headH())/16f; }
        protected void onDraw(Canvas cv){
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            int cols=gridRes, stride=32/cols;
            // header numbers + playhead
            p.setTextAlign(Paint.Align.CENTER); p.setTextSize(13);
            for(int c=0;c<cols;c++){
                int step=c*stride;
                boolean head=engine.playing&&currentStep>=step&&currentStep<step+stride;
                if(head){ p.setColor(0x337B61FF);
                    cv.drawRect(labelW()+c*cellW(),0,labelW()+(c+1)*cellW(),getHeight(),p); }
                p.setColor(step%8==0?C_TEXT:C_MUTED);
                cv.drawText(step%8==0?(stepBar+1)+"."+(step/8+1)
                    :String.valueOf(gridRes==8?(step%8)/4+1:gridRes==16?(step%8)/2+1:(step%8)+1),
                    labelW()+(c+0.5f)*cellW(),20,p);
            }
            for(int pad=15;pad>=0;pad--){ // PAD16 top .. PAD1 bottom, like hardware
                int row=15-pad; float y=headH()+row*cellH();
                if(pad==selectedTrack){ p.setColor(0xFFE7E2F2);
                    cv.drawRect(0,y,getWidth(),y+cellH(),p); }
                p.setColor(pad==selectedTrack?C_TEXT:C_MUTED);
                p.setTextAlign(Paint.Align.LEFT); p.setTextSize(13);
                p.setFakeBoldText(pad==selectedTrack);
                cv.drawText(trackName(pad),6,y+cellH()*0.68f,p);
                p.setFakeBoldText(false);
                for(int c=0;c<cols;c++){
                    int step=c*stride;
                    float x=labelW()+c*cellW();
                    boolean on=engine.liveMode?engine.livePattern[stepBar][pad][step]
                                               :engine.pattern[pad][step];
                    float vel=engine.liveMode?engine.liveVel[stepBar][pad][step]
                                              :engine.patternVel[pad][step];
                    p.setColor(on?C_AMBER:(step%8==0?0xFF33363F:0xFF26282F));
                    if(on)p.setAlpha((int)(90+165*vel)); else p.setAlpha(255);
                    android.graphics.RectF r=new android.graphics.RectF(
                        x+2,y+2,x+cellW()-2,y+cellH()-2);
                    cv.drawRoundRect(r,8,8,p); p.setAlpha(255);
                }
            }
        }
        public boolean onTouchEvent(MotionEvent e){
            if(e.getAction()==MotionEvent.ACTION_DOWN){
                downMs=System.currentTimeMillis(); downX=e.getX(); downY=e.getY(); return true;
            }
            if(e.getAction()!=MotionEvent.ACTION_UP) return true;
            float x=e.getX(),y=e.getY();
            int row=(int)((y-headH())/cellH());
            if(row<0||row>15) return true;
            int pad=15-row;
            if(x<labelW()){ // select track + audition
                selectedTrack=pad; engine.audition(pad);
                stepTitle.setText("Steps · "+trackName(pad));
                invalidate(); return true;
            }
            int col=(int)((x-labelW())/cellW());
            if(col<0||col>=gridRes) return true;
            int step=col*(32/gridRes);
            selectedTrack=pad;
            boolean[][] pat=engine.liveMode?engine.livePattern[stepBar]:engine.pattern;
            float[][] pvel=engine.liveMode?engine.liveVel[stepBar]:engine.patternVel;
            if(System.currentTimeMillis()-downMs>450){ // long press: velocity cycle
                pat[pad][step]=true;
                float v=pvel[pad][step];
                pvel[pad][step]=v>0.85f?0.4f:v>0.55f?1.0f:0.7f;
                setStatus(trackName(pad)+" "+posLabel(stepBar,step)+" velocity "
                    +(int)(pvel[pad][step]*100)+"%");
            } else {
                pat[pad][step]=!pat[pad][step];
                if(pat[pad][step]){ if(pvel[pad][step]==0)pvel[pad][step]=engine.fullVelocity?1.0f:0.9f; engine.audition(pad); }
            }
            if(engine.liveMode) engine.syncPatternFromLive();
            stepTitle.setText("Steps · "+trackName(pad));
            invalidate();
            return true;
        }
    }
    // ---------- editor de trilha (landscape, estilo Ableton) ----------
    /** Botao Trilha na tela principal: abre de lado. Casas GRANDES numa
     *  janela com zoom/scroll (nao espreme o loop inteiro), loop brace
     *  arrastavel na regua de cima, copiar/colar com fonte congelada,
     *  agulha continua sincronizada ao audio. Voltar retorna pro retrato. */
    void openTrackEditor(){
        if(!engine.liveMode){
            engine.liveRecording=false;
            engine.prepareLiveFromPattern(liveBarsSel);
            liveBarsSel=engine.liveBars;
        }
        engine.normalizeLoopRange();
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        trackOverlay.setVisibility(View.VISIBLE);
        if(trackView!=null)trackView.clampWindow();
        scrollTrackToBar(trackSourceBar());
        refreshTrackUi();
        kickPlayheadLoop();
        setStatus("Trilha: "+engine.liveHitCount()+" notas em "+engine.liveBars
            +(engine.liveBars==1?" compasso repetindo":" compassos independentes")
            +" — ＋ Novo compasso copia ou começa do zero · arrasta a régua, "
            +"2 dedos ou knob 2 (KNOB BANK B) pra rolar pros lados");
    }
    void closeTrackEditor(){
        trackOverlay.setVisibility(View.GONE);
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        refreshLabels(); refreshLiveUi();
    }
    void refreshTrackUi(){
        ui.post(()->{
            if(trackTitle!=null)trackTitle.setText(
                trackMsg!=null&&!trackMsg.isEmpty()
                        &&System.currentTimeMillis()-trackMsgMs<4500
                    ?trackMsg
                    :"Trilha · "+engine.liveHitCount()+" notas · "
                        +(int)Math.round(engine.bpm)+" BPM · grade 1/"+gridRes);
            int tbars=effectiveBars(), tsrc=trackSourceBar();
            shownCopyBarTrack=tsrc; // fonte congelada = a do rotulo (v2.38)
            if(trackBarSelBtn!=null)trackBarSelBtn.setText(
                "Compasso "+(tsrc+1)+" de "+tbars+" · "+engine.barHitCount(tsrc)+" notas");
            if(trackCopyBtn!=null){
                trackCopyBtn.setText("⧉ Copiar compasso "+(tsrc+1));
                styleCopyBtn(trackCopyBtn,
                    engine.liveMode&&engine.barHitCount(tsrc)>0); }
            if(trackPasteBtn!=null){
                trackPasteBtn.setText(engine.hasClipboard()
                    ?"Colar no compasso "+(tsrc+1)+" (do "+(engine.clipFromBar+1)+")"
                    :"Colar (nada copiado)");
                styleCopyBtn(trackPasteBtn,engine.hasClipboard()); }
            if(trackDupBtn!=null){
                trackDupBtn.setText("Duplicar "+(tsrc+1)+" → "+(tsrc+2)
                    +(tsrc>=tbars-1?" (novo)":""));
                styleCopyBtn(trackDupBtn,engine.liveMode
                    &&engine.barHitCount(tsrc)>0&&tsrc+1<8); }
            if(trackHumanBtn!=null)trackHumanBtn.setText(
                "Humanizar P"+(selectedTrack+1));
            if(trackLoopBtn!=null){
                trackLoopBtn.setText(engine.loopIsFull()
                    ?"Loop inteiro"
                    :loopRangeLabel()+" · tocar = inteiro");
                styleDark(trackLoopBtn,engine.loopIsFull()?0:C_AMBER); }
            if(trackFollowBtn!=null){
                trackFollowBtn.setText("Seguir agulha: "+(trackFollow?"sim":"não"));
                styleLight(trackFollowBtn,trackFollow); }
            if(trackBarsBtn!=null)trackBarsBtn.setText("Compassos: "+tbars);
            if(trackResBtn!=null)trackResBtn.setText("Grade 1/"+gridRes);
            refreshKnobModePills();
            if(trackView!=null)trackView.invalidate();
        });
        refreshLabels();
    }
    View buildTrackOverlay(){
        LinearLayout ov=new LinearLayout(this); ov.setOrientation(LinearLayout.VERTICAL);
        ov.setBackgroundColor(C_BG); ov.setPadding(dp(8),dp(6),dp(8),dp(6));
        // --- fileira 1: transporte + titulo (rotulo inteiro, sem corte) ---
        LinearLayout bar=rowOf(ov,42);
        Button back=keyBtn(bar,"‹ Voltar",0.95f);
        back.setOnClickListener(v->closeTrackEditor());
        Button play=keyBtn(bar,"▶ Tocar",0.95f);
        play.setOnClickListener(v->{ engine.resumeAll(); engine.setPlaying(true);
            kickPlayheadLoop(); refreshTrackUi(); });
        Button stop=keyBtn(bar,"■ Parar",0.95f);
        stop.setOnClickListener(v->{ engine.stopTransport(); engine.stopAllLoops();
            overdubMode=false; refreshTrackUi(); });
        Button undo=keyBtn(bar,"↩ Desfazer",1.15f);
        undo.setOnClickListener(v->{ setStatus(engine.undoLiveLayer()
            ?"↩ Desfeito · "+engine.liveHitCount()+" notas":"Nada pra desfazer");
            refreshTrackUi(); });
        Button redo=keyBtn(bar,"↪ Refazer",1.15f);
        redo.setOnClickListener(v->{ setStatus(engine.redoLive()
            ?"↪ Refeito · "+engine.liveHitCount()+" notas":"Nada pra refazer");
            refreshTrackUi(); });
        trackTitle=new TextView(this); trackTitle.setTextColor(C_TEXT);
        trackTitle.setTypeface(null,Typeface.BOLD); trackTitle.setSingleLine(true);
        trackTitle.setEllipsize(null);
        trackTitle.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,
            android.util.TypedValue.COMPLEX_UNIT_SP);
        trackTitle.setGravity(Gravity.CENTER_VERTICAL);
        trackTitle.setPadding(dp(6),0,dp(2),0);
        trackTitle.setLayoutParams(new LinearLayout.LayoutParams(
            0,ViewGroup.LayoutParams.MATCH_PARENT,2.3f));
        bar.addView(trackTitle);
        Button rec=keyBtn(bar,"● Gravar",1f);
        rec.setOnClickListener(v->{ closeTrackEditor();
            liveOverlay.setVisibility(View.VISIBLE); refreshLiveUi(); });
        // --- fileira 2: zoom, loop, grade, seguir agulha, modo dos knobs ---
        LinearLayout bar2=rowOf(ov,42);
        Button zoomOut=keyBtn(bar2,"Afastar",0.95f);
        zoomOut.setOnClickListener(v->{ if(trackZoomLevel>0)trackZoomLevel--;
            if(trackView!=null)trackView.clampWindow();
            setStatus("Zoom da trilha "+(trackZoomLevel+1)+"/4 — casas menores, mais compassos na tela");
            refreshTrackUi(); });
        Button zoomIn=keyBtn(bar2,"Aproximar",1.05f);
        zoomIn.setOnClickListener(v->{ if(trackZoomLevel<3)trackZoomLevel++;
            if(trackView!=null)trackView.clampWindow();
            setStatus("Zoom da trilha "+(trackZoomLevel+1)+"/4 — casas maiores pra tocar preciso");
            refreshTrackUi(); });
        trackLoopBtn=keyBtn(bar2,"Loop inteiro",1.9f);
        trackLoopBtn.setOnClickListener(v->{
            if(engine.loopIsFull())
                setStatus("Loop inteiro tocando — arrasta as pontas da régua de cima pra repetir só um trecho");
            else setLoopRangeUi(0,engine.loopTotal32(),"loop inteiro de novo");
            refreshTrackUi(); });
        trackBarsBtn=keyBtn(bar2,"Compassos: 1",1.25f);
        trackBarsBtn.setOnClickListener(v->chooseBarsDialog());
        trackResBtn=keyBtn(bar2,"Grade 1/16",1.1f);
        trackResBtn.setOnClickListener(v->{
            int i=java.util.Arrays.binarySearch(RES_OPTS,gridRes);
            setGridRes(RES_OPTS[(i+1)%4]); });
        Button quant=keyBtn(bar2,"No tempo",1.05f);
        quant.setOnClickListener(v->{
            if(engine.liveHitCount()==0){ setStatus("Nada gravado pra corrigir"); return; }
            int div=engine.liveTcDiv==0?gridRes:engine.liveTcDiv;
            int[] r=engine.quantizeLive(div,1f,0,0,0,false,false);
            setStatus(r[0]>0?("⚡ "+r[0]+" de "+r[1]+" notas encaixadas na grade 1/"+div+" · ↩ Desfazer volta")
                            :"Já estava no tempo");
            refreshTrackUi(); });
        trackFollowBtn=keyBtn(bar2,"Seguir agulha: sim",1.45f);
        trackFollowBtn.setOnClickListener(v->{ trackFollow=!trackFollow;
            setStatus(trackFollow?"Janela segue a agulha tocando"
                                  :"Janela parada onde você deixar (arrasta a régua e os nomes)");
            refreshTrackUi(); });
        Button clear=keyBtn(bar2,"Limpar trilha",1.25f);
        clear.setOnClickListener(v->{
            int n=engine.liveHitCount();
            if(n==0){ setStatus("Trilha já está vazia"); return; }
            AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Limpar a trilha?")
                .setMessage("Apaga as "+n+" notas dos "+engine.liveBars+" compassos. Dá pra voltar com ↩ Desfazer.")
                .setPositiveButton("Limpar",(d,w)->{ engine.clearLiveUndoable(); refreshTrackUi(); })
                .setNegativeButton("Cancelar",null).create();
            showDarkDialog(dlg); });
        trackModePill=new TextView(this);
        trackModePill.setTypeface(null,Typeface.BOLD);
        trackModePill.setGravity(Gravity.CENTER); trackModePill.setSingleLine(true);
        trackModePill.setEllipsize(null);
        trackModePill.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,
            android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams tmp=new LinearLayout.LayoutParams(
            0,ViewGroup.LayoutParams.MATCH_PARENT,1.5f);
        tmp.setMargins(dp(2),dp(2),dp(2),dp(2)); trackModePill.setLayoutParams(tmp);
        bar2.addView(trackModePill);
        // --- fileira 3: copiar/colar/duplicar compasso (fonte congelada) ---
        LinearLayout copyRow=rowOf(ov,44);
        trackPrevBarBtn=keyBtn(copyRow,"◀",0.5f); trackPrevBarBtn.setTextSize(18);
        trackPrevBarBtn.setOnClickListener(v->selectTrackBar(-1));
        trackBarSelBtn=keyBtn(copyRow,"Compasso 1 de 4",1.55f);
        trackBarSelBtn.setTypeface(null,Typeface.BOLD);
        trackBarSelBtn.setOnClickListener(v->{
            liveGridBarSel=trackSourceBar();
            trackFollow=false;
            scrollTrackToBar(liveGridBarSel);
            setStatus("Compasso "+(liveGridBarSel+1)+" de "+effectiveBars()+" · "
                +engine.barHitCount(liveGridBarSel)+" notas — Copiar guarda ele, "
                +"Colar manda a cópia pra ele · segura pra repetir só ele");
            refreshTrackUi(); });
        trackBarSelBtn.setOnLongClickListener(v->{ toggleRepeatSelectedBar(); return true; });
        trackNextBarBtn=keyBtn(copyRow,"▶",0.5f); trackNextBarBtn.setTextSize(18);
        trackNextBarBtn.setOnClickListener(v->selectTrackBar(1));
        trackCopyBtn=keyBtn(copyRow,"⧉ Copiar compasso 1",1.8f);
        trackCopyBtn.setOnClickListener(v->copyBarToClipboardUi());
        styleCopyBtn(trackCopyBtn,false);
        trackPasteBtn=keyBtn(copyRow,"Colar (nada copiado)",1.9f);
        trackPasteBtn.setOnClickListener(v->pasteBarUi());
        styleCopyBtn(trackPasteBtn,false);
        trackDupBtn=keyBtn(copyRow,"Duplicar 1 → 2",1.7f);
        trackDupBtn.setOnClickListener(v->duplicateBarUi());
        styleCopyBtn(trackDupBtn,false);
        trackNewBarBtn=keyBtn(copyRow,"＋ Novo compasso",1.6f);
        trackNewBarBtn.setTypeface(null,Typeface.BOLD);
        trackNewBarBtn.setOnClickListener(v->addBarDialog());
        trackHumanBtn=keyBtn(copyRow,"Humanizar P1",1.45f);
        trackHumanBtn.setOnClickListener(v->humanizeUi(0.16f,"médio"));
        trackHumanBtn.setOnLongClickListener(v->{
            AlertDialog dlg=new AlertDialog.Builder(this)
                .setTitle("Humanizar P"+(selectedTrack+1)+" "+PAD_ROLES[selectedTrack])
                .setItems(new String[]{"Leve — variação pequena",
                        "Médio — variação sensata","Forte — variação grande"},
                    (d,w)->humanizeUi(w==0?0.08f:w==1?0.16f:0.28f,
                        w==0?"leve":w==1?"médio":"forte"))
                .setNegativeButton("Cancelar",null).create();
            showDarkDialog(dlg);
            return true; });
        trackView=new TrackView(this);
        trackView.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
        ov.addView(trackView);
        return ov;
    }
    /** Grade da trilha estilo Ableton (v2.38): janela com zoom/scroll e
     *  casas grandes (toque preciso), regua de cima com o loop inteiro e
     *  o brace arrastavel (inicio/fim do trecho que repete), regua de
     *  compassos.tempos da janela, agulha continua fracionaria do audio.
     *  Arrastar a regua rola pros lados; arrastar os nomes rola pras
     *  linhas; tocar no nome ouve o pad; toque na casa liga/apaga;
     *  arrastar nota move; arrastar no vazio pinta. */
    class TrackView extends View {
        final int[] CELL_W_DP={30,38,50,66};
        final int[] CELL_H_DP={24,32,40,50};
        int downBar=-1,downPad=-1,downStep=-1,curBar=-1,curPad=-1,curStep=-1;
        boolean downOnNote=false,dragging=false,painting=false;
        float downX,downY;
        int touchMode=0; // 1 casa, 2 brace inicio, 3 brace fim, 4 brace mover,
                         // 5 rolar X, 6 rolar Y/nome, 7 brace novo, 8 canto
        int downFirstCol=0,downFirstRow=0,braceAnchor=0,braceGrabOff=0,downLabelPad=-1;
        boolean scrolled=false;
        long lastBraceTapMs=0;
        TrackView(android.content.Context c){ super(c); }
        float labelW(){ return dp(108); }
        float braceH(){ return dp(38); }
        float rulerH(){ return dp(24); }
        float headH(){ return braceH()+rulerH(); }
        int totalCols(){ return effectiveBars()*gridRes; }
        int colsVisible(){
            if(getWidth()<=0)return gridRes;
            int n=(int)((getWidth()-labelW())/dp(CELL_W_DP[trackZoomLevel]));
            return Math.max(4,Math.min(totalCols(),n));
        }
        int rowsVisible(){
            if(getHeight()<=0)return 8;
            int n=(int)((getHeight()-headH())/dp(CELL_H_DP[trackZoomLevel]));
            return Math.max(3,Math.min(16,n));
        }
        float cellW(){ return (getWidth()-labelW())/(float)colsVisible(); }
        float cellH(){ return (getHeight()-headH())/(float)rowsVisible(); }
        void clampWindow(){
            trackFirstCol=clampInt(trackFirstCol,0,
                Math.max(0,totalCols()-colsVisible()));
            trackFirstRow=clampInt(trackFirstRow,0,16-rowsVisible());
        }
        float braceX(int abs32){
            return labelW()+(getWidth()-labelW())*abs32/(float)engine.loopTotal32();
        }
        int abs32AtBraceX(float x){
            float f=(x-labelW())/Math.max(1f,getWidth()-labelW());
            return Math.round(f*engine.loopTotal32());
        }
        int braceSnap(){
            int total=engine.loopTotal32();
            return Math.max(gridStride(),total>128?8:total>64?4:1);
        }
        int snapBrace(int abs32){
            int u=braceSnap();
            return clampInt(Math.round(abs32/(float)u)*u,0,engine.loopTotal32());
        }
        void fitText(Paint p,String txt,float maxW,float startDp){
            float sz=dp(startDp); p.setTextSize(sz);
            while(sz>dp(7.5f)&&p.measureText(txt)>maxW){ sz-=dp(0.5f); p.setTextSize(sz); }
        }
        protected void onDraw(Canvas cv){
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            float lw=labelW(), bh=braceH(), hh=headH(), cw=cellW(), ch=cellH();
            int cols=colsVisible(), rows=rowsVisible(), stride=gridStride();
            clampWindow();
            // seguir a agulha: virada de pagina quando ela sai da janela
            if(engine.playing&&trackFollow&&touchMode==0){
                int playCol=(int)(engine.playheadAbs32()/stride);
                if(playCol<trackFirstCol||playCol>=trackFirstCol+cols){
                    trackFirstCol=clampInt(playCol-1,0,
                        Math.max(0,totalCols()-cols));
                }
            }
            int firstCol=trackFirstCol, firstRow=trackFirstRow;
            p.setColor(C_PANEL);
            cv.drawRoundRect(new android.graphics.RectF(0,0,getWidth(),getHeight()),dp(6),dp(6),p);
            // ---------- regua de cima: loop inteiro + brace ----------
            int ls=engine.loopStartEff(), le=engine.loopEndEff(), lt=engine.loopTotal32();
            p.setColor(0xFF26282F);
            cv.drawRect(lw,dp(2),getWidth()-dp(2),bh-dp(2),p);
            // trecho do brace aceso
            p.setColor(0xFF2E4A5A);
            cv.drawRect(braceX(ls),dp(2),braceX(le),bh-dp(2),p);
            // numeros dos compassos + divisoes
            p.setTextAlign(Paint.Align.CENTER);
            for(int b=0;b<effectiveBars();b++){
                float x0=braceX(b*32), x1=braceX((b+1)*32);
                p.setColor(b*32>=ls&&(b+1)*32<=le?C_TEXT:C_MUTED);
                p.setFakeBoldText(true);
                fitText(p,String.valueOf(b+1),x1-x0-dp(4),12);
                cv.drawText(String.valueOf(b+1),(x0+x1)/2,bh*0.66f,p);
                p.setFakeBoldText(false);
                if(b>0){ p.setColor(0xFF4A4E5A); p.setStrokeWidth(1);
                    cv.drawLine(x0,dp(3),x0,bh-dp(3),p); }
            }
            // janela visivel (contorno branco fino, tipo overview)
            float vx0=braceX(firstCol*stride), vx1=braceX((firstCol+cols)*stride);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1.4f));
            p.setColor(0xFFB9BEC9);
            cv.drawRect(vx0,dp(2.5f),vx1,bh-dp(2.5f),p);
            p.setStyle(Paint.Style.FILL);
            // pontas do brace: alcas ambar grandes pra arrastar
            for(int side=0;side<2;side++){
                float hx=braceX(side==0?ls:le);
                float hw=dp(15);
                float x0=side==0?hx:hx-hw;
                p.setColor(C_AMBER);
                cv.drawRoundRect(new android.graphics.RectF(
                    x0,dp(1),x0+hw,bh-dp(1)),dp(3),dp(3),p);
                p.setColor(0xFF1B1C20); p.setStrokeWidth(dp(1.6f));
                for(int g=-1;g<=1;g++)
                    cv.drawLine(x0+hw/2+g*dp(3.4f),bh*0.32f,
                                x0+hw/2+g*dp(3.4f),bh*0.68f,p);
                p.setStrokeWidth(1);
            }
            // canto: o que e a regua + trecho atual
            p.setTextAlign(Paint.Align.LEFT); p.setColor(C_AMBER);
            p.setFakeBoldText(true);
            fitText(p,"LOOP ↕ arrasta",lw-dp(10),10.5f);
            cv.drawText("LOOP ↕ arrasta",dp(6),bh*0.44f,p);
            p.setFakeBoldText(false); p.setColor(C_TEXT);
            String rng=engine.loopIsFull()?"inteiro"
                :posLabel(ls/32,ls%32)+" → "+posLabel((le-1)/32,(le-1)%32);
            fitText(p,rng,lw-dp(10),10.5f);
            cv.drawText(rng,dp(6),bh*0.82f,p);
            // ---------- regua da janela: compasso.tempo ----------
            p.setTextAlign(Paint.Align.CENTER);
            for(int c=0;c<cols;c++){
                int col=firstCol+c, st32=col*stride;
                float x=lw+c*cw;
                boolean inLoop=st32>=ls&&st32<le;
                if(st32%8==0){
                    p.setColor(inLoop?C_TEXT:C_MUTED);
                    p.setFakeBoldText(true);
                    fitText(p,(st32/32+1)+"."+((st32%32)/8+1),cw*2.2f,11);
                    cv.drawText((st32/32+1)+"."+((st32%32)/8+1),
                        x+cw/2,bh+dp(14),p);
                    p.setFakeBoldText(false);
                } else if(gridRes>4&&cw>dp(30)){
                    int sub=gridRes==8?(st32%8)/4+1:gridRes==16?(st32%8)/2+1:(st32%8)+1;
                    p.setColor(0xFF6E7482); p.setTextSize(dp(9));
                    cv.drawText(String.valueOf(sub),x+cw/2,bh+dp(14),p);
                }
                p.setColor(st32%32==0?0xFF4A4E5A:st32%8==0?0xFF383C46:0xFF2A2D35);
                p.setStrokeWidth(st32%32==0?dp(1.6f):1);
                cv.drawLine(x,hh,x,getHeight(),p);
            }
            p.setStrokeWidth(1);
            // ---------- linhas dos pads ----------
            for(int r=0;r<rows;r++){
                int pad=firstRow+r;
                float y=hh+r*ch;
                boolean litRow=pad==litRowPad
                    &&System.currentTimeMillis()<litRowUntil;
                if(litRow){ p.setColor(C_PAD_LIT); p.setAlpha(110);
                    cv.drawRect(0,y,getWidth(),y+ch,p); p.setAlpha(255); }
                else if(pad==selectedTrack){ p.setColor(0xFF2E4A5A); p.setAlpha(120);
                    cv.drawRect(0,y,getWidth(),y+ch,p); p.setAlpha(255); }
                else if(pad%2==0){ p.setColor(0xFF23252C);
                    cv.drawRect(lw,y,getWidth(),y+ch,p); }
                // nome inteiro (fonte encolhe, nao corta)
                p.setTextAlign(Paint.Align.LEFT);
                p.setFakeBoldText(litRow||pad==selectedTrack);
                p.setColor(litRow?C_PAD_LIT:engine.padMute[pad]?0xFFC96A6A:C_TEXT);
                Engine.Sound snd=engine.bankA[pad];
                String nm="P"+(pad+1)+" "+(snd!=null?snd.name:PAD_ROLES[pad]);
                fitText(p,nm,lw-dp(12),11.5f);
                cv.drawText(nm,dp(6),y+ch*0.66f,p);
                p.setFakeBoldText(false);
                // casas da janela
                for(int c=0;c<cols;c++){
                    int col=firstCol+c, st32=col*stride;
                    int bar=st32/32, st=st32%32;
                    float x=lw+c*cw;
                    boolean inLoop=st32>=ls&&st32<le;
                    // fundo da casa (alvo do toque, bem visivel)
                    p.setColor(st%8==0?0xFF2C2F38:0xFF25272F);
                    if(!inLoop)p.setAlpha(110);
                    cv.drawRoundRect(new android.graphics.RectF(
                        x+dp(1.5f),y+dp(2),x+cw-dp(1.5f),y+ch-dp(2)),dp(4),dp(4),p);
                    p.setAlpha(255);
                    // nota na grade: bloco ambar grande
                    if(engine.livePattern[bar][pad][st]){
                        float vel=engine.liveVel[bar][pad][st];
                        p.setColor(litRow?C_PAD_LIT:C_AMBER);
                        p.setAlpha((int)((inLoop?150:80)+105*Math.min(1f,vel)));
                        cv.drawRoundRect(new android.graphics.RectF(
                            x+dp(2.5f),y+dp(3),x+cw-dp(2.5f),y+ch-dp(3)),dp(4),dp(4),p);
                        p.setAlpha(255);
                    }
                    // nota fora da grade dentro da coluna: bolinha na posicao
                    if(stride>1)for(int k=1;k<stride;k++){
                        if(!engine.livePattern[bar][pad][st+k])continue;
                        p.setColor(C_AMBER);
                        cv.drawCircle(x+cw*k/(float)stride,y+ch/2,dp(3),p);
                    }
                }
                p.setColor(0xFF2A2D35);
                cv.drawLine(lw,y+ch,getWidth(),y+ch,p);
            }
            // fronteiras do brace na grade
            p.setColor(C_AMBER); p.setStrokeWidth(dp(2));
            for(int edge:new int[]{ls,le}){
                float ex=lw+((edge/(float)stride)-firstCol)*cw;
                if(ex>=lw&&ex<=getWidth())cv.drawLine(ex,hh,ex,getHeight(),p);
            }
            p.setStrokeWidth(1);
            // casa tocada / nota arrastada (fantasma)
            if(touchMode==1&&curBar>=0&&curPad>=firstRow&&curPad<firstRow+rows){
                int col=(curBar*32+curStep)/stride;
                if(col>=firstCol&&col<firstCol+cols){
                    float x=lw+(col-firstCol)*cw, y=hh+(curPad-firstRow)*ch;
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2.2f));
                    p.setColor(dragging&&downOnNote?C_ACCENT:0xFFFFFFFF);
                    cv.drawRoundRect(new android.graphics.RectF(
                        x+dp(1),y+dp(1.5f),x+cw-dp(1),y+ch-dp(1.5f)),dp(4),dp(4),p);
                    p.setStyle(Paint.Style.FILL); p.setStrokeWidth(1);
                }
            }
            // ---------- agulha continua ----------
            if(engine.playing||engine.pausedAll){
                double abs=engine.playheadAbs32();
                float px=lw+(float)((abs/stride)-firstCol)*cw;
                if(px>=lw&&px<=getWidth()){
                    p.setColor(C_RED); p.setStrokeWidth(dp(2.4f));
                    cv.drawLine(px,bh,px,getHeight(),p);
                    p.setStyle(Paint.Style.FILL);
                    android.graphics.Path tri=new android.graphics.Path();
                    tri.moveTo(px-dp(6),bh); tri.lineTo(px+dp(6),bh);
                    tri.lineTo(px,bh+dp(9)); tri.close();
                    cv.drawPath(tri,p);
                    p.setStrokeWidth(1);
                }
                // marquinha da agulha na regua do loop inteiro
                float bx=braceX((int)Math.round(abs));
                p.setColor(C_RED); p.setStrokeWidth(dp(2));
                cv.drawLine(bx,dp(1),bx,bh-dp(1),p); p.setStrokeWidth(1);
            }
            // barras de rolagem discretas (onde a janela esta)
            if(totalCols()>cols){
                float tw=(getWidth()-lw)*cols/(float)totalCols();
                float tx=lw+(getWidth()-lw-tw)*firstCol
                    /(float)Math.max(1,totalCols()-cols);
                p.setColor(0xFF4A4E5A);
                cv.drawRoundRect(new android.graphics.RectF(
                    tx,getHeight()-dp(4),tx+tw,getHeight()-dp(1.5f)),dp(2),dp(2),p);
            }
            if(rows<16){
                float th=(getHeight()-hh)*rows/16f;
                float ty=hh+(getHeight()-hh-th)*firstRow/(float)(16-rows);
                p.setColor(0xFF4A4E5A);
                cv.drawRoundRect(new android.graphics.RectF(
                    getWidth()-dp(4),ty,getWidth()-dp(1.5f),ty+th),dp(2),dp(2),p);
            }
        }
        int[] cellAt(float x,float y){
            if(x<labelW()||y<headH())return null;
            int c=(int)((x-labelW())/cellW());
            int r=(int)((y-headH())/cellH());
            if(r<0||r>=rowsVisible()||c<0||c>=colsVisible())return null;
            int col=trackFirstCol+c, pad=trackFirstRow+r;
            if(col>=totalCols()||pad>15)return null;
            int st32=col*gridStride();
            return new int[]{st32/32,pad,st32%32};
        }
        void applyBrace(int start32,int end32){
            int minLen=8; // pelo menos 1 tempo
            start32=clampInt(start32,0,engine.loopTotal32()-minLen);
            end32=clampInt(end32,start32+minLen,engine.loopTotal32());
            if(start32!=engine.loopStartEff()||end32!=engine.loopEndEff()){
                engine.setLoopRange(start32,end32);
                refreshTrackUi();
            }
            invalidate();
        }
        public boolean onTouchEvent(MotionEvent e){
            float x=e.getX(),y=e.getY();
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
            if(e.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN
                    &&e.getPointerCount()>=2){
                // segundo dedo: vira rolagem (nao pinta nem move nota)
                touchMode=9; dragging=false; painting=false;
                downX=e.getX(0); downY=e.getY(0);
                downFirstCol=trackFirstCol; downFirstRow=trackFirstRow;
                trackFollow=false;
                return true;
            }
            switch(e.getAction()){
                case MotionEvent.ACTION_DOWN: {
                    downX=x; downY=y; dragging=false; painting=false; scrolled=false;
                    downFirstCol=trackFirstCol; downFirstRow=trackFirstRow;
                    if(y<braceH()&&x>=labelW()){
                        long now=System.currentTimeMillis();
                        if(now-lastBraceTapMs<350){ // 2 toques: loop inteiro
                            lastBraceTapMs=0; touchMode=0;
                            setLoopRangeUi(0,engine.loopTotal32(),"2 toques na régua");
                            return true;
                        }
                        lastBraceTapMs=now;
                        int abs=snapBrace(abs32AtBraceX(x));
                        float sx=braceX(engine.loopStartEff());
                        float ex=braceX(engine.loopEndEff());
                        if(Math.abs(x-sx)<=dp(28))touchMode=2;
                        else if(Math.abs(x-ex)<=dp(28))touchMode=3;
                        else if(abs>engine.loopStartEff()&&abs<engine.loopEndEff()){
                            touchMode=4; braceGrabOff=abs-engine.loopStartEff();
                        } else { touchMode=7; braceAnchor=abs; }
                        return true;
                    }
                    if(y<braceH()){ touchMode=8; return true; } // canto
                    if(y<headH()&&x>=labelW()){ touchMode=5; return true; }
                    if(x<labelW()&&y>=headH()){
                        int r=(int)((y-headH())/cellH());
                        downLabelPad=(r>=0&&r<rowsVisible())?trackFirstRow+r:-1;
                        touchMode=6; return true;
                    }
                    int[] c=cellAt(x,y);
                    if(c==null){ touchMode=0; downBar=-1; return true; }
                    touchMode=1;
                    downBar=c[0]; downPad=c[1]; downStep=c[2];
                    curBar=c[0]; curPad=c[1]; curStep=c[2];
                    downOnNote=engine.livePattern[downBar][downPad][downStep];
                    selectedTrack=downPad; lightRow(downPad);
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if(touchMode==2){ // ponta do inicio
                        applyBrace(snapBrace(abs32AtBraceX(x)),engine.loopEndEff());
                    } else if(touchMode==3){ // ponta do fim
                        applyBrace(engine.loopStartEff(),snapBrace(abs32AtBraceX(x)));
                    } else if(touchMode==4){ // mover o trecho inteiro
                        int len=engine.loopEndEff()-engine.loopStartEff();
                        int st=snapBrace(abs32AtBraceX(x)-braceGrabOff);
                        st=clampInt(st,0,engine.loopTotal32()-len);
                        applyBrace(st,st+len);
                    } else if(touchMode==7){ // desenhar trecho novo
                        int abs=snapBrace(abs32AtBraceX(x));
                        applyBrace(Math.min(braceAnchor,abs),
                                   Math.max(braceAnchor,abs));
                    } else if(touchMode==9){ // 2 dedos: rola pros lados/linhas de qualquer lugar
                        trackFollow=false;
                        trackFirstCol=downFirstCol-Math.round((x-downX)/cellW());
                        trackFirstRow=downFirstRow-Math.round((y-downY)/cellH());
                        clampWindow(); invalidate();
                    } else if(touchMode==5){ // rolar pros lados (regua)
                        if(Math.abs(x-downX)>dp(6))trackFollow=false;
                        trackFirstCol=downFirstCol-Math.round((x-downX)/cellW());
                        clampWindow(); invalidate();
                    } else if(touchMode==6){ // rolar linhas (nomes)
                        if(Math.abs(y-downY)>dp(8))scrolled=true;
                        if(scrolled){
                            trackFirstRow=downFirstRow-Math.round((y-downY)/cellH());
                            clampWindow(); invalidate();
                        }
                    } else if(touchMode==1&&downBar>=0){
                        // borda da janela: rola junto pra arrastar pra fora
                        if(x>getWidth()-dp(26))trackFirstCol++;
                        else if(x<labelW()+dp(26))trackFirstCol--;
                        if(y>getHeight()-dp(26))trackFirstRow++;
                        else if(y<headH()+dp(26))trackFirstRow--;
                        clampWindow();
                        int[] c=cellAt(Math.max(labelW()+1,Math.min(getWidth()-1,x)),
                                       Math.max(headH()+1,Math.min(getHeight()-1,y)));
                        if(c==null){ invalidate(); return true; }
                        curBar=c[0]; curPad=c[1]; curStep=c[2];
                        boolean moved=Math.abs(x-downX)>cellW()*0.55f
                            ||Math.abs(y-downY)>cellH()*0.55f;
                        if(downOnNote){
                            if(moved)dragging=true;
                        } else if(moved){
                            if(!painting){ painting=true; engine.pushLiveUndo();
                                engine.addLiveHit(downBar,downPad,downStep); }
                            if(engine.addLiveHit(curBar,curPad,curStep))
                                engine.audition(curPad);
                            refreshTrackUi();
                        }
                        invalidate();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    int mode=touchMode; touchMode=0;
                    if(mode>=2&&mode<=4||mode==7){
                        setStatus(loopRangeLabel()+(engine.loopIsFull()
                            ?" — toca tudo":" — repete só esse trecho")
                            +" · 2 toques na régua volta pro inteiro");
                        refreshTrackUi(); return true;
                    }
                    if(mode==8){ // canto da regua: loop inteiro
                        if(!engine.loopIsFull())
                            setLoopRangeUi(0,engine.loopTotal32(),"toque no canto LOOP");
                        else setStatus("Loop inteiro — arrasta as pontas âmbar da régua pra repetir só um trecho");
                        refreshTrackUi(); return true;
                    }
                    if(mode==6){
                        if(!scrolled&&downLabelPad>=0&&downLabelPad<16){
                            selectedTrack=downLabelPad; lightRow(downLabelPad);
                            engine.audition(downLabelPad);
                            setStatus("P"+(downLabelPad+1)+" "
                                +PAD_ROLES[downLabelPad]+" selecionado");
                        }
                        refreshTrackUi(); return true;
                    }
                    if(mode==9||mode==5||mode==6){ refreshTrackUi(); invalidate(); return true; }
                    if(mode!=1||downBar<0){ invalidate(); return true; }
                    int[] c=cellAt(x,y);
                    if(painting){
                        setStatus("Notas pintadas · "+engine.liveHitCount()
                            +" na trilha · ↩ Desfazer volta");
                    } else if(dragging&&downOnNote&&c!=null
                            &&!(c[0]==downBar&&c[1]==downPad&&c[2]==downStep)){
                        if(engine.moveLiveHit(downBar,downPad,downStep,c[0],c[1],c[2])){
                            engine.audition(c[1]);
                            setStatus("Nota movida: P"+(downPad+1)+" "
                                +posLabel(downBar,downStep)+" → P"+(c[1]+1)+" "
                                +posLabel(c[0],c[2])+" · ↩ Desfazer volta");
                        }
                    } else {
                        int r=engine.toggleLiveCell(downBar,downPad,downStep);
                        if(r==1){ engine.audition(downPad);
                            setStatus("Nota ligada: P"+(downPad+1)+" em "
                                +posLabel(downBar,downStep)+" · "
                                +engine.liveHitCount()+" notas"); }
                        else if(r==0)setStatus("Nota apagada: P"+(downPad+1)+" em "
                            +posLabel(downBar,downStep)+" · restam "
                            +engine.liveHitCount()+" · ↩ Desfazer volta");
                    }
                    downBar=-1; dragging=false; painting=false;
                    refreshTrackUi();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    touchMode=0; downBar=-1; dragging=false; painting=false;
                    invalidate(); return true;
            }
            return true;
        }
    }
    public void onBackPressed(){
        if(sampler!=null&&sampler.visible()){ sampler.close(); return; }
        if(eqOverlay!=null&&eqOverlay.getVisibility()==View.VISIBLE){ eqOverlay.setVisibility(View.GONE); refreshLabels(); return; }
        if(trackOverlay!=null&&trackOverlay.getVisibility()==View.VISIBLE){ closeTrackEditor(); return; }
        if(liveOverlay!=null&&liveOverlay.getVisibility()==View.VISIBLE){ liveOverlay.setVisibility(View.GONE); refreshLabels(); return; }
        if(stepOverlay!=null&&stepOverlay.getVisibility()==View.VISIBLE){ showSteps(false); return; }
        if(kitOverlay!=null&&kitOverlay.getVisibility()==View.VISIBLE){ kitOverlay.setVisibility(View.GONE); refreshLabels(); return; }
        if(monitorOverlay!=null&&monitorOverlay.getVisibility()==View.VISIBLE){ monitorOn=false; monitorOverlay.setVisibility(View.GONE); return; }
        super.onBackPressed();
    }

    // ---------- MidiIn.Listener ----------
    public void onPad(int pad,float vel,boolean on,float ageMs){
        if(on) ui.post(()->padHit(pad,Math.max(0.15f,vel),ageMs));
        else { engine.pressure=0f; }
    }
    float eqBandAcc=0, eqTypeAcc=0, eqOnAcc=0; Runnable eqSavePending=null;
    /** Tela de EQ aberta: knobs fisicos mexem na BANDA SELECIONADA.
     *  1 frequencia, 2 ganho (corte/notch: Q), 3 Q, 4 escolhe banda,
     *  5 formato, 6 liga/desliga, 7 volume do pad, 8 master.
     *  Vale nas duas paginas de knob (A/B nao troca o FX aqui). */
    void eqKnob(int knob,float delta){
        int b=eqBank, pd=eqPad, i=eqBand;
        String what;
        switch(knob){
            case 0:
                engine.eqFreq[b][pd][i]=clamp(
                    engine.eqFreq[b][pd][i]*(float)Math.exp(delta*4.6),20f,20000f);
                what="frequência"; break;
            case 1: {
                int t=engine.eqType[b][pd][i];
                if(t==Engine.EQ_BELL||t==Engine.EQ_LOWSHELF||t==Engine.EQ_HIGHSHELF){
                    engine.eqGainDb[b][pd][i]=clamp(engine.eqGainDb[b][pd][i]+delta*24f,-15f,15f);
                    what="ganho";
                }else{
                    engine.eqQ[b][pd][i]=clamp(
                        engine.eqQ[b][pd][i]*(float)Math.exp(delta*3.0),0.1f,18f);
                    what="Q (corte/notch não tem ganho)";
                }
                break; }
            case 2:
                engine.eqQ[b][pd][i]=clamp(
                    engine.eqQ[b][pd][i]*(float)Math.exp(delta*3.0),0.1f,18f);
                what="Q"; break;
            case 3:
                eqBandAcc+=delta;
                while(eqBandAcc>0.04f){ eqBandAcc-=0.04f; eqBand=(eqBand+1)%8; }
                while(eqBandAcc<-0.04f){ eqBandAcc+=0.04f; eqBand=(eqBand+7)%8; }
                what="banda"; break;
            case 4:
                eqTypeAcc+=delta;
                while(eqTypeAcc>0.08f){ eqTypeAcc-=0.08f;
                    engine.eqType[b][pd][eqBand]=(engine.eqType[b][pd][eqBand]+1)%6; }
                while(eqTypeAcc<-0.08f){ eqTypeAcc+=0.08f;
                    engine.eqType[b][pd][eqBand]=(engine.eqType[b][pd][eqBand]+5)%6; }
                what="formato"; break;
            case 5:
                eqOnAcc+=delta;
                if(Math.abs(eqOnAcc)>0.08f){ eqOnAcc=0;
                    engine.eqOn[b][pd][eqBand]=!engine.eqOn[b][pd][eqBand]; }
                what="liga/desliga"; break;
            case KNOB_VOLUME:
                setParamValue(KNOB_VOLUME,paramValue(KNOB_VOLUME)+delta);
                what="volume do pad"; break;
            default: // knob 8 = master nesta tela
                engine.masterVol=clamp01(engine.masterVol+delta);
                what="master"; break;
        }
        engine.recomputeEq(b,pd);
        if(eqSavePending!=null) ui.removeCallbacks(eqSavePending);
        eqSavePending=()->{ saveEq(eqBank,eqPad); saveVolumes(); };
        ui.postDelayed(eqSavePending,700);
        refreshEqUi(); refreshParamLabels();
        showKnobHud("Knob "+(knob+1)+" · "+what+" · "+eqBandText());
        long now=System.currentTimeMillis();
        if(now-lastKnobStatusMs>120){ lastKnobStatusMs=now;
            setStatus("Knob "+(knob+1)+" "+what+" · "+eqBandText()); }
    }
    public void onKnobDelta(int knob,float delta,boolean bank2,String mode){
        // v2.36: a pagina de CC que chegou decide — primeiro giro depois
        // de apertar KNOB BANK ja cai no modo certo, em qualquer tela.
        if(bank2!=knobBank2) ui.post(()->setKnobMode(bank2));
        if(bank2){ trackKnob(knob,delta); return; }        // B = trilha
        if(eqOverlay!=null&&eqOverlay.getVisibility()==View.VISIBLE){
            eqKnob(knob,delta); return; }                   // A no EQ = EQ
        // A = FX do pad selecionado (knob 7 = volume dele)
        setParamValue(knob,paramValue(knob)+delta);
        flashKnob(knob);
        ui.post(()->{ if(knobs[knob]!=null)knobs[knob].invalidate();
            if(paramValues[knob]!=null)paramValues[knob].setText(paramDisplay(knob)); });
        showKnobHud("Knob "+(knob+1)+" · "+FX_NAMES[knob]+" · "+paramDisplay(knob)
            +" ("+selPadTag()+")");
        if(sampler!=null&&sampler.visible()) sampler.refresh();
        long now=System.currentTimeMillis();
        if(now-lastKnobStatusMs>120){ lastKnobStatusMs=now;
            setStatus(paramStatus(knob)); }
    }
    static float clamp01(float v){ return Math.max(0,Math.min(1,v)); }
    public void onAftertouch(int pad,float value){
        if(engine.pressureMode==2) return;
        engine.pressure=value; lastPressureMs=System.currentTimeMillis();
    }
    public void onMonitor(String line){
        if(!monitorOn) { synchronized(monitorLines){ monitorLines.addLast(line);
            while(monitorLines.size()>24)monitorLines.removeFirst(); } return; }
        ui.post(()->{ synchronized(monitorLines){ monitorLines.addLast(line);
            while(monitorLines.size()>24)monitorLines.removeFirst();
            StringBuilder sb=new StringBuilder();
            for(String l:monitorLines)sb.append(l).append("\n");
            if(monitor!=null)monitor.setText(sb.toString()); } });
    }
    public void onConnInfo(String info){
        ui.post(()->{ if(connLabel!=null)connLabel.setText(info
            +" · áudio ~"+String.format(Locale.US,"%.0f",engine.audioLatencyMs())+"ms"); });
    }
    public void onPreset(String preset){
        ui.post(()->{ if(presetLabel!=null)presetLabel.setText("Preset: "+preset);
            setStatus(preset.equals("NiFox")?"Preset NiFox ativo: EQ/start/length/mixer/FX nos knobs"
                :preset.equals("DAW")?"Preset DAW ativo: knobs relativos CW canais 1-8":"Preset Padrão ativo"); });
    }
    public void onParamAbsolute(String id,float v){
        switch(id){
            case "stutter": setParamValue(3,v); break;
            case "cutter": break; // Gate saiu: knob 7 e VOLUME
            case "crush": setParamValue(5,v); break;
            case "talkbox": setParamValue(7,v); break;
            case "filter": setParamValue(0,v); break;
            case "ring": engine.ringAmt=v; break;
            case "comb": engine.combAmt=v; break;
        }
        int hk=id.equals("filter")?0:id.equals("stutter")?3:id.equals("crush")?5
            :id.equals("talkbox")?7:-1;
        if(hk>=0){ flashKnob(hk); setStatus(paramStatus(hk)); }
        else setStatus("NiFox pad FX "+id+" "+(int)(v*100)+"%");
        ui.post(()->{ for(int i=0;i<9;i++){ if(knobs[i]!=null)knobs[i].invalidate();
            if(paramValues[i]!=null)paramValues[i].setText(paramDisplay(i)); } });
    }
    public void onParam(String id,float d){
        switch(id){
            case "eqLowGain": engine.eqLowGain=clamp(engine.eqLowGain+d*2,0,2); break;
            case "eqHighGain": engine.eqHighGain=clamp(engine.eqHighGain+d*2,0,2); break;
            case "eqLowFreq": engine.eqLowFreq=clamp(engine.eqLowFreq+d*0.5f,0.005f,0.6f); break;
            case "eqHighFreq": engine.eqHighFreq=clamp(engine.eqHighFreq+d*0.5f,0.02f,0.9f); break;
            case "sampleStart": engine.sampleStart=clamp(engine.sampleStart+d,0,0.9f); break;
            case "sampleLength": engine.sampleLength=clamp(engine.sampleLength+d,0.05f,1f); break;
            case "vol": engine.masterVol=clamp01(engine.masterVol+d); saveVolumes(); break;
            case "pitch": setParamValue(4,paramValue(4)+d); break;
            case "stutter": setParamValue(3,paramValue(3)+d); break;
            case "cutter": break; // Gate saiu
            case "crush": setParamValue(5,paramValue(5)+d); break;
            case "talkbox": setParamValue(7,paramValue(7)+d); break;
            case "filter": setParamValue(0,paramValue(0)+d); break;
            case "ring": engine.ringAmt=clamp01(engine.ringAmt+d); break;
            case "comb": engine.combAmt=clamp01(engine.combAmt+d); break;
            default:
                if(id.startsWith("mixerVol")){
                    // NiFox mixer por fileira escala o volume dos 4 pads dela
                    // no Banco A (visivel pad a pad no slider, sem mute oculto)
                    int r=id.charAt(8)-'0';
                    for(int i=0;i<4;i++){
                        int pp=r*4+i;
                        engine.padVol[0][pp]=clamp(engine.padVol[0][pp]+d*1.5f,0f,PAD_VOL_MAX);
                    }
                    saveVolumes(); refreshSelPadLabel();
                }
        }
        int hk=id.equals("filter")?0:id.equals("pitch")?4:id.equals("stutter")?3
            :id.equals("crush")?5:id.equals("talkbox")?7:id.equals("vol")?PARAM_MASTER:-1;
        if(hk>=0) flashKnob(hk);
        long now=System.currentTimeMillis();
        if(now-lastKnobStatusMs>120){ lastKnobStatusMs=now;
            setStatus(hk>=0?paramStatus(hk):"NiFox "+id); }
        ui.post(()->{ for(int i=0;i<9;i++){ if(knobs[i]!=null)knobs[i].invalidate();
            if(paramValues[i]!=null)paramValues[i].setText(paramDisplay(i)); } });
    }
    static float clamp(float v,float lo,float hi){ return Math.max(lo,Math.min(hi,v)); }
    public void onNiFoxButton(String id,int value){
        ui.post(()->{
            switch(id){
                case "mute": engine.muted=value>0; // momentary (.spc type 2)
                    setStatus(engine.muted?"MUTE (segurando)":"Mute off"); break;
                case "solo": { int r=lastPad/4; // momentary
                    engine.soloRow=value>0?r:-1;
                    setStatus(value>0?"Solo fileira "+(r+1)+" (segurando)":"Solo off"); break; }
                case "play": rightButton(5); break; // toggle (.spc type 1): each press flips
                case "fxHold": fxHold=value>0; // momentary, no pad selecionado
                    if(fxHold){ fxHoldPrevChop=paramValue(3);
                        setParamValue(3,Math.max(fxHoldPrevChop,0.6f)); }
                    else setParamValue(3,fxHoldPrevChop);
                    setStatus(fxHold?"FX Hold: chop do "+selPadTag()+" segurado"
                                     :"FX Hold off (chop do pad restaurado)"); break;
                case "rec": rightButton(7); break; // toggle
                default:
                    if(id.startsWith("mixerSolo")){
                        int r=id.charAt(9)-'0';
                        engine.soloRow=engine.soloRow==r?-1:r;
                        setStatus(engine.soloRow>=0?"Solo fileira "+(r+1):"Solo off");
                    } else if(id.startsWith("mixerMute")){
                        int r=id.charAt(9)-'0';
                        engine.rowMute[r]=!engine.rowMute[r];
                        setStatus("Fileira "+(r+1)+(engine.rowMute[r]?" mutada":" liberada"));
                    } else if(id.startsWith("seq")){
                        int n=id.charAt(3)-'0';
                        Synth.groove(engine.pattern,n%4);
                        if(!engine.playing)engine.setPlaying(true);
                        setStatus("Sequência "+n+" (groove "+(n%4)+")");
                    }
            }
        });
    }
    public void onButton(int btn){
        ui.post(()->{
            switch(btn){
                // setas do SMC: na principal mudam o kit; na tela Gravar
                // mudam o compasso (com SHIFT da tela ligado, copiam)
                case 0: if(liveOverlay!=null&&liveOverlay.getVisibility()==View.VISIBLE) arrowAction(-1);
                        else cycleKit(-1); break;
                case 1: if(liveOverlay!=null&&liveOverlay.getVisibility()==View.VISIBLE) arrowAction(1);
                        else cycleKit(1); break;
                case 2: rightButton(5); break;
                case 3: rightButton(6); break;
                case 4: rightButton(7); break;
            }
        });
    }
    public void onStatus(String s){ setStatus(s); }
    byte[] pendingSpc; int pendingSpcPreset;
    void backupDialog(){
        if(midi==null||!midi.sincoReady()){ setStatus("Backup SMC: pluga o SMC no USB primeiro"); return; }
        String[] opts=new String[8];
        for(int i=0;i<8;i++)opts[i]="Preset "+(i+1)+(i==0?" (Performance)":i==1?" (DAW)":"");
        new AlertDialog.Builder(this).setTitle("Backup de preset do SMC (leitura)")
            .setItems(opts,(d,w)->{ pendingSpcPreset=w+1;
                setStatus("Lendo preset "+(w+1)+" do SMC via USB…");
                if(midi!=null)midi.backupPreset(w+1); }).show();
    }
    public void onSincoReply(int cmd,byte[] payload){
        if(cmd==0x11){
            String v=new String(payload,java.nio.charset.StandardCharsets.US_ASCII).trim();
            setStatus("SMC conectado: "+v);
            ui.post(()->{ if(connLabel!=null)connLabel.setText("USB SINCO · "+v); });
        } else if(cmd==0x23){
            // payload may carry header (type/addr/len) before the 3539 preset bytes
            byte[] spc=payload;
            if(payload.length>Sinco.PRESET_SIZE){
                spc=new byte[Sinco.PRESET_SIZE];
                System.arraycopy(payload,payload.length-Sinco.PRESET_SIZE,spc,0,Sinco.PRESET_SIZE);
            }
            if(spc.length<Sinco.PRESET_SIZE){ setStatus("Backup incompleto: "+spc.length+" bytes"); return; }
            pendingSpc=spc;
            final int spcLen=spc.length;
            ui.post(()->{
                setStatus("Preset "+pendingSpcPreset+" lido ("+spcLen+"B), escolhe onde salvar");
                Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.setType("application/octet-stream");
                i.putExtra(Intent.EXTRA_TITLE,"smc-preset"+pendingSpcPreset+".spc");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(i,44);
            });
        }
    }

    // ---------- custom views ----------
    /** Knob de tela estilo hardware: dial escuro, arco de valor azul-claro,
     *  linha indicadora e LED em cima (ambar quando o knob fisico gira).
     *  Arrastar pra cima/baixo gira; 2 toques volta ao padrao. O knob do
     *  SMC mexe no mesmo parametro e destaca esta celula (flashKnob). */
    class ParamSliderView extends View {
        final int idx;
        ParamSliderView(android.content.Context c,int idx){ super(c); this.idx=idx; }
        protected void onDraw(Canvas cv){
            float cx=getWidth()/2f, cy=getHeight()/2f;
            float r=Math.min(getWidth(),getHeight())/2f-dp(4);
            float v=paramValue(idx);
            boolean active=idx==activeKnob
                &&System.currentTimeMillis()<activeKnobUntil;
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            // arco de fundo + arco de valor (-225..45 graus = 270 de giro)
            android.graphics.RectF arc=new android.graphics.RectF(cx-r,cy-r,cx+r,cy+r);
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(dp(3)); p.setColor(0xFF3A3B44);
            cv.drawArc(arc,135,270,false,p);
            p.setColor(active?C_AMBER:(idx==KNOB_VOLUME||idx==PARAM_MASTER)?C_GREEN:C_ACCENT);
            if(v>0.003f) cv.drawArc(arc,135,270*v,false,p);
            // marca de referencia: centro (filtro/pitch), 100% (volume do pad)
            float tick=idx==0||idx==4?0.5f:idx==KNOB_VOLUME?1f/PAD_VOL_MAX:-1f;
            if(tick>=0){
                double a=Math.toRadians(135+270*tick);
                p.setStrokeWidth(dp(1.6f)); p.setColor(0xFF9BA0AB);
                cv.drawLine(cx+(float)Math.cos(a)*(r-dp(3)),cy+(float)Math.sin(a)*(r-dp(3)),
                            cx+(float)Math.cos(a)*(r+dp(1)),cy+(float)Math.sin(a)*(r+dp(1)),p);
            }
            // corpo do dial
            p.setStyle(Paint.Style.FILL); p.setColor(0xFF17181C);
            cv.drawCircle(cx,cy,r-dp(4),p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1); p.setColor(0xFF4A4D59);
            cv.drawCircle(cx,cy,r-dp(4),p);
            // linha indicadora
            double a=Math.toRadians(135+270*v);
            p.setStrokeWidth(dp(2.4f)); p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(active?C_AMBER:0xFFE8E9EC);
            cv.drawLine(cx+(float)Math.cos(a)*dp(3),cy+(float)Math.sin(a)*dp(3),
                        cx+(float)Math.cos(a)*(r-dp(6)),cy+(float)Math.sin(a)*(r-dp(6)),p);
            p.setStyle(Paint.Style.FILL);
            // LED em cima do dial
            p.setColor(active?C_AMBER:0xFF3A3E48);
            cv.drawCircle(cx,cy-r-dp(0.5f),dp(active?2.6f:1.8f),p);
        }
        float downY, downVal; long lastTapMs=0;
        public boolean onTouchEvent(MotionEvent e){
            switch(e.getAction()){
                case MotionEvent.ACTION_DOWN: {
                    long now=System.currentTimeMillis();
                    if(now-lastTapMs<350){ // 2 toques: padrao
                        float def=idx==0||idx==4?0.5f:idx==KNOB_VOLUME?1f/PAD_VOL_MAX
                            :idx==PARAM_MASTER?0.9f:0f;
                        setParamValue(idx,def); lastTapMs=0;
                    }else lastTapMs=now;
                    downY=e.getY(); downVal=paramValue(idx);
                    flashKnob(idx); invalidate();
                    if(paramValues[idx]!=null)paramValues[idx].setText(paramDisplay(idx));
                    setStatus(paramStatus(idx)+" · arrasta ↕ pra girar"
                        +(knobBank2?" · dial da tela é FX; knob físico está na TRILHA":""));
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    float v=downVal+(downY-e.getY())/dp(130);
                    setParamValue(idx,v);
                    flashKnob(idx); invalidate();
                    if(paramValues[idx]!=null)paramValues[idx].setText(paramDisplay(idx));
                    setStatus(paramStatus(idx));
                    return true;
                }
            }
            return true;
        }
    }
    /** Pad estilo drum rack de DAW: celula escura, numero no canto, nome do
     *  som, funcao embaixo e LED de estado (loop ligado / hit). */
    class PadView extends View {
        final int pad; long flashUntil; boolean armed;
        PadView(android.content.Context c,int pad){ super(c); this.pad=pad; }
        void flash(boolean armed){ this.armed=armed;
            flashUntil=System.currentTimeMillis()+(armed?450:300); invalidate();
            ui.postDelayed(this::invalidate, armed?470:320); }
        protected void onDraw(Canvas cv){
            boolean lit=System.currentTimeMillis()<flashUntil;
            boolean loopOn=engine.currentBank==1&&engine.isLoopOn(pad);
            boolean selected=pad==lastPad;
            Engine.Sound snd=engine.currentSounds()[pad];
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            android.graphics.RectF rect=new android.graphics.RectF(1,1,getWidth()-1,getHeight()-1);
            // Referencia visual: pad ATIVO aceso azul-claro (hit = branco-
            // azul forte, loop ligado = azul medio), repouso escuro uniforme
            // com leve tinta azul quando tem som, vazio quase apagado.
            p.setColor(lit?C_PAD_LIT:loopOn?C_PAD_ON
                :snd==null?0xFF1E1F24:selected?0xFF31363F:0xFF282B33);
            cv.drawRoundRect(rect,dp(7),dp(7),p);
            if(lit||loopOn){ // brilho interno suave, como LED sob silicone
                p.setColor(0x55FFFFFF);
                cv.drawRoundRect(new android.graphics.RectF(dp(7),dp(7),
                    getWidth()-dp(7),getHeight()-dp(7)),dp(6),dp(6),p);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(selected?dp(2.5f):loopOn?dp(2):1);
            p.setColor(lit?0xFFFFFFFF:selected?C_ACCENT:loopOn?C_PAD_LIT:C_BORDER);
            cv.drawRoundRect(rect,dp(7),dp(7),p);
            p.setStyle(Paint.Style.FILL);
            // LED no canto superior direito
            p.setColor(lit?0xFFFFFFFF:loopOn?C_PAD_LIT:selected?C_ACCENT:0xFF3A3E48);
            cv.drawCircle(getWidth()-dp(10),dp(10),dp(3.5f),p);
            // numero do pad no canto superior esquerdo
            p.setTextAlign(Paint.Align.LEFT); p.setTextSize(dp(9));
            p.setColor(lit?0xFF14161A:C_MUTED);
            cv.drawText("P"+(pad+1),dp(7),dp(14),p);
            // volume do pad quando fora do normal (prova de pad abaixado)
            float pv=engine.padVol[engine.currentBank][pad];
            if(Math.abs(pv-1f)>0.01f){
                p.setTextAlign(Paint.Align.RIGHT); p.setTextSize(dp(9));
                p.setColor(lit?0xFF14161A:C_AMBER);
                cv.drawText(Math.round(pv*100)+"%",getWidth()-dp(18),dp(14),p);
            }
            // nome do som no centro
            String emptyLabel=engine.currentBank==0?PAD_ROLES[pad]
                :engine.currentBank==1?"Loop"
                :engine.currentBank==2?(pad<8?"Voz/Chop":"Perc")
                :"Melodia";
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(dp(13)); p.setFakeBoldText(true);
            p.setColor(lit||loopOn?0xFF10222E:snd==null?0xFF6E7482:C_TEXT);
            String name=snd!=null?snd.name:emptyLabel;
            if(name.length()>16)name=name.substring(0,16);
            cv.drawText(name,getWidth()/2f,getHeight()/2f+dp(2),p);
            p.setFakeBoldText(false); p.setTextSize(dp(9.5f));
            p.setColor(lit||loopOn?0xFF24404F:0xFF6E7482);
            String sub=snd!=null?(engine.currentBank==0?PAD_ROLES[pad]:BANK_NAMES[engine.currentBank].split(":")[0])
                              :"(vazio)";
            if(engine.rowMute[pad/4]) sub="MUTE fileira (NiFox)";
            else if(engine.soloRow>=0&&engine.soloRow!=pad/4) sub="fora do SOLO (NiFox)";
            cv.drawText(sub,getWidth()/2f,getHeight()-dp(8),p);
            // selo FX quando o pad tem efeito proprio (v2.34)
            if(engine.fxModified(engine.currentBank,pad)){
                p.setTextAlign(Paint.Align.LEFT); p.setTextSize(dp(8.5f));
                p.setFakeBoldText(true);
                p.setColor(lit||loopOn?0xFF10222E:C_AMBER);
                cv.drawText("FX",dp(7),getHeight()-dp(8),p);
                p.setFakeBoldText(false);
            }
            // selo EQ quando o pad tem equalizacao propria
            if(engine.eqModified(engine.currentBank,pad)){
                p.setTextAlign(Paint.Align.RIGHT); p.setTextSize(dp(8.5f));
                p.setFakeBoldText(true);
                p.setColor(lit||loopOn?0xFF10222E:C_ACCENT);
                cv.drawText("EQ",getWidth()-dp(7),getHeight()-dp(8),p);
                p.setFakeBoldText(false);
            }
        }
        long downAt; boolean pickerOpened;
        public boolean onTouchEvent(MotionEvent e){
            if(e.getAction()==MotionEvent.ACTION_DOWN){
                downAt=System.currentTimeMillis(); pickerOpened=false;
                flash(false); // acende na hora, antes de qualquer outra coisa
                lastPad=pad; selectedTrack=pad; refreshSelPadLabel();
                if(trocarSom){ pickerOpened=true; openPicker(engine.currentBank,pad); }
                else { padHit(pad,0.95f);
                    ui.postDelayed(()->{ if(!pickerOpened&&downAt>0
                            &&System.currentTimeMillis()-downAt>=500){
                        pickerOpened=true; openPicker(engine.currentBank,pad); } },520); }
            } else if(e.getAction()==MotionEvent.ACTION_UP
                    ||e.getAction()==MotionEvent.ACTION_CANCEL){ downAt=0; }
            return true;
        }
    }
}
