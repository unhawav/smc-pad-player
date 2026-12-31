package com.deozin.smcpad;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Low-latency native audio engine: AudioTrack PERFORMANCE_MODE_LOW_LATENCY,
 *  preloaded float buffers, minimal hit path, master perform-FX DSP chain,
 *  sample-accurate 32-step sequencer (32 passos/compasso, v2.36) + quantized hits/loops. */
public class Engine {
    public static final int SR = 48000; // native rate on most Android phones: 44.1k forced a resample path + huge min buffer (~86ms readout)
    public interface Listener { void onPadFlash(int pad, boolean armed); void onStep(int step); void onCaptureDone(java.io.File f, boolean ok); }
    public Listener listener;

    public static class Sound {
        public float[] data; public int channels; public String name; public double nativeBpm;
        public float trimHeadMs, trimTailMs, gainDb; // processamento automatico aplicado no load (nao-destrutivo)
        // Janela no buffer (v2.39, sampler): fatia = [startFrame,endFrame)
        // do MESMO data da fonte, sem copia — arrastar o corte so move a
        // janela. endFrame<0 = fim do buffer. Som comum: janela inteira.
        public int startFrame=0, endFrame=-1;
        public int edgeFadeFrames=0; // fade anti-clique nas bordas da janela (fatia do sampler)
        // Filtro rapido do sampler (v2.40), em tempo real na voz, sem
        // copiar nem alterar o buffer: bitmask PROC_CENTER|PROC_HP.
        // Nao e separacao de stems: centro tira tudo que esta no meio
        // (voz, baixo, kick, snare), HP tira o grave por frequencia.
        public int sliceProc=0;
        public Sound(float[] d, int ch, String n) { data=d; channels=ch; name=n; }
        public int totalFrames() { return channels==0||data==null?0:data.length/channels; }
        public int offset() { return Math.max(0,Math.min(startFrame,totalFrames())); }
        public int frames() {
            int t=totalFrames(), e=endFrame<0?t:Math.min(endFrame,t);
            return Math.max(0,e-offset());
        }
        public String procInfo(){
            StringBuilder sb=new StringBuilder();
            if(trimHeadMs>=1||trimTailMs>=1) sb.append(String.format(java.util.Locale.US,"✂ -%.0f/%.0fms",trimHeadMs,trimTailMs));
            if(Math.abs(gainDb)>=0.5f){ if(sb.length()>0)sb.append(" · ");
                sb.append(String.format(java.util.Locale.US,"%+.1fdB",gainDb)); }
            return sb.length()==0?"":" · "+sb;
        }
    }
    /** Trim de silencio + normalizacao automaticos no load. Toggles no menu Mais, default ON. */
    public static volatile boolean autoTrim=true, autoNormalize=true;
    static class Voice {
        Sound s; double pos; double rate; float gain; boolean loop; int pad; int bank=-1; boolean active; long startAt; boolean isPreview;
        double endPos; // sampleLength limit (frames), 0 = full
        int fade; // amostras restantes do fade-out de retrigger (0 = sem fade)
        // estado dos biquads do EQ do pad: [banda][canal][x1,x2,y1,y2]
        final float[] eqState=new float[8*2*4];
        // estado do high-pass do sampler: [x1,y1,x2,y2] por canal (L,R)
        final float[] hpState=new float[8];
    }
    // bank: identidade mono do pad (0=A,2=C,3=D; sequencia/audition=A).
    // -1 = fora do mono (preview, clique do metronomo); loop do Banco B usa toggle.
    static class QueuedHit { int pad; int bank=-1; float vel; long atSample; Sound sound; boolean isLoopToggle; boolean fromSeq; boolean isPreview; }

    private AudioTrack track; private Thread thread; private volatile boolean running;
    private final Voice[] voices = new Voice[40];
    private final ConcurrentLinkedQueue<QueuedHit> queue = new ConcurrentLinkedQueue<>();
    private volatile long samplePos = 0;

    // transport / sequencer
    public volatile boolean playing = false;
    /** Pausa geral (2x no Pause): congela vozes, loops, sequencia e fila no ponto atual. */
    public volatile boolean pausedAll = false;
    public volatile double bpm = 95;
    public volatile float swing = 0.08f;
    // v2.36: grade interna de 32 passos por compasso (1/32). A resolucao
    // da tela (1/4..1/32) so escolhe quais colunas aparecem; nota em
    // 32 avos e nota de verdade, nao offset disfarcado.
    public static final int STEPS=32;
    public final boolean[][] pattern = new boolean[16][STEPS];
    public final float[][] patternVel = new float[16][STEPS];
    public Sound[] bankA = new Sound[16];   // drums
    public Sound[] bankB = new Sound[16];   // loops
    public Sound[] bankC = new Sound[16];   // voice chop
    public Sound[] bankD = new Sound[16];   // melodia / chop extra
    public volatile int currentBank = 0;
    public volatile int quantize = 16; // 4, 8, 16, 32, 0=livre
    public volatile boolean recording = false;
    public volatile boolean noteRepeat = false;
    /** Velocity maxima sempre (pads do SMC pouco sensiveis): todo hit vira 127. Toggle no menu Mais. */
    public volatile boolean fullVelocity = true;
    /** Curva de sensibilidade: FULL LEVEL = tudo 127. Desligado, toque leve
     *  continua audivel (piso 40% de velocity em qualquer toque real) e a
     *  dinamica comprime sem sumir: 0.05->0.40, 0.15->0.40, 0.4->0.52,
     *  0.7->0.77, 1->1. Combinado ao ganho 0.25+0.75v da voz, nenhum toque
     *  real fica inaudivel. */
    float velNorm(float vel){
        if(fullVelocity) return 1.0f;
        return velCurve(vel);
    }
    /** Curva da velocity GUARDADA no playback: sempre respeitada, mesmo
     *  com FULL LEVEL ligado (FULL LEVEL e sensibilidade do toque ao
     *  vivo; se achatasse o playback, humanizar/velocity dos Steps nao
     *  mudava nada no som — v2.38). */
    float velCurve(float vel){
        float v=Math.max(0f,Math.min(1f,vel));
        return Math.max(0.40f, 0.5f*v+0.5f*(float)Math.sqrt(v));
    }
    /** Mono por pad: re-disparar o mesmo pad corta (fade ~3ms) e reinicia so a
     *  voz anterior daquele pad/banco; outros pads seguem polifonicos.
     *  Vale pra hardware, tela, note repeat e playback gravado (sequencia).
     *  Loops do Banco B (toggle) e preview ficam fora. Toggle no menu Mais. */
    public volatile boolean retriggerSamePad = true;
    public volatile int repeatDiv = 16; // 4,8,16,32
    private int step = 0; private volatile long nextStepSample = 0;
    // ---- live looping / overdub ----
    public volatile boolean liveMode=false, liveRecording=false, metronome=true;
    public volatile boolean countInActive=false; // explicit state: count-in -> record+playback
    public int liveHitCount(){ int n=0; for(int b=0;b<liveBars;b++)for(int i=0;i<16;i++)for(int st=0;st<STEPS;st++) if(livePattern[b][i][st])n++; return n; }
    public volatile int liveBars=4, liveBar=0, countInSteps=0;
    // ---- loop brace (v2.38, estilo Ableton): trecho do loop que toca,
    // em passos de 1/32 absolutos. loopEnd32=-1 = ate o fim (loop inteiro).
    // Arrastar as pontas na regua da Trilha muda inicio/fim; o transporte
    // repete so esse trecho (notas fora dele ficam guardadas, sem tocar).
    public volatile int loopStart32=0, loopEnd32=-1;
    private volatile boolean loopJumpPending=false;
    public int loopTotal32(){ return Math.max(1,liveBars)*STEPS; }
    public int loopEndEff(){ int t=loopTotal32();
        return loopEnd32<0?t:Math.max(1,Math.min(loopEnd32,t)); }
    public int loopStartEff(){ return Math.max(0,Math.min(loopStart32,loopEndEff()-1)); }
    public boolean loopIsFull(){ return loopStartEff()==0&&loopEndEff()>=loopTotal32(); }
    /** Define o trecho do loop. Tocando: se a posicao atual ficou fora do
     *  trecho novo, salta pro inicio no proximo passo (sem corte no meio
     *  do passo); se ficou dentro, segue ate o fim novo e repete. */
    public void setLoopRange(int start32,int end32){
        int t=loopTotal32();
        int st=Math.max(0,Math.min(start32,t-1));
        int en=Math.max(st+1,Math.min(end32,t));
        loopStart32=st; loopEnd32=(st==0&&en>=t)?-1:en;
        int cur=liveBar*STEPS+step;
        if(playing&&!countInActive){
            if(cur<st||cur>=en) loopJumpPending=true;
            else { // reposiciona a referencia do ciclo pra gravacao mapear certo
                double stepDur=SR*60.0/bpm/8.0;
                loopStartSample=curStepStartSample-(long)((curAbs32-st)*stepDur);
            }
        } else if(!playing){
            liveBar=st/STEPS; step=st%STEPS; curAbs32=st; syncPatternFromLive();
        }
    }
    /** Loop mudou de tamanho (1/2/4/8): brace acompanha sem passar do fim. */
    public void normalizeLoopRange(){
        int t=loopTotal32();
        if(loopStart32>=t){ loopStart32=0; loopEnd32=-1; }
        else if(loopEnd32>t) loopEnd32=-1;
        if(liveBar>=liveBars){ liveBar=Math.max(0,liveBars-1); syncPatternFromLive(); }
        int cur=liveBar*STEPS+step;
        if(playing&&!countInActive&&(cur<loopStartEff()||cur>=loopEndEff()))
            loopJumpPending=true;
    }
    // ---- agulha continua (v2.38): ultimo passo disparado + quando ele
    // comecou/termina em amostras. A tela interpola entre passos usando
    // samplePos (posicao real do render de audio), entao a agulha anda
    // suave e sincronizada em vez de teleportar de passo em passo.
    private volatile int curAbs32=0;
    private volatile long curStepStartSample=0, curStepEndSample=1;
    /** Posicao fracionaria da agulha em passos de 1/32 absolutos. */
    public double playheadAbs32(){
        if(countInActive) return loopStartEff(); // contagem: agulha no inicio do loop
        if(!playing) return liveBar*(double)STEPS+step;
        long lat=(long)(audioLatencyMs()*SR/1000.0); // o que ja saiu no alto-falante
        double frac=(samplePos-lat-curStepStartSample)
            /(double)Math.max(1,curStepEndSample-curStepStartSample);
        // sem piso em 0: com buffer grande/BPM alto a posicao audivel
        // ainda esta no passo anterior — deixar frac negativo mantem a
        // agulha continua (travar em 0 e pular era o teleporte)
        if(frac>1)frac=1;
        return curAbs32+frac;
    }
    public int currentAbs32(){ return curAbs32; }
    public volatile float liveQuantStrength=1f; // força do TC
    public volatile int liveTcDiv=16; // TC (time correct): 4, 8, 16, 32, 0=off
    public final boolean[] padMute=new boolean[16], padSolo=new boolean[16]; // track mute/solo estilo MPC
    public final boolean[][][] livePattern=new boolean[8][16][STEPS];
    public final float[][][] liveVel=new float[8][16][STEPS];
    public final float[][][] liveOffset=new float[8][16][STEPS]; // fração de passo de 1/32
    public final Sound[] livePadSound=new Sound[16];
    private long loopStartSample=0; private boolean layerDirty=false;
    private final java.util.ArrayDeque<Object[]> undoStack=new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<int[]> lastHits=new java.util.ArrayDeque<>(); // {bar,pad,step} ordem de gravação
    private final java.util.ArrayDeque<Object[]> redoStack=new java.util.ArrayDeque<>();
    public volatile boolean eraseMode=false; // borracha: pad apaga em vez de tocar/gravar
    private Sound clickHi, clickLo;
    public int liveLayers(){ return undoStack.size(); }
    private Object[] snapshotLive(){
        boolean[][][] bp=new boolean[8][16][STEPS]; float[][][] vp=new float[8][16][STEPS], op=new float[8][16][STEPS];
        for(int b=0;b<8;b++)for(int i=0;i<16;i++){ System.arraycopy(livePattern[b][i],0,bp[b][i],0,STEPS);
            System.arraycopy(liveVel[b][i],0,vp[b][i],0,STEPS); System.arraycopy(liveOffset[b][i],0,op[b][i],0,STEPS); }
        return new Object[]{bp,vp,op,livePadSound.clone(),liveBars,loopStart32,loopEnd32};
    }
    private void restoreLive(Object[] sn){
        boolean[][][] bp=(boolean[][][])sn[0]; float[][][] vp=(float[][][])sn[1], op=(float[][][])sn[2];
        for(int b=0;b<8;b++)for(int i=0;i<16;i++){ System.arraycopy(bp[b][i],0,livePattern[b][i],0,STEPS);
            System.arraycopy(vp[b][i],0,liveVel[b][i],0,STEPS); System.arraycopy(op[b][i],0,liveOffset[b][i],0,STEPS); }
        System.arraycopy((Sound[])sn[3],0,livePadSound,0,16);
        if(sn.length>6){ liveBars=Math.max(1,Math.min(8,(Integer)sn[4]));
            loopStart32=(Integer)sn[5]; loopEnd32=(Integer)sn[6]; normalizeLoopRange(); }
        syncPatternFromLive();
    }
    public void syncPatternFromLive(){
        for(int i=0;i<16;i++){ System.arraycopy(livePattern[liveBar][i],0,pattern[i],0,STEPS);
            System.arraycopy(liveVel[liveBar][i],0,patternVel[i],0,STEPS); }
    }
    public void syncPatternToLive(){
        for(int i=0;i<16;i++){ System.arraycopy(pattern[i],0,livePattern[liveBar][i],0,STEPS);
            System.arraycopy(patternVel[i],0,liveVel[liveBar][i],0,STEPS); }
    }
    /** A bateria gravada segue o kit atual: trocar de preset/kit na tela
     *  inicial NÃO apaga os hits, só troca o som de cada pad gravado
     *  (pad vazio no kit novo = silêncio naquele pad, hit continua lá e
     *  volta a soar ao trocar de kit de novo). */
    public void refreshLivePadSounds(){
        for(int i=0;i<16;i++) livePadSound[i]=bankA[i];
    }
    /** Padrão montado nos Steps (sem live ainda) vira o compasso 1 do loop
     *  ao apertar REC/OVERDUB — gravar por cima nunca apaga o que já tinha. */
    public void adoptPatternAsLiveBar0(){
        loopStart32=0; loopEnd32=-1; // padrao vira o compasso 1: loop inteiro
        liveBar=0; step=0; curAbs32=0; syncPatternToLive(); refreshLivePadSounds();
    }
    /** Limpa notas de todos os compassos sem mexer no pattern dos Steps. */
    public void clearLiveBarsOnly(){
        for(int b=0;b<8;b++)for(int i=0;i<16;i++){ java.util.Arrays.fill(livePattern[b][i],false);
            java.util.Arrays.fill(liveVel[b][i],0f); java.util.Arrays.fill(liveOffset[b][i],0f); }
        lastHits.clear(); layerDirty=false;
    }
    /** Entra no modo loop a partir do pattern dos Steps: ele vira o
     *  compasso 1 e os outros nascem vazios (nada de nota antiga
     *  escondida ressuscitando como se fosse copia do 1). */
    public void prepareLiveFromPattern(int bars){
        boolean had=false;
        for(int i=0;i<16&&!had;i++)for(int st=0;st<STEPS;st++) if(pattern[i][st]){ had=true; break; }
        clearLiveBarsOnly();
        liveMode=true; liveBars=Math.max(1,Math.min(8,bars)); liveBar=0; step=0; curAbs32=0;
        loopStart32=0; loopEnd32=-1;
        if(had) adoptPatternAsLiveBar0();
        refreshLivePadSounds(); syncPatternFromLive();
    }
    /** Cria o proximo compasso no fim da sequencia (v2.39): copyFrom>=0
     *  copia aquele compasso (copia profunda, editavel independente);
     *  copyFrom<0 comeca do zero (apaga qualquer nota antiga escondida
     *  naquele slot). O compasso novo fica repetindo sozinho (brace
     *  nele) pra montar ele com os pads; loop inteiro volta a tocar a
     *  sequencia toda. Retorna o indice novo ou -1 (ja tem 8). */
    public int addLiveBar(int copyFrom){
        if(liveBars>=8) return -1;
        pushLiveUndo();
        int nb=liveBars;
        for(int i=0;i<16;i++){
            if(copyFrom>=0&&copyFrom<liveBars){
                System.arraycopy(livePattern[copyFrom][i],0,livePattern[nb][i],0,STEPS);
                System.arraycopy(liveVel[copyFrom][i],0,liveVel[nb][i],0,STEPS);
                System.arraycopy(liveOffset[copyFrom][i],0,liveOffset[nb][i],0,STEPS);
            }else{
                java.util.Arrays.fill(livePattern[nb][i],false);
                java.util.Arrays.fill(liveVel[nb][i],0f);
                java.util.Arrays.fill(liveOffset[nb][i],0f);
            }
            if(livePadSound[i]==null) livePadSound[i]=bankA[i];
        }
        liveBars=nb+1;
        setLoopRange(nb*STEPS,(nb+1)*STEPS); // repete so o novo pra montar
        syncPatternFromLive();
        return nb;
    }
    /** Escolhe quantos compassos a sequencia tem (1..8, qualquer numero).
     *  Aumentar cria os novos do zero (copyFrom<0) ou copiando o
     *  compasso indicado pra cada novo; diminuir esconde os ultimos
     *  (notas guardadas ate criar de novo por cima). Aumentar volta o
     *  loop pra sequencia inteira. Desfazivel. */
    public void resizeLiveBars(int bars,int copyFrom){
        bars=Math.max(1,Math.min(8,bars));
        if(bars==liveBars) return;
        pushLiveUndo();
        if(bars>liveBars){
            for(int b=liveBars;b<bars;b++)for(int i=0;i<16;i++){
                if(copyFrom>=0&&copyFrom<liveBars){
                    System.arraycopy(livePattern[copyFrom][i],0,livePattern[b][i],0,STEPS);
                    System.arraycopy(liveVel[copyFrom][i],0,liveVel[b][i],0,STEPS);
                    System.arraycopy(liveOffset[copyFrom][i],0,liveOffset[b][i],0,STEPS);
                }else{
                    java.util.Arrays.fill(livePattern[b][i],false);
                    java.util.Arrays.fill(liveVel[b][i],0f);
                    java.util.Arrays.fill(liveOffset[b][i],0f);
                }
                if(livePadSound[i]==null) livePadSound[i]=bankA[i];
            }
            liveBars=bars;
            loopStart32=0; loopEnd32=-1; // sequencia inteira, na ordem
            normalizeLoopRange();
        }else{
            liveBars=bars;
            normalizeLoopRange();
        }
        syncPatternFromLive();
    }
    public void clearLive(){
        for(int b=0;b<8;b++)for(int i=0;i<16;i++){ java.util.Arrays.fill(livePattern[b][i],false);
            java.util.Arrays.fill(liveOffset[b][i],0f); }
        for(int i=0;i<16;i++){ java.util.Arrays.fill(pattern[i],false); livePadSound[i]=null; }
        undoStack.clear(); redoStack.clear(); lastHits.clear(); layerDirty=false;
    }
    /** Start a fresh live loop: 1 bar count-in, then record pass 1, loop+overdub. */
    public void startLiveLoop(int bars,float quantStrength,boolean metro,boolean clear){
        startLiveLoop(bars,quantStrength,metro,clear,true);
    }
    /** MPC: REC = sequência nova (limpa); count-in opcional. */
    public void startLiveLoop(int bars,float quantStrength,boolean metro,boolean clear,boolean countIn){
        liveBars=Math.max(1,Math.min(8,bars)); liveQuantStrength=quantStrength; metronome=metro;
        if(clear){ clearLive(); java.util.Arrays.fill(padMute,false); java.util.Arrays.fill(padSolo,false); }
        else if(!liveMode) clearLiveBarsOnly(); // loop novo: compasso antigo nao ressuscita
        if(clear){ loopStart32=0; loopEnd32=-1; } else normalizeLoopRange();
        liveMode=true; currentBank=0; pausedAll=false;
        liveBar=loopStartEff()/STEPS; step=loopStartEff()%STEPS; curAbs32=loopStartEff();
        countInSteps=countIn?STEPS:0; countInActive=countIn; liveRecording=!countIn; playing=true;
        muted=false; soloRow=-1; java.util.Arrays.fill(rowMute,false);
        nextStepSample=samplePos+4096;
        curStepStartSample=nextStepSample; curStepEndSample=nextStepSample+1;
        loopStartSample=countIn?nextStepSample+STEPS*(long)(SR*60.0/bpm/8.0):nextStepSample;
        pushLiveUndo(); layerDirty=false;
        startArmedLoops(); // loops ligados sobrevivem a navegar/gravar
    }
    public void setLiveRecording(boolean rec){
        if(rec&&!liveRecording){ pushLiveUndo(); layerDirty=false; }
        liveRecording=rec;
        if(rec&&!playing){ pausedAll=false; playing=true; countInSteps=0; countInActive=false;
            liveBar=loopStartEff()/STEPS; step=loopStartEff()%STEPS; curAbs32=loopStartEff();
            nextStepSample=samplePos+2048; loopStartSample=nextStepSample;
            curStepStartSample=nextStepSample; curStepEndSample=nextStepSample+1;
            syncPatternFromLive();
            startArmedLoops(); }
    }
    public boolean undoLiveLayer(){
        if(undoStack.isEmpty()) return false;
        redoStack.push(snapshotLive());
        while(redoStack.size()>32) redoStack.removeLast();
        restoreLive(undoStack.pop()); layerDirty=false; return true;
    }
    public boolean redoLive(){
        if(redoStack.isEmpty()) return false;
        undoStack.push(snapshotLive());
        while(undoStack.size()>32) undoStack.removeLast();
        restoreLive(redoStack.pop()); layerDirty=false; return true;
    }
    public int liveRedoCount(){ return redoStack.size(); }
    /** Snapshot antes de uma exclusão, pra exclusão também ser desfazível. */
    public void pushLiveUndo(){
        undoStack.push(snapshotLive());
        while(undoStack.size()>32) undoStack.removeLast();
        redoStack.clear(); // ação nova mata o redo, igual MPC/DAW
    }
    /** Alterna uma célula da grade. Retorna 1=ligou, 0=apagou, -1=inválido. */
    public int toggleLiveCell(int bar,int pad,int st){
        if(bar<0||bar>=liveBars||pad<0||pad>15||st<0||st>=STEPS) return -1;
        pushLiveUndo();
        boolean on=!livePattern[bar][pad][st];
        livePattern[bar][pad][st]=on;
        if(on){ liveVel[bar][pad][st]=velNorm(0.9f); liveOffset[bar][pad][st]=0f;
            if(livePadSound[pad]==null) livePadSound[pad]=bankA[pad]; }
        if(bar==liveBar) syncPatternFromLive();
        return on?1:0;
    }
    /** Liga uma nota sem empilhar undo (pintar notas arrastando no editor;
     *  quem chama empilha um snapshot no inicio do gesto). */
    public boolean addLiveHit(int bar,int pad,int st){
        if(bar<0||bar>=8||pad<0||pad>15||st<0||st>=STEPS) return false;
        if(livePattern[bar][pad][st]) return false;
        livePattern[bar][pad][st]=true;
        liveVel[bar][pad][st]=velNorm(0.9f); liveOffset[bar][pad][st]=0f;
        if(livePadSound[pad]==null) livePadSound[pad]=bankA[pad];
        if(bar==liveBar) syncPatternFromLive();
        return true;
    }
    /** Move uma nota da trilha (editor de trilha): arrastar pra outra
     *  célula/pad/compasso. Alvo ocupado funde mantendo a velocity maior.
     *  Desfazível com Undo. Retorna false se origem vazia/inválida. */
    public boolean moveLiveHit(int fromBar,int fromPad,int fromStep,
                               int toBar,int toPad,int toStep){
        if(fromBar<0||fromBar>=8||toBar<0||toBar>=8||fromPad<0||fromPad>15
           ||toPad<0||toPad>15||fromStep<0||fromStep>=STEPS||toStep<0||toStep>=STEPS)
            return false;
        if(!livePattern[fromBar][fromPad][fromStep]) return false;
        if(fromBar==toBar&&fromPad==toPad&&fromStep==toStep) return true;
        pushLiveUndo();
        float vel=liveVel[fromBar][fromPad][fromStep];
        float off=liveOffset[fromBar][fromPad][fromStep];
        livePattern[fromBar][fromPad][fromStep]=false;
        liveOffset[fromBar][fromPad][fromStep]=0f;
        if(livePattern[toBar][toPad][toStep])
            vel=Math.max(vel,liveVel[toBar][toPad][toStep]);
        livePattern[toBar][toPad][toStep]=true;
        liveVel[toBar][toPad][toStep]=vel;
        liveOffset[toBar][toPad][toStep]=off;
        if(livePadSound[toPad]==null) livePadSound[toPad]=bankA[toPad];
        syncPatternFromLive();
        return true;
    }
    /** Apaga os hits de um pad num compasso. Retorna quantos saíram. */
    public int erasePadInBar(int pad,int bar){
        if(pad<0||pad>15||bar<0||bar>=8) return 0;
        int n=0; for(int st=0;st<STEPS;st++) if(livePattern[bar][pad][st]) n++;
        if(n==0) return 0;
        pushLiveUndo();
        java.util.Arrays.fill(livePattern[bar][pad],false);
        java.util.Arrays.fill(liveOffset[bar][pad],0f);
        if(bar==liveBar) syncPatternFromLive();
        return n;
    }
    /** Apaga os hits de um pad no loop inteiro. Retorna quantos saíram. */
    public int erasePadEverywhere(int pad){
        if(pad<0||pad>15) return 0;
        int n=0; for(int b=0;b<liveBars;b++)for(int st=0;st<STEPS;st++) if(livePattern[b][pad][st]) n++;
        if(n==0) return 0;
        pushLiveUndo();
        for(int b=0;b<8;b++){ java.util.Arrays.fill(livePattern[b][pad],false);
            java.util.Arrays.fill(liveOffset[b][pad],0f); }
        syncPatternFromLive();
        return n;
    }
    /** Limpa um compasso inteiro. Retorna quantos hits saíram. */
    public int clearLiveBar(int bar){
        if(bar<0||bar>=8) return 0;
        int n=0; for(int i=0;i<16;i++)for(int st=0;st<STEPS;st++) if(livePattern[bar][i][st]) n++;
        if(n==0) return 0;
        pushLiveUndo();
        for(int i=0;i<16;i++){ java.util.Arrays.fill(livePattern[bar][i],false);
            java.util.Arrays.fill(liveOffset[bar][i],0f); }
        if(bar==liveBar) syncPatternFromLive();
        return n;
    }
    /** Quantas notas tem um compasso do loop. */
    public int barHitCount(int bar){
        if(bar<0||bar>=8) return 0;
        int n=0; for(int i=0;i<16;i++)for(int st=0;st<STEPS;st++) if(livePattern[bar][i][st]) n++;
        return n;
    }
    /** Copia um compasso inteiro (notas, força e micro-tempo) por cima de
     *  outro, substituindo o destino. Desfazível com Undo. Retorna quantas
     *  notas foram copiadas; 0 = origem vazia (destino intocado, sem undo
     *  empilhado); -1 = compasso inválido ou origem = destino. */
    public int copyLiveBar(int from,int to){
        // destino pode ser o compasso logo depois do fim: o loop cresce
        // 1 compasso (ate 8) em vez de a copia morrer na ponta (v2.38)
        if(from<0||from>=liveBars||to<0||to>=8||from==to) return -1;
        int n=barHitCount(from);
        if(n==0) return 0;
        pushLiveUndo();
        if(to>=liveBars){ liveBars=to+1; normalizeLoopRange(); }
        for(int i=0;i<16;i++){
            System.arraycopy(livePattern[from][i],0,livePattern[to][i],0,STEPS);
            System.arraycopy(liveVel[from][i],0,liveVel[to][i],0,STEPS);
            System.arraycopy(liveOffset[from][i],0,liveOffset[to][i],0,STEPS);
            if(livePadSound[i]==null) livePadSound[i]=bankA[i];
        }
        syncPatternFromLive(); // destino pode ser o compasso tocando
        return n;
    }
    // ---- copiar/colar compasso (v2.38): a copia guarda o compasso-fonte
    // CONGELADO no momento de copiar. Antes a fonte era "o compasso que
    // esta tocando", entao entre ler o rotulo e tocar no botao o loop
    // andava e a copia saia do compasso errado, por cima de outro.
    private final boolean[][] clipPattern=new boolean[16][STEPS];
    private final float[][] clipVel=new float[16][STEPS];
    private final float[][] clipOffset=new float[16][STEPS];
    public volatile int clipFromBar=-1, clipNotes=0;
    public boolean hasClipboard(){ return clipFromBar>=0; }
    /** Copia o compasso pra area de transferencia. Retorna notas (0=vazio). */
    public int copyBarToClipboard(int from){
        if(from<0||from>=8) return -1;
        int n=barHitCount(from);
        if(n==0) return 0;
        for(int i=0;i<16;i++){
            System.arraycopy(livePattern[from][i],0,clipPattern[i],0,STEPS);
            System.arraycopy(liveVel[from][i],0,clipVel[i],0,STEPS);
            System.arraycopy(liveOffset[from][i],0,clipOffset[i],0,STEPS);
        }
        clipFromBar=from; clipNotes=n;
        return n;
    }
    /** Cola a copia por cima do compasso destino (substitui, desfazivel).
     *  Destino logo depois do fim faz o loop crescer. Retorna notas coladas. */
    public int pasteClipboardToBar(int to){
        if(clipFromBar<0||to<0||to>=8) return -1;
        pushLiveUndo();
        if(to>=liveBars){ liveBars=to+1; normalizeLoopRange(); }
        for(int i=0;i<16;i++){
            System.arraycopy(clipPattern[i],0,livePattern[to][i],0,STEPS);
            System.arraycopy(clipVel[i],0,liveVel[to][i],0,STEPS);
            System.arraycopy(clipOffset[i],0,liveOffset[to][i],0,STEPS);
            if(livePadSound[i]==null) livePadSound[i]=bankA[i];
        }
        syncPatternFromLive();
        return clipNotes;
    }
    /** Humanizar a velocity de uma linha (hihat etc.): acento musical por
     *  posicao (tempo forte > contratempo > semicolcheia > 32 avo) +
     *  variacao aleatoria de +-amount, pra nao soar robotico. O swing do
     *  playback continua atrasando as semicolcheias impares por cima.
     *  Base vem da posicao, entao tocar de novo re-sorteia sem acumular
     *  desvio. Desfazivel. Retorna quantas notas mudaram (0 = linha vazia,
     *  sem undo empilhado). */
    public int humanizePadVelocity(int pad,float amount,long seed){
        if(pad<0||pad>15)return 0;
        int n=0;
        for(int b=0;b<liveBars;b++)for(int st=0;st<STEPS;st++)
            if(livePattern[b][pad][st])n++;
        if(n==0)return 0;
        pushLiveUndo();
        java.util.Random rnd=new java.util.Random(seed);
        float amt=Math.max(0.02f,Math.min(0.4f,amount));
        for(int b=0;b<liveBars;b++)for(int st=0;st<STEPS;st++){
            if(!livePattern[b][pad][st])continue;
            float base=st%8==0?0.95f:st%4==0?0.78f:st%2==0?0.64f:0.52f;
            float v=base+(rnd.nextFloat()*2f-1f)*amt;
            liveVel[b][pad][st]=Math.max(0.35f,Math.min(1f,v));
        }
        syncPatternFromLive();
        return n;
    }
    /** Limpar tudo, mas desfazível (não zera a pilha de undo). Retorna hits removidos. */
    public int clearLiveUndoable(){
        int n=liveHitCount(); if(n==0) return 0;
        pushLiveUndo();
        for(int b=0;b<8;b++)for(int i=0;i<16;i++){ java.util.Arrays.fill(livePattern[b][i],false);
            java.util.Arrays.fill(liveOffset[b][i],0f); }
        for(int i=0;i<16;i++) java.util.Arrays.fill(pattern[i],false);
        lastHits.clear(); layerDirty=false;
        return n;
    }
    /** Apaga o hit gravado mais recentemente que ainda existe. Retorna {bar,pad,step} ou null. */
    public int[] deleteLastHit(){
        while(!lastHits.isEmpty()){
            int[] h=lastHits.pop();
            if(h[0]<liveBars && livePattern[h[0]][h[1]][h[2]]){
                pushLiveUndo();
                livePattern[h[0]][h[1]][h[2]]=false; liveOffset[h[0]][h[1]][h[2]]=0f;
                if(h[0]==liveBar) syncPatternFromLive();
                return h;
            }
        }
        return null;
    }
    /** Quantiza hits JÁ gravados pra grade do TC (colocar no tempo depois de tocar).
     *  div=4/8/16/32, strength 0..1 (50/75/100%), scope 0=tudo 1=compasso 2=pad.
     *  applySwing: alvo inclui o swing atual nos passos ímpares (quem chama desliga
     *  o swing do playback pra não dobrar). dryRun só conta (preview).
     *  Retorna {movidos, totalNoEscopo, fundidos}. Desfazível via Undo. */
    public int[] quantizeLive(int div,float strength,int scope,int bar,int pad,boolean applySwing,boolean dryRun){
        if(div<=0) div=16;
        double grid=STEPS/(double)div; // em passos de 1/32: 1/4=8, 1/8=4, 1/16=2, 1/32=1
        int totalSteps=Math.max(1,liveBars)*STEPS;
        java.util.List<double[]> hits=new java.util.ArrayList<>(); // {pad,posAbs,vel}
        for(int b=0;b<liveBars;b++)for(int i=0;i<16;i++)for(int st=0;st<STEPS;st++){
            if(!livePattern[b][i][st]) continue;
            if(scope==1&&b!=bar) continue;
            if(scope==2&&i!=pad) continue;
            hits.add(new double[]{i,b*STEPS+st+liveOffset[b][i][st],liveVel[b][i][st]});
        }
        int moved=0;
        double[] newPos=new double[hits.size()];
        for(int k=0;k<hits.size();k++){
            double pos=hits.get(k)[1];
            double base=Math.round(pos/grid)*grid;
            double target=base;
            // swing atrasa a semicolcheia impar (passo 2,6,10.. em 1/32) em
            // swing*2 passos de 1/32; o 32 avo do meio vai metade junto
            if(applySwing){ long m=((Math.round(base)%4)+4)%4;
                target=base+(m==2?2*swing:m==1||m==3?swing:0); }
            newPos[k]=pos+(target-pos)*Math.max(0f,Math.min(1f,strength));
            if(Math.abs(newPos[k]-pos)>0.01) moved++;
        }
        if(dryRun||moved==0) return new int[]{moved,hits.size(),0};
        pushLiveUndo();
        // tira os hits do escopo e reinsere na posição nova (colisão funde, fica o vel maior)
        for(int b=0;b<liveBars;b++)for(int i=0;i<16;i++)for(int st=0;st<STEPS;st++){
            if(scope==1&&b!=bar) continue;
            if(scope==2&&i!=pad) continue;
            livePattern[b][i][st]=false; liveOffset[b][i][st]=0f;
        }
        int merged=0;
        for(int k=0;k<hits.size();k++){
            int i=(int)hits.get(k)[0]; float vel=(float)hits.get(k)[2];
            double abs=newPos[k];
            if(scope==1){ double local=((abs-bar*STEPS)%STEPS+STEPS)%STEPS; abs=bar*STEPS+local; }
            else abs=((abs%totalSteps)+totalSteps)%totalSteps;
            long baseRound=Math.round(abs);
            float off=(float)(abs-baseRound);
            int idx=(int)(((baseRound%totalSteps)+totalSteps)%totalSteps);
            int b=idx/STEPS, st=idx%STEPS;
            if(livePattern[b][i][st]){ merged++; liveVel[b][i][st]=Math.max(liveVel[b][i][st],vel); }
            else { livePattern[b][i][st]=true; liveVel[b][i][st]=vel; liveOffset[b][i][st]=off; }
        }
        lastHits.clear(); layerDirty=false;
        syncPatternFromLive();
        return new int[]{moved,hits.size(),merged};
    }
    private Sound click(boolean hi){
        if(hi&&clickHi!=null)return clickHi; if(!hi&&clickLo!=null)return clickLo;
        int n=SR/25; float[] d=new float[n]; double f=hi?1568:1046;
        for(int i=0;i<n;i++) d[i]=(float)(Math.sin(2*Math.PI*f*i/SR)*Math.exp(-i/(SR*0.012))*0.5);
        Sound snd=new Sound(d,1,"click"); if(hi)clickHi=snd; else clickLo=snd; return snd;
    }
    private void recordLive(int pad,float vel,Sound snd,float ageMs){
        double stepDur=SR*60.0/bpm/8.0; // passo de 1/32
        double raw=(samplePos-(long)(ageMs*SR/1000f)-loopStartSample)/stepDur;
        if(!playing||countInActive) return; // count-in/paused only; early hit wraps to last step
        int total=Math.max(1,loopEndEff()-loopStartEff()); // grava dentro do brace
        double pos;
        if(liveTcDiv<=0) pos=raw; // TC off: guarda o timing tocado (offset fracionário)
        else {
            double grid=STEPS/(double)liveTcDiv; // TC 1/4=8, 1/8=4, 1/16=2, 1/32=1 passo
            double snapped=Math.round(raw/grid)*grid;
            pos=raw+(snapped-raw)*liveQuantStrength;
        }
        long base=Math.round(pos);
        int idx=loopStartEff()+(int)(((base%total)+total)%total);
        int bar=idx/STEPS, st=idx%STEPS;
        livePattern[bar][pad][st]=true; liveVel[bar][pad][st]=vel;
        liveOffset[bar][pad][st]=(float)(pos-base);
        livePadSound[pad]=snd; layerDirty=true;
        lastHits.push(new int[]{bar,pad,st});
        while(lastHits.size()>512) lastHits.removeLast();
        if(bar==liveBar) syncPatternFromLive();
    }
    private final boolean[] loopOn = new boolean[16];
    private final Voice[] loopVoices = new Voice[16];

    // ---------- FX POR PAD (v2.34) ----------
    // Cada banco x pad tem o SEU jogo de efeitos, igual volume e EQ:
    // limpar com filtro num pad nao suja o proximo. Os knobs mexem no pad
    // SELECIONADO (selectedBank/selectedPad, sincronizados pela tela) e a
    // tela mostra os valores daquele pad. Indices = knob fisico 1..8:
    // 0 filtro DJ, 1 reverb (send), 2 delay (send), 3 chop, 4 pitch,
    // 5 crush, 6 = VOLUME do pad (padVol; aqui fica 0), 7 flanger.
    // Filtro/chop/pitch/crush/flanger sao INSERT do pad (processam so o
    // bus dele). Reverb e delay sao SEND por pad pra um retorno
    // compartilhado (um quarto so, um delay no tempo do BPM): o knob diz
    // quanto DAQUELE pad entra no efeito, a cauda continua soando depois
    // que o hit acaba e pads diferentes somam no mesmo espaco — igual
    // mesa/DAW. Master (masterVol) continua global.
    public static final float[] FX_DEF={0.5f,0f,0f,0f,0.5f,0f,0f,0f};
    public final float[][][] padFx=new float[4][16][8];
    private final float[][][] padFxSm=new float[4][16][8]; // suavizado (audio)
    { for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++){
        System.arraycopy(FX_DEF,0,padFx[b][pd],0,8);
        System.arraycopy(FX_DEF,0,padFxSm[b][pd],0,8); } }
    public volatile int selectedBank=0, selectedPad=0;
    public boolean fxModified(int bank,int pad){
        for(int k=0;k<8;k++) if(k!=6&&Math.abs(padFx[bank][pad][k]-FX_DEF[k])>0.005f) return true;
        return false;
    }
    public void resetPadFx(int bank,int pad){
        System.arraycopy(FX_DEF,0,padFx[bank][pad],0,8);
    }
    /** Depois de carregar do disco/projeto: sem varredura audivel. */
    public void snapPadFx(){
        for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++)
            System.arraycopy(padFx[b][pd],0,padFxSm[b][pd],0,8);
    }
    public volatile float masterVol = 0.9f;
    // Volume POR PAD (banco x pad), ganho 0..1.5, 1.0 = normal. Knob 7 do SMC
    // e o slider "Vol PAD" mexem no pad selecionado; loop do Banco B usa o
    // volume do proprio pad dele. Sem volume de fileira/Loops/Metro/Preview
    // na tela (v2.31): metro/preview ficam em nivel fixo interno.
    public final float[][] padVol=new float[4][16];
    { for(int b=0;b<4;b++) java.util.Arrays.fill(padVol[b],1f); }
    public volatile float metroVol = 0.7f, previewVol = 0.9f; // fixos, sem UI

    // ---------- EQ por pad (v2.33, estilo EQ Eight) ----------
    // 8 bandas por banco x pad, biquads RBJ estereo por voz. O knob 1 e o
    // filtro DJ DO PAD selecionado (v2.34); o EQ e a correcao fina do
    // mesmo pad — nao sao redundantes.
    public static final int EQ_BANDS=8;
    public static final int EQ_LOWCUT=0, EQ_LOWSHELF=1, EQ_BELL=2,
        EQ_HIGHSHELF=3, EQ_HIGHCUT=4, EQ_NOTCH=5;
    public static final String[] EQ_TYPE_NAMES=
        {"Low cut","Low shelf","Bell","High shelf","High cut","Notch"};
    static final int[] EQ_DEF_TYPE={EQ_LOWCUT,EQ_LOWSHELF,EQ_BELL,EQ_BELL,
        EQ_BELL,EQ_BELL,EQ_HIGHSHELF,EQ_HIGHCUT};
    static final float[] EQ_DEF_FREQ={25f,100f,250f,600f,1500f,4000f,8000f,19000f};
    static final float[] EQ_DEF_Q={0.71f,0.71f,1f,1f,1f,1f,0.71f,0.71f};
    public final int[][][] eqType=new int[4][16][EQ_BANDS];
    public final float[][][] eqFreq=new float[4][16][EQ_BANDS];
    public final float[][][] eqGainDb=new float[4][16][EQ_BANDS];
    public final float[][][] eqQ=new float[4][16][EQ_BANDS];
    public final boolean[][][] eqOn=new boolean[4][16][EQ_BANDS];
    /** Coeficientes imutaveis trocados por referencia (thread de audio
     *  nunca le biquad meio-atualizado ao arrastar um ponto do EQ). */
    static class EqCoef{ final float[][] c; final boolean[] bandOn; final boolean any;
        EqCoef(float[][] c,boolean[] bandOn,boolean any){this.c=c;this.bandOn=bandOn;this.any=any;} }
    final EqCoef[][] eqCoef=new EqCoef[4][16];
    { for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++){ resetEqParams(b,pd); recomputeEq(b,pd); } }
    public void resetEqParams(int bank,int pad){
        for(int i=0;i<EQ_BANDS;i++){ eqType[bank][pad][i]=EQ_DEF_TYPE[i];
            eqFreq[bank][pad][i]=EQ_DEF_FREQ[i]; eqGainDb[bank][pad][i]=0f;
            eqQ[bank][pad][i]=EQ_DEF_Q[i]; eqOn[bank][pad][i]=true; }
    }
    public void resetEq(int bank,int pad){ resetEqParams(bank,pad); recomputeEq(bank,pad); }
    public boolean eqModified(int bank,int pad){
        for(int i=0;i<EQ_BANDS;i++){
            if(eqType[bank][pad][i]!=EQ_DEF_TYPE[i]||!eqOn[bank][pad][i]) return true;
            if(Math.abs(eqGainDb[bank][pad][i])>0.05f) return true;
            if(Math.abs(Math.log(eqFreq[bank][pad][i]/EQ_DEF_FREQ[i]))>0.02) return true;
            if(Math.abs(Math.log(eqQ[bank][pad][i]/EQ_DEF_Q[i]))>0.02) return true;
        }
        return false;
    }
    /** Recalcula os biquads do pad a partir dos parametros atuais. */
    public void recomputeEq(int bank,int pad){
        float[][] c=new float[EQ_BANDS][5]; boolean[] on=new boolean[EQ_BANDS];
        boolean any=false;
        for(int i=0;i<EQ_BANDS;i++){
            int type=eqType[bank][pad][i];
            float gain=eqGainDb[bank][pad][i];
            boolean identity=!eqOn[bank][pad][i]
                ||((type==EQ_BELL||type==EQ_LOWSHELF||type==EQ_HIGHSHELF)
                   &&Math.abs(gain)<0.05f);
            on[i]=!identity; any|=on[i];
            double f=Math.max(20,Math.min(20000,eqFreq[bank][pad][i]));
            double q=Math.max(0.1,Math.min(18,eqQ[bank][pad][i]));
            double w=2*Math.PI*f/SR, cos=Math.cos(w), alpha=Math.sin(w)/(2*q);
            double A=Math.pow(10,gain/40.0), sqA=Math.sqrt(A);
            double b0,b1,b2,a0,a1,a2;
            switch(type){
                case EQ_LOWCUT: // high-pass
                    b0=(1+cos)/2; b1=-(1+cos); b2=(1+cos)/2;
                    a0=1+alpha; a1=-2*cos; a2=1-alpha; break;
                case EQ_HIGHCUT: // low-pass
                    b0=(1-cos)/2; b1=1-cos; b2=(1-cos)/2;
                    a0=1+alpha; a1=-2*cos; a2=1-alpha; break;
                case EQ_NOTCH:
                    b0=1; b1=-2*cos; b2=1;
                    a0=1+alpha; a1=-2*cos; a2=1-alpha; break;
                case EQ_LOWSHELF:
                    b0=A*((A+1)-(A-1)*cos+2*sqA*alpha);
                    b1=2*A*((A-1)-(A+1)*cos);
                    b2=A*((A+1)-(A-1)*cos-2*sqA*alpha);
                    a0=(A+1)+(A-1)*cos+2*sqA*alpha;
                    a1=-2*((A-1)+(A+1)*cos);
                    a2=(A+1)+(A-1)*cos-2*sqA*alpha; break;
                case EQ_HIGHSHELF:
                    b0=A*((A+1)+(A-1)*cos+2*sqA*alpha);
                    b1=-2*A*((A-1)+(A+1)*cos);
                    b2=A*((A+1)+(A-1)*cos-2*sqA*alpha);
                    a0=(A+1)-(A-1)*cos+2*sqA*alpha;
                    a1=2*((A-1)-(A+1)*cos);
                    a2=(A+1)-(A-1)*cos-2*sqA*alpha; break;
                default: // Bell
                    b0=1+alpha*A; b1=-2*cos; b2=1-alpha*A;
                    a0=1+alpha/A; a1=-2*cos; a2=1-alpha/A; break;
            }
            c[i][0]=(float)(b0/a0); c[i][1]=(float)(b1/a0); c[i][2]=(float)(b2/a0);
            c[i][3]=(float)(a1/a0); c[i][4]=(float)(a2/a0);
        }
        eqCoef[bank][pad]=new EqCoef(c,on,any);
    }
    /** Resposta total do EQ do pad em dB numa frequencia (pra desenhar a
     *  curva com os mesmos coeficientes que o audio usa). band<0 = total. */
    public double eqResponseDb(int bank,int pad,int band,double freq){
        EqCoef ec=eqCoef[bank][pad]; if(ec==null) return 0;
        double w=2*Math.PI*Math.max(10,Math.min(24000,freq))/SR;
        double cw=Math.cos(w), sw=Math.sin(w), c2=Math.cos(2*w), s2=Math.sin(2*w);
        double db=0;
        for(int i=0;i<EQ_BANDS;i++){
            if(band>=0&&i!=band) continue;
            if(!ec.bandOn[i]) continue;
            float[] k=ec.c[i];
            double nr=k[0]+k[1]*cw+k[2]*c2, ni=-(k[1]*sw+k[2]*s2);
            double dr=1+k[3]*cw+k[4]*c2, di=-(k[3]*sw+k[4]*s2);
            double mag2=(nr*nr+ni*ni)/Math.max(1e-12,dr*dr+di*di);
            db+=10*Math.log10(Math.max(1e-12,mag2));
        }
        return db;
    }

    // ---------- filtro DJ do pad (knob 1): tipo + Hz honestos ----------
    // Coeficientes de um polo usados no render; o Hz mostrado na tela sai
    // DELES (fc = -ln(polo)*SR/2pi), nao de uma tabela inventada.
    static float djLpCoeff(float f){ float t=f/0.48f; return 0.02f+t*t*0.9f; }
    static float djHpCoeff(float f){ return 0.9f-((f-0.52f)/0.48f)*0.88f; }
    /** -1 = low pass (corta agudos), 0 = aberto, 1 = high pass (corta graves). */
    public static int djFilterType(float f){ return f<0.48f?-1:f>0.52f?1:0; }
    public static double djFilterCutoffHz(float f){
        double hz;
        if(f<0.48f) hz=-Math.log(1-djLpCoeff(f))*SR/(2*Math.PI);
        else if(f>0.52f) hz=-Math.log(Math.max(0.001,djHpCoeff(f)))*SR/(2*Math.PI);
        else return 0;
        return Math.min(20000,hz);
    }
    // pad aftertouch pressure 0..1 + what it performs: 0 filtro, 1 chop, 2 off
    public volatile float pressure = 0f;
    public volatile int pressureMode = 0;
    private float pressureSm = 0f;
    // NiFox preset params
    public volatile float eqLowGain=1f, eqHighGain=1f, eqLowFreq=0.08f, eqHighFreq=0.35f;
    public volatile float sampleStart=0f, sampleLength=1f; // fractions of one-shot
    // Legado (projeto antigo/NiFox mixer): NAO entra mais no render — volume
    // de fileira invisivel era fonte de "pad mudo sem prova". NiFox mixer
    // agora escala o padVol dos 4 pads da fileira (visivel no slider).
    public final float[] rowVol=new float[]{1f,1f,1f,1f};
    public final boolean[] rowMute=new boolean[4];
    public volatile int soloRow=-1;
    public volatile boolean muted=false;
    public volatile float ringAmt=0f, combAmt=0f;
    private float eqLpL,eqLpR,eqHpLpL,eqHpLpR, ringPhase;
    private final float[] combFxBuf=new float[2048*2]; private int combFxPos;
    private volatile int audioBufBytes = 0;
    // WAV export capture
    private volatile long captureStartAt=-1, captureEndAt=-1;
    private java.io.File captureFile; private java.io.ByteArrayOutputStream captureBuf;
    public void startCapture(int bars, java.io.File out){
        captureFile=out; captureBuf=new java.io.ByteArrayOutputStream();
        long bar=(long)(SR*60.0/bpm*4);
        captureStartAt=playing?nextBar(samplePos):samplePos;
        captureEndAt=captureStartAt+bar*bars;
        if(!playing) setPlaying(true);
    }
    public boolean capturing(){ return captureEndAt>0; }
    public boolean[] loopState(){ return loopOn.clone(); }
    public void restoreLoops(boolean[] on){
        stopAllLoops();
        for(int i=0;i<16;i++) loopOn[i]=on[i];
        startArmedLoops(); // parado: fica armado e entra no próximo Play
    }
    private boolean loopPendingOrActive(int pad){
        if(loopVoices[pad]!=null&&loopVoices[pad].active) return true;
        for(QueuedHit q:queue) if(q.isLoopToggle&&q.pad==pad) return true;
        return false;
    }
    private void queueLoopVoice(int pad){
        if(bankB[pad]==null||loopPendingOrActive(pad)) return;
        QueuedHit q=new QueuedHit(); q.pad=pad; q.bank=1; q.vel=0.9f;
        q.sound=bankB[pad]; q.isLoopToggle=true;
        q.atSample=playing?nextBar(samplePos):samplePos;
        queue.add(q);
        if(listener!=null) listener.onPadFlash(pad,true);
    }
    /** Loops ligados persistem: trocar de kit/preset ou navegar de tela não
     *  desliga loop nenhum. Só STOP, desligar o pad no Banco B ou carregar
     *  projeto com outro estado apaga. Parado, o loop fica armado. */
    public void startArmedLoops(){
        if(!playing||pausedAll) return;
        for(int i=0;i<16;i++) if(loopOn[i]) queueLoopVoice(i);
    }
    /** Troca de banco/kit: mata as vozes dos loops antigos mas MANTÉM quais
     *  pads estavam ligados; resumeLoopsAfterBankSwap religa com o som novo. */
    public void suspendLoopsForBankSwap(){
        queue.removeIf(q->q.isLoopToggle);
        for(int i=0;i<16;i++) if(loopVoices[i]!=null) loopVoices[i].active=false;
    }
    public void resumeLoopsAfterBankSwap(){ startArmedLoops(); }
    /** Sample do loop trocado com ele ligado: reinicia com o som novo
     *  (antes o toggle desligava o loop sem avisar). */
    public void restartLoopIfOn(int pad){
        if(!loopOn[pad]) return;
        queue.removeIf(q->q.isLoopToggle&&q.pad==pad);
        if(loopVoices[pad]!=null) loopVoices[pad].active=false;
        if(playing&&!pausedAll) queueLoopVoice(pad);
    }
    public float audioLatencyMs(){ return audioBufBytes/4f/SR*1000f + 128f/SR*1000f; }

    // DSP state
    /** Insert de um pad: filtro/crush/chop/flanger com estado proprio.
     *  Buffers de chop/flanger nascem sob demanda (so pad que usa paga). */
    static class PadBus{
        float lpL,lpR,hpL,hpR,prevInL,prevInR;          // filtro DJ
        float crushHoldL,crushHoldR; int crushCount;    // crush
        float[] chopBuf; int chopPos; long chopStart=-1; // chop: fatia congelada
        long chopPhase0; int captured; // amostras ja capturadas (pre-roll da fatia)
        boolean chopArmed=true; // STOP desarma; proximo hit do pad rearma
        float[] flBuf; int flPos; double flPhase;        // flanger
    }
    private final PadBus[][] buses=new PadBus[4][16];
    { for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++) buses[b][pd]=new PadBus(); }
    private final float[][][] busBuf=new float[4][16][128*2];
    private final boolean[][] busTouched=new boolean[4][16];
    // Retornos compartilhados: delay (3/4 de batida) e reverb Schroeder.
    // Entrada = soma dos sends dos pads; cauda toca mesmo com pad mudo.
    private final float[] delayBuf = new float[SR*2*2]; private int delayPos;
    private final float[][] combBuf = new float[8][]; private final int[] combPos=new int[8]; private final float[] combFilt=new float[8];
    private final float[][] apBuf = new float[4][]; private final int[] apPos=new int[4];

    public Engine() {
        for (int i=0;i<voices.length;i++) voices[i]=new Voice();
        for (int p=0;p<16;p++) for (int st=0;st<STEPS;st++) patternVel[p][st]=0.9f;
        int[] combLen={1116,1188,1277,1356,1422,1491,1557,1617};
        for(int i=0;i<8;i++) combBuf[i]=new float[combLen[i]];
        int[] apLen={556,441,341,225};
        for(int i=0;i<4;i++) apBuf[i]=new float[apLen[i]];
    }

    public void start() {
        if (running) return;
        int min = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) min = 4096;
        // try low-latency small buffer first, fall back to bigger/default modes
        int[] bufs = {min, Math.max(min*2, 4096), Math.max(min*4, 16384)}; // smallest first: latency
        int[] modes = {AudioTrack.PERFORMANCE_MODE_LOW_LATENCY,
                       AudioTrack.PERFORMANCE_MODE_LOW_LATENCY,
                       AudioTrack.PERFORMANCE_MODE_NONE};
        RuntimeException last = null;
        for (int i = 0; i < bufs.length; i++) {
            try {
                AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(SR)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setBufferSizeInBytes(bufs[i])
                    .setPerformanceMode(modes[i])
                    .setTransferMode(AudioTrack.MODE_STREAM).build();
                if (t.getState() != AudioTrack.STATE_INITIALIZED) {
                    t.release(); last = new IllegalStateException("AudioTrack não inicializou");
                    continue;
                }
                track = t; audioBufBytes = bufs[i];
                try{ track.setBufferSizeInFrames(Math.max(128, bufs[i]/4)); }catch(Exception ignored){}
                track.play(); running = true;
                thread = new Thread(this::renderLoop, "audio");
                thread.setPriority(Thread.MAX_PRIORITY); thread.start();
                return;
            } catch (RuntimeException e) { last = e; }
        }
        if (last != null) throw last;
    }
    public void stop() { running=false; if(track!=null){try{track.stop();track.release();}catch(Exception ignored){}} }

    /** Trim leading/trailing silence (threshold vs peak) and bake a short
     *  crossfade at the seam so loops have no audible gap/click. */
    public static Sound prepareLoop(Sound s){
        if(s==null) return null;
        // Loop já no compasso exato (BPM nativo conhecido): NÃO trima.
        // Trimar a cauda encurtava o compasso e o rate-fit esticava o groove.
        if(s.nativeBpm>0){
            double barFrames=SR*240.0/s.nativeBpm;
            long bars=Math.round(s.frames()/barFrames);
            if(bars>=1&&Math.abs(s.frames()-bars*barFrames)<barFrames*0.02)
                return s;
        }
        int ch=s.channels, frames=s.frames(); if(frames<1024) return s;
        float thr=0.00316f; // -50dBFS
        int start=0,end=frames-1;
        if(autoTrim){
            while(start<frames && frameAmp(s,start)<thr) start++;
            while(end>start && frameAmp(s,end)<thr) end--;
            int guard=SR*2/1000; // mantem 2ms de cabeca/cauda
            start=Math.max(0,start-guard); end=Math.min(frames-1,end+guard);
            if(start>=end){ start=0; end=frames-1; }
        }
        int len=end-start+1;
        float[] d=new float[len*ch];
        System.arraycopy(s.data,(s.offset()+start)*ch,d,0,len*ch);
        // seam crossfade 8ms: blend tail into head, then drop tail
        int xf=Math.min(SR*8/1000, len/4);
        if(xf>16){
            for(int i=0;i<xf;i++){
                float f=(float)i/xf;
                for(int c=0;c<ch;c++){
                    float head=d[i*ch+c], tail=d[(len-xf+i)*ch+c];
                    d[i*ch+c]=head*f+tail*(1-f);
                }
            }
            float[] d2=new float[(len-xf)*ch];
            System.arraycopy(d,0,d2,0,d2.length); d=d2;
        }
        Sound out=new Sound(d,ch,s.name); out.nativeBpm=s.nativeBpm;
        out.trimHeadMs=s.trimHeadMs+start*1000f/SR;
        out.trimTailMs=s.trimTailMs+(frames-1-end)*1000f/SR;
        out.gainDb=s.gainDb;
        return out;
    }
    private static float frameAmp(Sound s,int f){ // f relativo a janela
        int base=(s.offset()+f)*s.channels;
        float m=0; for(int c=0;c<s.channels;c++) m=Math.max(m,Math.abs(s.data[base+c]));
        return m;
    }
    public Sound[] currentSounds() { return currentBank==0?bankA:currentBank==1?bankB:currentBank==2?bankC:bankD; }

    private long nextGrid(long from, int div) {
        double stepDur = SR * 60.0 / bpm / (div/4.0);
        long idx = (long)Math.floor(from / stepDur) + 1;
        double t = idx * stepDur;
        if (div==16 && (idx % 2 == 1)) t += stepDur * swing;
        return (long)t;
    }
    private long nextBar(long from) {
        double bar = SR * 60.0 / bpm * 4;
        return (long)((Math.floor(from/bar)+1)*bar);
    }

    /** Pad hit from touch/MIDI. pad 0..15 (PAD1..PAD16). */
    public void hit(int pad, float vel) { hit(pad, vel, 0f); }
    /** ageMs = estimated transport delay (BLE jitter excess / USB ts age).
     *  Quantize from when the hit was PLAYED, not when it arrived: a hit that
     *  was on the grid but arrived late fires now instead of next step. */
    public void hit(int pad, float vel, float ageMs) {
        if(pausedAll) return; // congelado: hit nao entra na fila pra nao disparar em rajada ao continuar
        float rawVel=vel;
        vel=velNorm(vel); // hardware, tela, repeat: FULL LEVEL ou curva audivel
        ageMs=Math.max(0,Math.min(25f,ageMs)); // jitter estimate can saturate; never shift >25ms
        if (liveMode && currentBank==0) { // grava Banco A; Banco B/C/D tocam normal mesmo com loop ao vivo
            Sound s = bankA[pad]; if (s==null) return;
            QueuedHit q = new QueuedHit(); q.pad=pad; q.bank=0; q.vel=vel; q.sound=s;
            // grava a velocity "como tocada" (FULL=127; senao crua, a curva
            // reaplica no playback sem dobrar)
            if (liveRecording && playing && !countInActive)
                recordLive(pad,fullVelocity?1f:rawVel,s,ageMs);
            q.atSample = samplePos; queue.add(q);
            if (listener!=null) listener.onPadFlash(pad,false);
            return;
        }
        Sound s = currentSounds()[pad]; if (s==null) return;
        if (currentBank==1) { toggleLoop(pad, vel); return; }
        QueuedHit q = new QueuedHit(); q.pad=pad; q.bank=currentBank; q.vel=vel; q.sound=s;
        if (playing && quantize>0) {
            long playedAt = samplePos - (long)(ageMs*SR/1000f);
            q.atSample = nextGrid(playedAt, quantize);
            if (q.atSample < samplePos) q.atSample = samplePos; // late but on-grid: now
            if (listener!=null) listener.onPadFlash(pad, q.atSample>samplePos);
        } else q.atSample = samplePos;
        queue.add(q);
        if (recording && playing) {
            int st = (int)Math.round(((q.atSample % (long)(SR*60.0/bpm*4)) / (SR*60.0/bpm/8.0))) % STEPS;
            if (currentBank==0) pattern[pad][st] = true;
        }
        if (noteRepeat && playing) {
            int div=repeatDiv; int count=Math.max(1,div/2); // ~2 beats of repeats
            for (int i=1;i<count;i++){ QueuedHit r=new QueuedHit(); r.pad=pad;r.bank=currentBank;r.vel=vel;r.sound=s;
                r.atSample = nextGrid(samplePos + (long)(i*SR*60.0/bpm/(div/4.0))-1, div); queue.add(r); }
        }
    }
    public void toggleLoop(int pad, float vel) { if(pausedAll) return; vel=velNorm(vel);
        Sound s = bankB[pad]; if (s==null) return;
        if (loopOn[pad]) { loopOn[pad]=false; if(loopVoices[pad]!=null) loopVoices[pad].active=false; if(listener!=null)listener.onPadFlash(pad,false); return; }
        loopOn[pad]=true;
        queueLoopVoice(pad);
    }
    public boolean isLoopOn(int p){return loopOn[p];}
    /** Audition a bank-A sound now (step screen track select). */
    public void audition(int pad){
        if(pausedAll) return;
        Sound s=bankA[pad]; if(s==null)return;
        QueuedHit q=new QueuedHit();q.pad=pad;q.bank=0;q.vel=velNorm(0.9f);q.sound=s;q.atSample=samplePos;queue.add(q);
        if(listener!=null)listener.onPadFlash(pad,false);
    }
    /** Toca o pad de qualquer banco uma vez (botao Ouvir da tela de EQ);
     *  loop do Banco B toca como one-shot, sem ligar/desligar o loop. */
    public void auditionPad(int bank,int pad){ auditionPad(bank,pad,0.9f); }
    /** Audition imediata com velocity (tela do sampler: fatia toca na
     *  hora, sem quantize e sem ligar/desligar loop do Banco B). */
    public void auditionPad(int bank,int pad,float vel){
        if(pausedAll||bank<0||bank>3) return;
        Sound s=(bank==0?bankA:bank==1?bankB:bank==2?bankC:bankD)[pad];
        if(s==null) return;
        QueuedHit q=new QueuedHit(); q.pad=pad; q.bank=bank; q.vel=velNorm(vel);
        q.sound=s; q.atSample=samplePos; queue.add(q);
        if(listener!=null) listener.onPadFlash(pad,false);
    }
    /** Preview any sound now (sample picker audition), bypassing banks/quantize.
     *  Novo preview PARA o anterior (loop online nao fica tocando por cima). */
    public void previewSound(Sound s){
        if(s==null||pausedAll)return;
        stopPreview();
        QueuedHit q=new QueuedHit();q.pad=0;q.vel=previewVol;q.sound=s;q.atSample=samplePos;q.isPreview=true;queue.add(q);
    }
    /** Para preview/audition imediatamente (vozes + fila). Nao mexe em pads/loops/sequencia. */
    public void stopPreview(){
        for(Voice v:voices) if(v!=null&&v.active&&v.isPreview) v.active=false;
        queue.removeIf(q->q.isPreview);
    }
    public boolean previewPlaying(){
        for(Voice v:voices) if(v!=null&&v.active&&v.isPreview) return true;
        for(QueuedHit q:queue) if(q.isPreview) return true;
        return false;
    }
    public void stopAllLoops(){
        queue.removeIf(q->q.isLoopToggle);
        for(int i=0;i<16;i++){loopOn[i]=false; if(loopVoices[i]!=null)loopVoices[i].active=false;}
    }

    /** 2x no Pause: pausa/continua TODOS os sons (vozes, loops, sequencia, fila).
     *  O render congela sem avancar samplePos, entao continua do mesmo ponto. */
    public boolean togglePauseAll(){ pausedAll=!pausedAll; return pausedAll; }
    public void resumeAll(){ pausedAll=false; }

    /** MPC STOP: para transporte, desliga REC/Overdub, volta pro compasso 1. */
    public void stopTransport(){
        pausedAll=false;
        // STOP cala a cauda do chop de todos os pads (o valor do knob fica;
        // tocar o pad de novo volta a picotar). Sem isso um pad com chop
        // ligado repete a fatia pra sempre, mesmo fora do transporte.
        for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++){
            buses[b][pd].chopStart=-1; buses[b][pd].chopArmed=false; }
        playing=false; liveRecording=false; countInActive=false; countInSteps=0;
        liveBar=loopStartEff()/STEPS; step=loopStartEff()%STEPS;
        curAbs32=loopStartEff(); loopJumpPending=false; syncPatternFromLive();
    }
    public void setPlaying(boolean p){
        if(p) pausedAll=false; // Play sempre retoma o som congelado
        playing=p;
        if(p){ liveBar=loopStartEff()/STEPS; step=loopStartEff()%STEPS;
            curAbs32=loopStartEff(); loopJumpPending=false;
            nextStepSample=samplePos+1024;
            curStepStartSample=nextStepSample; curStepEndSample=nextStepSample+1;
            loopStartSample=nextStepSample;
            if(liveMode){ countInSteps=0; countInActive=false; syncPatternFromLive(); }
            startArmedLoops(); }
    }

    // ---- filtro rapido do sampler (v2.40) ----
    public static final int PROC_CENTER=1, PROC_HP=2;
    /** High-pass de 180 Hz, 2 estagios one-pole (~12 dB/oitava):
     *  alpha = RC/(RC+dt), RC=1/(2*pi*180), dt=1/48000. */
    static final float HP_ALPHA=0.9770f;
    /** Aplica o filtro rapido num frame estereo (lr[0],lr[1] entram e
     *  saem processados; st = estado do HP da voz, 8 floats).
     *  CENTRO: sai so o lado, (L-R)/2 nos dois canais — o que esta
     *  igual nos dois (voz/baixo/kick/snare centrados) cancela; o que
     *  esta aberto (reverb, coro, sample estereo) fica. Mono: L==R,
     *  nao tem lado, o centro nao tira nada (quem chama avisa).
     *  HP: corta o grave abaixo de ~180 Hz — tira o fundamental do
     *  baixo/kick, mas nao separa baixo de outro grave na mesma faixa. */
    static void applySliceProc(int mask,float[] lr,float[] st){
        float l=lr[0], r=lr[1];
        if((mask&PROC_CENTER)!=0){ float side=(l-r)*0.5f; l=side; r=side; }
        if((mask&PROC_HP)!=0){
            float y=HP_ALPHA*(st[1]+l-st[0]); st[0]=l; st[1]=y;
            float y2=HP_ALPHA*(st[3]+y-st[2]); st[2]=y; st[3]=y2; l=y2;
            y=HP_ALPHA*(st[5]+r-st[4]); st[4]=r; st[5]=y;
            y2=HP_ALPHA*(st[7]+y-st[6]); st[6]=y; st[7]=y2; r=y2;
        }
        lr[0]=l; lr[1]=r;
    }

    private void startVoice(QueuedHit q){
        int row=q.pad/4;
        if(rowMute[row] || (soloRow>=0 && soloRow!=row)) return;
        if(q.fromSeq){ // track mute/solo (MPC): só cala playback da sequência, pad ao vivo continua audível
            if(padMute[q.pad]) return;
            boolean anySolo=false; for(boolean b:padSolo) if(b){anySolo=true;break;}
            if(anySolo && !padSolo[q.pad]) return;
        }
        // Mono por pad: corta so a voz anterior do mesmo pad/banco (fade
        // curto anti-clique); outros pads, loops do Banco B e preview intactos.
        if(retriggerSamePad && !q.isPreview && !q.isLoopToggle && q.bank>=0){
            for(Voice v:voices)
                if(v.active && !v.loop && !v.isPreview && v.pad==q.pad && v.bank==q.bank && v.fade==0)
                    v.fade=144; // ~3ms a 48kHz
        }
        Voice slot=null;
        for (Voice v: voices) if(!v.active){ slot=v; break; }
        if(slot==null){ // pool cheio de fades: rouba o fade mais perto do fim
            for (Voice v: voices) if(v.fade>0 && (slot==null || v.fade<slot.fade)) slot=v;
        }
        if(slot!=null){ Voice v=slot;
            if(q.bank>=0&&q.bank<4) buses[q.bank][q.pad].chopArmed=true;
            v.s=q.sound; v.pad=q.pad; v.bank=q.bank; v.loop=q.isLoopToggle; v.isPreview=q.isPreview; v.active=true; v.fade=0;
            java.util.Arrays.fill(v.eqState,0f);
            java.util.Arrays.fill(v.hpState,0f);
            v.gain=(0.25f+0.75f*q.vel); // volume de fileira/loop aplicado ao vivo no render
            if(q.isLoopToggle){ v.pos=q.sound.offset(); v.endPos=0; }
            else {
                int off=q.sound.offset(), len=q.sound.frames();
                if(q.sound.startFrame>0||q.sound.endFrame>=0){
                    // fatia do sampler: a janela E o corte; a janela
                    // NiFox sampleStart/sampleLength nao recorta por dentro
                    v.pos=off; v.endPos=off+len;
                }else{ // NiFox sampleStart/sampleLength chop window
                    v.pos=sampleStart*len;
                    v.endPos=Math.min(len, v.pos+sampleLength*len);
                }
            }
            v.rate=1.0;
            if(q.isLoopToggle){
                // fit loop to exact whole bars at current BPM
                double barNow=SR*60.0/bpm*4;
                double bars;
                if(q.sound.nativeBpm>0){
                    bars=Math.max(1,Math.round(q.sound.frames()/(SR*60.0/q.sound.nativeBpm*4)));
                } else { // unknown native bpm: bars (1/2/4) with rate closest to 1
                    bars=1; double best=1e9;
                    for(double cand:new double[]{1,2,4}){
                        double r=q.sound.frames()/(barNow*cand);
                        if(Math.abs(Math.log(r))<best){best=Math.abs(Math.log(r));bars=cand;}
                    }
                }
                v.rate=q.sound.frames()/(barNow*bars);
                loopVoices[q.pad]=v;
            }
            if(listener!=null) listener.onPadFlash(q.pad,false);
            return;
        }
    }

    static void writeWavHeader(java.io.OutputStream os,int dataLen) throws java.io.IOException{
        java.io.DataOutputStream d=new java.io.DataOutputStream(os);
        d.writeBytes("RIFF"); d.writeInt(Integer.reverseBytes(36+dataLen)); d.writeBytes("WAVEfmt ");
        d.writeInt(Integer.reverseBytes(16)); d.writeShort(Short.reverseBytes((short)1));
        d.writeShort(Short.reverseBytes((short)2)); d.writeInt(Integer.reverseBytes(SR));
        d.writeInt(Integer.reverseBytes(SR*4)); d.writeShort(Short.reverseBytes((short)4));
        d.writeShort(Short.reverseBytes((short)16)); d.writeBytes("data");
        d.writeInt(Integer.reverseBytes(dataLen)); d.flush();
    }
    private void renderLoop(){
        try{ renderLoopInner(); }
        catch(Throwable e){ android.util.Log.e("SMCPad","audio thread",e); running=false; }
    }
    private void renderLoopInner(){
        short[] out=new short[128*2];
        float[] mix=new float[128*2];
        float[] dlySend=new float[128*2], revSend=new float[128];
        float[] procTmp=new float[2]; // filtro rapido do sampler, sem alocar por amostra
        while(running){
            int frames=128;
            if(pausedAll){ // silencio sem avancar samplePos: vozes/loops/sequencia/fila congelados
                java.util.Arrays.fill(out,(short)0);
                track.write(out,0,frames*2);
                continue;
            }
            // Suaviza o FX de todos os pads rumo ao alvo (giro de encoder
            // nunca pula audivel) e zera os buses deste bloco.
            for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++){
                float[] sm=padFxSm[b][pd], tg=padFx[b][pd];
                for(int k=0;k<8;k++) sm[k]+=(tg[k]-sm[k])*0.35f;
                java.util.Arrays.fill(busBuf[b][pd],0f);
                busTouched[b][pd]=false;
            }
            pressureSm+=(pressure-pressureSm)*0.3f;
            java.util.Arrays.fill(mix,0f); // mix = seco (preview/metro) + buses
            for(int i=0;i<frames;i++){
                long now=samplePos+i;
                // sequencer
                if(playing && now>=nextStepSample){
                    double stepDur=SR*60.0/bpm/8.0; // passo de 1/32 (v2.36)
                    if(liveMode && countInActive){
                        if(metronome && step%8==0){
                            QueuedHit q=new QueuedHit();q.pad=0;q.vel=metroVol;
                            q.sound=click(step==0);q.atSample=now;queue.add(q);
                        }
                        countInSteps--;
                    } else if(liveMode){
                        for(int p=0;p<16;p++) if(livePattern[liveBar][p][step]){
                            Sound snd=livePadSound[p]!=null?livePadSound[p]:bankA[p];
                            if(snd==null)continue;
                            QueuedHit q=new QueuedHit();q.pad=p;q.bank=0;q.vel=velCurve(liveVel[liveBar][p][step]); // velocity guardada, sempre
                            q.sound=snd;q.fromSeq=true;q.atSample=now+(long)(liveOffset[liveBar][p][step]*stepDur);
                            queue.add(q);
                        }
                    } else {
                        for(int p=0;p<16;p++) if(pattern[p][step] && bankA[p]!=null){
                            QueuedHit q=new QueuedHit();q.pad=p;q.bank=0;q.vel=velCurve(patternVel[p][step]);q.sound=bankA[p];q.fromSeq=true;q.atSample=now;queue.add(q);
                        }
                    }
                    if(listener!=null) listener.onStep(step);
                    int prevStep=step;
                    int firedAbs=liveMode?liveBar*STEPS+step:step;
                    curAbs32=firedAbs; curStepStartSample=now;
                    // swing: semicolcheia impar atrasa; os dois 32 avos dela
                    // esticam/encolhem juntos (duracao 1+swing,1+swing,
                    // 1-swing,1-swing por grupo de 4) — mesmo desenho de antes
                    nextStepSample=now+(long)(stepDur*((prevStep%4)<2?1+swing:1-swing));
                    curStepEndSample=nextStepSample;
                    if(liveMode && countInActive && countInSteps==0){
                        // contagem acabou: grava/toca a partir do inicio do brace
                        countInActive=false; liveRecording=true;
                        liveBar=loopStartEff()/STEPS; step=loopStartEff()%STEPS;
                        loopStartSample=nextStepSample;
                        syncPatternFromLive();
                    } else if(liveMode && !countInActive){
                        int nextAbs=firedAbs+1; boolean wrapped=false;
                        if(loopJumpPending||nextAbs>=loopEndEff()
                                ||nextAbs<loopStartEff()){
                            nextAbs=loopStartEff(); wrapped=true;
                            loopJumpPending=false;
                        }
                        int nextBar=nextAbs/STEPS;
                        boolean barChanged=nextBar!=liveBar;
                        liveBar=nextBar; step=nextAbs%STEPS;
                        if(wrapped){
                            loopStartSample=nextStepSample;
                            if(liveRecording && layerDirty){
                                pushLiveUndo(); layerDirty=false; // próxima camada
                            }
                        }
                        if(barChanged) syncPatternFromLive();
                    } else if(liveMode){ // contagem rolando: avanca dentro dela
                        int nextAbs=firedAbs+1;
                        if(nextAbs>=loopStartEff()+STEPS) nextAbs=loopStartEff();
                        liveBar=nextAbs/STEPS; step=nextAbs%STEPS;
                    } else {
                        step=(step+1)%STEPS;
                    }
                }
                // queued hits
                for(java.util.Iterator<QueuedHit> it=queue.iterator();it.hasNext();){
                    QueuedHit q=it.next();
                    if(q.atSample<=now){ it.remove(); startVoice(q); }
                }
                float l=0,r=0; // so preview/metronomo (secos, fora dos buses)
                for(Voice v:voices){
                    if(!v.active) continue;
                    int idx=(int)v.pos;
                    int winOff=v.s.offset(), winLen=v.s.frames(), winEnd=winOff+winLen;
                    if(idx>=winEnd || (v.endPos>0 && v.pos>=v.endPos)){
                        if(v.loop&&winLen>0){v.pos-=winLen;idx=Math.max(winOff,(int)v.pos);} else {v.active=false;continue;} }
                    float g=v.gain;
                    if(v.s.edgeFadeFrames>0){ // anti-clique so na borda da fatia
                        double rel=v.pos-winOff, rem=winEnd-v.pos;
                        if(rel<v.s.edgeFadeFrames) g*=(float)Math.max(0,rel/v.s.edgeFadeFrames);
                        if(rem<v.s.edgeFadeFrames) g*=(float)Math.max(0,rem/v.s.edgeFadeFrames);
                    }
                    if(!v.isPreview&&v.bank>=0&&v.bank<4) g*=padVol[v.bank][v.pad];
                    if(v.fade>0){ g*=v.fade/144f; if(--v.fade<=0) v.active=false; }
                    float vl,vr;
                    if(v.s.channels==1){ vl=vr=v.s.data[idx]*g; }
                    else { vl=v.s.data[idx*2]*g; vr=v.s.data[idx*2+1]*g; }
                    // tirar voz (centro) / baixo (HP), ao vivo. Mono nao
                    // tem centro: sem esse corte, L==R viraria silencio.
                    int procMask=v.s.channels==1?v.s.sliceProc&~PROC_CENTER:v.s.sliceProc;
                    if(procMask!=0){
                        procTmp[0]=vl; procTmp[1]=vr;
                        applySliceProc(procMask,procTmp,v.hpState);
                        vl=procTmp[0]; vr=procTmp[1];
                    }
                    // EQ do pad (biquads por voz; preview/metronomo fora)
                    if(!v.isPreview&&v.bank>=0&&v.bank<4){
                        EqCoef ec=eqCoef[v.bank][v.pad];
                        if(ec!=null&&ec.any){
                            for(int bd=0;bd<EQ_BANDS;bd++){
                                if(!ec.bandOn[bd]) continue;
                                float[] k=ec.c[bd]; int o=bd*8;
                                float y0=k[0]*vl+k[1]*v.eqState[o]+k[2]*v.eqState[o+1]
                                        -k[3]*v.eqState[o+2]-k[4]*v.eqState[o+3];
                                v.eqState[o+1]=v.eqState[o]; v.eqState[o]=vl;
                                v.eqState[o+3]=v.eqState[o+2]; v.eqState[o+2]=y0; vl=y0;
                                float y1=k[0]*vr+k[1]*v.eqState[o+4]+k[2]*v.eqState[o+5]
                                        -k[3]*v.eqState[o+6]-k[4]*v.eqState[o+7];
                                v.eqState[o+5]=v.eqState[o+4]; v.eqState[o+4]=vr;
                                v.eqState[o+7]=v.eqState[o+6]; v.eqState[o+6]=y1; vr=y1;
                            }
                        }
                    }
                    // Pitch e DO PAD da voz: one-shot dobra ao vivo; loop
                    // do Banco B multiplica o rate de encaixe (sai do
                    // compasso de proposito, igual pitch de loop em DAW
                    // sem warp). Preview/metro: pitch 1.
                    double pr=1.0;
                    if(!v.isPreview&&v.bank>=0&&v.bank<4){
                        float pv=padFxSm[v.bank][v.pad][4];
                        if(Math.abs(pv-0.5f)>0.001f)
                            pr=Math.pow(2.0,(pv-0.5)*24.0/12.0);
                        float[] bb=busBuf[v.bank][v.pad];
                        bb[i*2]+=vl; bb[i*2+1]+=vr;
                        busTouched[v.bank][v.pad]=true;
                    }else{ l+=vl; r+=vr; }
                    v.pos += v.loop ? v.rate*pr : pr;
                }
                mix[i*2]=l; mix[i*2+1]=r;
            }
            // ---- insert + sends por pad ----
            // So processa bus com voz neste bloco ou com cauda de chop
            // viva (fatia repetindo depois do hit, ate zerar o knob do
            // pad ou apertar STOP). Pressao (aftertouch) performa o
            // filtro/chop do pad SELECIONADO.
            java.util.Arrays.fill(dlySend,0f);
            java.util.Arrays.fill(revSend,0f);
            for(int b=0;b<4;b++)for(int pd=0;pd<16;pd++){
                float[] fxv=padFxSm[b][pd];
                float filtEff=fxv[0], chopEff=fxv[3];
                if(b==selectedBank&&pd==selectedPad){
                    if(pressureMode==0&&filtEff<0.5f)
                        filtEff=filtEff+pressureSm*(0.5f-filtEff); // apertar abre
                    if(pressureMode==1) chopEff=Math.max(chopEff,pressureSm*0.85f);
                }
                PadBus bus=buses[b][pd];
                boolean chopTail=chopEff>0.03f&&bus.chopBuf!=null&&bus.chopStart>=0;
                if(!busTouched[b][pd]&&!chopTail){
                    if(chopEff<=0.03f) bus.chopStart=-1;
                    continue;
                }
                float[] bb=busBuf[b][pd];
                float crush=fxv[5], flang=fxv[7];
                int chopLen=0;
                // Buffer de captura nasce no primeiro som do pad (0,75s
                // estereo) e grava o bus seco enquanto o chop esta
                // desligado: quando o knob sobe, a fatia e o ultimo
                // trecho que o pad tocou, sem buraco de silencio.
                if(busTouched[b][pd]&&bus.chopBuf==null)
                    bus.chopBuf=new float[SR*3/4*2];
                if(chopEff>0.03f){
                    int div=chopEff<0.25f?4:chopEff<0.5f?8:chopEff<0.75f?16:32;
                    chopLen=Math.max(1,(int)(SR*60.0/bpm/(div/4.0)));
                    // Ativa so com pre-roll suficiente; senao o hit toca
                    // seco capturando e o stutter entra na sequencia
                    // (primeiro hit com chop ja ligado nao vira silencio).
                    if(bus.chopStart<0&&bus.chopArmed&&bus.chopBuf!=null&&bus.captured>=chopLen){
                        int bf=SR*3/4;
                        bus.chopStart=((bus.chopPos-chopLen)%bf+bf)%bf;
                        bus.chopPhase0=samplePos;
                    }
                }else bus.chopStart=-1;
                if(flang>0.02f&&bus.flBuf==null) bus.flBuf=new float[4096*2];
                for(int i=0;i<frames;i++){
                    float l=bb[i*2], r=bb[i*2+1];
                    // crush (insert do pad)
                    if(crush>0.01f){
                        int hold=1+(int)(crush*crush*40);
                        float bits=16-crush*12; float q=(float)Math.pow(2,bits);
                        if(bus.crushCount++>=hold){ bus.crushCount=0;
                            bus.crushHoldL=(float)(Math.round(l*q)/q);
                            bus.crushHoldR=(float)(Math.round(r*q)/q); }
                        float drive=1+crush*3;
                        l=(float)Math.tanh(bus.crushHoldL*drive);
                        r=(float)Math.tanh(bus.crushHoldR*drive);
                    }
                    // filtro DJ (insert do pad)
                    if(filtEff<0.48f){ float c=djLpCoeff(filtEff);
                        bus.lpL+=c*(l-bus.lpL); bus.lpR+=c*(r-bus.lpR);
                        l=bus.lpL; r=bus.lpR; }
                    else if(filtEff>0.52f){ float c=djHpCoeff(filtEff);
                        bus.hpL=c*(bus.hpL+l-bus.prevInL);
                        bus.hpR=c*(bus.hpR+r-bus.prevInR);
                        bus.prevInL=l; bus.prevInR=r; l=bus.hpL; r=bus.hpR; }
                    else { bus.lpL=l; bus.lpR=r; bus.prevInL=l; bus.prevInR=r; }
                    // chop/stutter (insert do pad): fatia congelada
                    // repetindo (beat repeat); captura pausa enquanto
                    // repete, entao a cauda nao apodrece pra silencio.
                    // Zerar o knob do pad ou STOP encerra.
                    if(bus.chopBuf!=null){
                        if(chopEff>0.03f&&bus.chopStart>=0){
                            int rel=(int)((samplePos+i-bus.chopPhase0)%chopLen);
                            int src=(int)((bus.chopStart+rel)%(SR*3/4));
                            l=bus.chopBuf[src*2]; r=bus.chopBuf[src*2+1];
                        }else{
                            bus.chopBuf[bus.chopPos*2]=l;
                            bus.chopBuf[bus.chopPos*2+1]=r;
                            bus.chopPos=(bus.chopPos+1)%(SR*3/4);
                            if(bus.captured<SR*3/4) bus.captured++;
                        }
                    }
                    // flanger (insert do pad)
                    if(bus.flBuf!=null){
                        bus.flBuf[bus.flPos*2]=l; bus.flBuf[bus.flPos*2+1]=r;
                        if(flang>0.02f){
                            bus.flPhase+=2*Math.PI*0.25/SR;
                            int off=(int)(120+100*Math.sin(bus.flPhase));
                            int src=(bus.flPos-off+4096)%4096;
                            l+=bus.flBuf[src*2]*flang*0.7f;
                            r+=bus.flBuf[src*2+1]*flang*0.7f;
                        }
                        bus.flPos=(bus.flPos+1)%4096;
                    }
                    mix[i*2]+=l; mix[i*2+1]+=r;
                    // sends: quanto DESTE pad entra no retorno compartilhado
                    if(fxv[2]>0.005f){ dlySend[i*2]+=l*fxv[2]; dlySend[i*2+1]+=r*fxv[2]; }
                    if(fxv[1]>0.005f) revSend[i]+=(l+r)*0.5f*fxv[1];
                }
            }
            // ---- master: legado NiFox + retornos compartilhados ----
            for(int i=0;i<frames;i++){
                float l=mix[i*2], r=mix[i*2+1];
                // NiFox EQ: low/high split gains (legado do preset, master)
                if(eqLowGain!=1f||eqHighGain!=1f){
                    eqLpL+=eqLowFreq*(l-eqLpL); eqLpR+=eqLowFreq*(r-eqLpR);
                    eqHpLpL+=eqHighFreq*(l-eqHpLpL); eqHpLpR+=eqHighFreq*(r-eqHpLpR);
                    l=eqLpL*eqLowGain+(l-eqHpLpL)*eqHighGain+(eqHpLpL-eqLpL);
                    r=eqLpR*eqLowGain+(r-eqHpLpR)*eqHighGain+(eqHpLpR-eqLpR);
                }
                // Delay compartilhado (3/4 de batida): entrada = soma dos
                // sends dos pads; feedback/retorno fixos do aparelho, o
                // knob de cada pad controla quanto dele entra. Roda
                // sempre pra cauda nao cortar quando o send zera.
                int dLen=(int)(SR*60.0/bpm*0.75)*2; if(dLen>delayBuf.length-2)dLen=delayBuf.length-2;
                int dRead=(delayPos-dLen+delayBuf.length)%delayBuf.length;
                delayBuf[delayPos]=dlySend[i*2]+delayBuf[dRead]*0.45f;
                delayBuf[delayPos+1]=dlySend[i*2+1]+delayBuf[dRead+1]*0.45f;
                l+=delayBuf[dRead]*0.8f; r+=delayBuf[dRead+1]*0.8f;
                delayPos=(delayPos+2)%delayBuf.length;
                // NiFox RING + COMB (legado do preset, master)
                if(ringAmt>0.01f){
                    ringPhase+=2*Math.PI*220/SR;
                    float rm=(float)Math.sin(ringPhase);
                    l=l*(1-ringAmt)+l*rm*ringAmt; r=r*(1-ringAmt)+r*rm*ringAmt;
                }
                combFxBuf[combFxPos*2]=l; combFxBuf[combFxPos*2+1]=r;
                if(combAmt>0.01f){
                    int src=(combFxPos-180+2048)%2048;
                    l+=combFxBuf[src*2]*combAmt*0.7f; r+=combFxBuf[src*2+1]*combAmt*0.7f;
                    combFxBuf[combFxPos*2]=l; combFxBuf[combFxPos*2+1]=r;
                }
                combFxPos=(combFxPos+1)%2048;
                // Reverb compartilhado (um quarto so): entrada = soma dos
                // sends; retorno fixo. Roda sempre pela cauda.
                {
                    float wet=0;
                    for(int c=0;c<8;c++){
                        float[] cb=combBuf[c]; int pp=combPos[c];
                        float y=cb[pp]; combFilt[c]=y*0.25f+combFilt[c]*0.75f;
                        cb[pp]=revSend[i]+combFilt[c]*0.84f;
                        combPos[c]=(pp+1)%cb.length; wet+=y;
                    }
                    wet*=0.125f;
                    for(int a=0;a<4;a++){
                        float[] ab=apBuf[a]; int pp=apPos[a];
                        float y=-wet+ab[pp]; ab[pp]=wet+ab[pp]*0.5f;
                        apPos[a]=(pp+1)%ab.length; wet=y;
                    }
                    l+=wet*0.9f; r+=wet*0.9f;
                }
                float mv=muted?0f:masterVol; l*=mv; r*=mv;
                out[i*2]=(short)(Math.max(-1,Math.min(1,l))*32767);
                out[i*2+1]=(short)(Math.max(-1,Math.min(1,r))*32767);
            }
            if(captureEndAt>0){
                for(int i=0;i<frames;i++){
                    long now=samplePos+i;
                    if(now>=captureStartAt&&now<captureEndAt){
                        captureBuf.write(out[i*2]&0xff); captureBuf.write((out[i*2]>>8)&0xff);
                        captureBuf.write(out[i*2+1]&0xff); captureBuf.write((out[i*2+1]>>8)&0xff);
                    }
                }
                if(samplePos+frames>=captureEndAt){
                    captureEndAt=-1;
                    final java.io.File f=captureFile; final byte[] pcm=captureBuf.toByteArray();
                    new Thread(()->{
                        boolean ok=true;
                        try(java.io.FileOutputStream fos=new java.io.FileOutputStream(f)){
                            writeWavHeader(fos,pcm.length); fos.write(pcm);
                        }catch(Exception e){ ok=false; }
                        if(listener!=null)listener.onCaptureDone(f,ok);
                    }).start();
                }
            }
            samplePos+=frames;
            track.write(out,0,frames*2);
        }
    }
}
