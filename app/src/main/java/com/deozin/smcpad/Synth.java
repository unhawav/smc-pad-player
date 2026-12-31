package com.deozin.smcpad;

/** Groove patterns prontos (opcional, "Patterns" na tela principal).
 *  Os kits sintetizados antigos sairam na v2.28: os kits embutidos agora
 *  sao samples CC0 (assets/kits/, ver tools/build_kits.py). */
public class Synth {
    /** Default groove patterns per kit (pad -> steps).
     *  kit: 0 trap, 1 funk/bounce, 2 boombap, 3 eletronico/house. */
    public static void groove(boolean[][] pat,int kit){
        for(int p=0;p<16;p++) for(int s=0;s<32;s++) pat[p][s]=false; // 32 passos/compasso (v2.36)
        // posicoes em 1/32 (semicolcheia antiga x2)
        int[] kick = kit==1? new int[]{0,6,12,16,22,28} : kit==2? new int[]{0,14,16} : new int[]{0,12,16,28};
        int[] snare= {8,24};
        for(int s:kick) pat[0][s]=true;
        for(int s:snare) pat[2][s]=true;
        for(int s=0;s<32;s+=4) pat[4][s]=true; // hat em colcheias
        if(kit==0){ pat[4][28]=true; pat[5][28]=true; }
        pat[8][0]=true; pat[8][12]=true; pat[10][16]=true; pat[11][28]=true;
        if(kit==1){ pat[3][24]=true; pat[6][4]=true; pat[6][20]=true; }
        if(kit==2){ pat[6][8]=true; pat[6][24]=true; }
    }

    // ---- Biblioteca boom bap (v2.40): SO kick (PAD1) + snare (PAD3) +
    // hihat (PAD5), nos lugares que casam; o resto ele incrementa.
    // Snare sempre nos tempos 2 e 4 (passos 8 e 24 de 32). Posicoes do
    // kick em semicolcheias (0..15), gravadas x2 na grade de 32.
    public static final String[] BB_NAMES={
        "Clássico","Balanço","Espaçado","Kick dobrado",
        "Sincopado","Arrastado","Corrido","Mínimo"};
    public static final String[] BB_DESC={
        "base reta pra montar em cima",
        "hat em semicolcheia, kick empurrando",
        "pouco kick, respiro pro sample",
        "kick repetindo antes do snare",
        "kick fora do tempo, hat cheio",
        "swing pesado + ghost de snare no fim",
        "hat correndo, kick sincopado",
        "só o esqueleto — incrementa tudo"};
    /** Swing sugerido de cada pattern (%), aplicado junto e dito no
     *  status; knob 6 no KNOB BANK B muda depois. BPM nao muda. */
    public static final int[] BB_SWING={56,60,57,55,59,62,58,54};
    private static final int[][] BB_KICK={
        {0,8,10},{0,7,8},{0,10},{0,3,8,11},
        {0,6,8,14},{0,8,14},{0,6,10},{0,8}};
    // hat: 0=colcheias, 1=semicolcheias, 2=colcheias com respiro, 3=tempos
    private static final int[] BB_HAT={0,1,2,0,1,0,1,3};

    /** Aplica o pattern boom bap idx em pat/vel (16 pads x 32 passos).
     *  merge=false: limpa o compasso antes (quem chama confirma antes se
     *  tinha hit). merge=true: mantem o que tinha e soma kick/snare/hat
     *  por cima (velocity fica a maior). Devolve quantos hits do pattern
     *  entraram. So mexe nos pads 0, 2 e 4. */
    public static int boomBap(boolean[][] pat,float[][] vel,int idx,boolean merge){
        idx=Math.max(0,Math.min(BB_NAMES.length-1,idx));
        if(!merge) for(int p=0;p<16;p++) for(int s=0;s<32;s++){ pat[p][s]=false; vel[p][s]=0f; }
        int n=0;
        for(int k:BB_KICK[idx]){ // kick principal forte, repeticao mais leve
            float v=(k==0||k==8)?0.95f:0.80f;
            if(put(pat,vel,0,k*2,v)) n++;
        }
        if(put(pat,vel,2,8,1.0f)) n++;   // snare tempo 2
        if(put(pat,vel,2,24,1.0f)) n++;  // snare tempo 4
        if(idx==5 && put(pat,vel,2,30,0.30f)) n++; // ghost no fim do Arrastado
        int hat=BB_HAT[idx];
        for(int s16=0;s16<16;s16++){
            boolean on = hat==1 ? true
                       : hat==3 ? s16%4==0
                       : hat==2 ? (s16%2==0 && s16!=4 && s16!=12)
                       : s16%2==0;
            if(!on) continue;
            float v = s16%4==0 ? 0.85f : s16%2==0 ? 0.60f : 0.38f;
            if(put(pat,vel,4,s16*2,v)) n++;
        }
        return n;
    }
    private static boolean put(boolean[][] pat,float[][] vel,int pad,int step,float v){
        boolean was=pat[pad][step];
        pat[pad][step]=true;
        if(v>vel[pad][step]) vel[pad][step]=v;
        return !was;
    }
}
