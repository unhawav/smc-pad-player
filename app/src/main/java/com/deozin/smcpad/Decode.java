package com.deozin.smcpad;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Decode wav (own parser) and mp3/ogg/flac/m4a (MediaCodec) to float PCM @44100. */
public class Decode {
    public static Engine.Sound fromBytes(byte[] bytes, String name, double maxSec) {
        return fromBytes(bytes,name,maxSec,true);
    }
    /** process=false: sem trim/normalize. Kits embutidos ja vem aparados e
     *  balanceados por funcao; normalizar cada pad pra -1dB desfazia o
     *  balanceamento (hat tao alto quanto kick) — bug dos kits v2.28/2.29. */
    public static Engine.Sound fromBytes(byte[] bytes, String name, double maxSec, boolean process) {
        try {
            if (bytes.length>12 && bytes[0]=='R'&&bytes[1]=='I'&&bytes[2]=='F'&&bytes[3]=='F')
                return wav(bytes,name,maxSec,process);
            return codec(bytes,name,maxSec,process);
        } catch (Exception e){ return null; }
    }
    static int u16(byte[] b,int o){return (b[o]&0xff)|((b[o+1]&0xff)<<8);}
    static int u32(byte[] b,int o){return (b[o]&0xff)|((b[o+1]&0xff)<<8)|((b[o+2]&0xff)<<16)|((b[o+3]&0xff)<<24);}

    static Engine.Sound wav(byte[] b,String name,double maxSec,boolean process){
        int ch=1,sr=44100,bits=16,fmt=1; int dataOff=-1,dataLen=0;
        int o=12;
        while(o+8<=b.length){
            String id=new String(b,o,4); int len=u32(b,o+4);
            if(id.equals("fmt ")){ fmt=u16(b,o+8); ch=u16(b,o+10); sr=u32(b,o+12); bits=u16(b,o+22); }
            else if(id.equals("data")){ dataOff=o+8; dataLen=Math.min(len,b.length-dataOff); break; }
            o+=8+len+(len%2);
        }
        if(dataOff<0) return null;
        int bytesPer=bits/8; if(bytesPer==0) return null;
        int frames=dataLen/(bytesPer*ch);
        int maxFrames=(int)(maxSec*sr); if(frames>maxFrames) frames=maxFrames;
        float[] raw=new float[frames*ch];
        for(int i=0;i<frames*ch;i++){
            int p=dataOff+i*bytesPer; float v=0;
            if(fmt==3 && bits==32) v=Float.intBitsToFloat(u32(b,p));
            else if(bits==16) v=((short)u16(b,p))/32768f;
            else if(bits==24){ int x=(b[p]&0xff)|((b[p+1]&0xff)<<8)|((b[p+2])<<16); v=x/8388608f; }
            else if(bits==8) v=((b[p]&0xff)-128)/128f;
            else if(bits==32) v=u32(b,p)/2147483648f;
            raw[i]=v;
        }
        return resample(raw,ch,sr,name,process);
    }
    static Engine.Sound resample(float[] raw,int ch,int sr,String name,boolean process){
        if(ch>2){ // downmix to stereo
            int frames=raw.length/ch; float[] st=new float[frames*2];
            for(int i=0;i<frames;i++){ st[i*2]=raw[i*ch]; st[i*2+1]=raw[i*ch+1]; }
            raw=st; ch=2;
        }
        if(sr==Engine.SR){ Engine.Sound snd=new Engine.Sound(raw,ch,name); return process?finish(snd):snd; }
        int frames=raw.length/ch; int outFrames=(int)((long)frames*Engine.SR/sr);
        float[] out=new float[outFrames*ch];
        for(int i=0;i<outFrames;i++){
            double src=i*(double)sr/Engine.SR; int i0=(int)src; double frac=src-i0;
            for(int c=0;c<ch;c++){
                float a=raw[Math.min(frames-1,i0)*ch+c];
                float bb=raw[Math.min(frames-1,i0+1)*ch+c];
                out[i*ch+c]=(float)(a+(bb-a)*frac);
            }
        }
        Engine.Sound snd=new Engine.Sound(out,ch,name); return process?finish(snd):snd;
    }
    /** Trim de silencio (-50dBFS, mantem 2ms) + normaliza pico pra -1dBFS
     *  (ganho limitado a +18dB; ruido/crackle so nao explode). Nao-destrutivo:
     *  mexe so na copia em memoria, zip original intacto. Toggles no menu Mais. */
    static Engine.Sound finish(Engine.Sound s){
        int ch=s.channels, frames=s.frames(); if(frames==0) return s;
        int off=s.offset();
        float peak=0;
        for(int i=off*ch;i<(off+frames)*ch;i++)peak=Math.max(peak,Math.abs(s.data[i]));
        if(Engine.autoTrim && peak>0.00316f){
            float thr=0.00316f; // -50dBFS
            int start=0,end=frames-1;
            while(start<frames && amp(s,start)<thr) start++;
            while(end>start && amp(s,end)<thr) end--;
            int guard=Engine.SR*2/1000; // 2ms de cabeca/cauda
            start=Math.max(0,start-guard); end=Math.min(frames-1,end+guard);
            if(end>start && (start>0||end<frames-1)){
                float[] d=new float[(end-start+1)*ch];
                System.arraycopy(s.data,(off+start)*ch,d,0,d.length); s.data=d;
                s.startFrame=0; s.endFrame=-1; off=0; frames=s.frames();
                s.trimHeadMs+=start*1000f/Engine.SR;
                s.trimTailMs+=(frames-1-end)*1000f/Engine.SR;
            }
        }
        if(Engine.autoNormalize && peak>0.00316f){
            float target=0.891f; // -1dBFS
            float g=Math.min(target/peak, 7.94f); // teto +18dB; atenuar se estourar
            if(Math.abs(g-1f)>0.01f){
                for(int i=off*ch;i<(off+frames)*ch;i++)s.data[i]*=g;
                s.gainDb+=(float)(20*Math.log10(g));
            }
        }
        return s;
    }
    private static float amp(Engine.Sound s,int f){ // f relativo a janela
        int base=(s.offset()+f)*s.channels;
        float m=0; for(int c=0;c<s.channels;c++)m=Math.max(m,Math.abs(s.data[base+c]));
        return m;
    }
    static Engine.Sound codec(byte[] bytes,String name,double maxSec,boolean process) throws Exception {
        File tmp=File.createTempFile("dec",".bin"); 
        try(FileOutputStream fos=new FileOutputStream(tmp)){ fos.write(bytes); }
        MediaExtractor ex=new MediaExtractor(); ex.setDataSource(tmp.getAbsolutePath());
        int track=-1; MediaFormat format=null;
        for(int i=0;i<ex.getTrackCount();i++){ MediaFormat f=ex.getTrackFormat(i);
            if(f.getString(MediaFormat.KEY_MIME).startsWith("audio/")){track=i;format=f;break;} }
        if(track<0){ tmp.delete(); return null; }
        ex.selectTrack(track);
        int ch=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        int sr=format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        MediaCodec codec=MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
        codec.configure(format,null,null,0); codec.start();
        // Buffer primitivo que dobra (v2.39): List<Float> num audio de
        // minutos virava centenas de MB de objetos e matava o load do
        // sampler. Saida pode vir float ou 16-bit conforme o decoder.
        float[] pcm=new float[Math.max(65536,sr*ch*4)]; int pcmLen=0;
        boolean floatPcm=false;
        try{ floatPcm=format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                ==android.media.AudioFormat.ENCODING_PCM_FLOAT; }catch(Exception ignored){}
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        boolean inDone=false,outDone=false; int maxSamples=(int)(maxSec*sr*ch);
        while(!outDone && pcmLen<maxSamples){
            if(!inDone){
                int idx=codec.dequeueInputBuffer(10000);
                if(idx>=0){ ByteBuffer ib=codec.getInputBuffer(idx);
                    int n=ex.readSampleData(ib,0);
                    if(n<0){ codec.queueInputBuffer(idx,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone=true; }
                    else { codec.queueInputBuffer(idx,0,n,ex.getSampleTime(),0); ex.advance(); }
                }
            }
            int idx=codec.dequeueOutputBuffer(info,10000);
            if(idx>=0){
                ByteBuffer ob=codec.getOutputBuffer(idx);
                ob.position(info.offset); ob.limit(info.offset+info.size);
                int step=floatPcm?4:2;
                while(ob.remaining()>=step && pcmLen<maxSamples){
                    if(pcmLen==pcm.length){
                        float[] bigger=new float[Math.min(maxSamples,pcm.length*2)];
                        System.arraycopy(pcm,0,bigger,0,pcmLen); pcm=bigger;
                    }
                    pcm[pcmLen++]=floatPcm?ob.getFloat():ob.getShort()/32768f;
                }
                codec.releaseOutputBuffer(idx,false);
                if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0) outDone=true;
            }
        }
        codec.stop(); codec.release(); ex.release(); tmp.delete();
        if(pcmLen==0) return null;
        float[] raw=new float[pcmLen];
        System.arraycopy(pcm,0,raw,0,pcmLen);
        return resample(raw,ch,sr,name,process);
    }
    public static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos=new ByteArrayOutputStream(); byte[] buf=new byte[65536]; int n;
        while((n=in.read(buf))>0) bos.write(buf,0,n);
        return bos.toByteArray();
    }
}
