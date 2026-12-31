package com.deozin.smcpad;

import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Classify sample-pack files by folder + filename keywords.
 *  Tuned against a real pack: Beats/Beat_03(90BPM)/Drum_Hits/Beat_03_Kick.wav,
 *  Hits/Bass_43.wav, Loops/Bass_01(100BPM).wav, Bonus_Beats/Bonus_Beat_01(90BPM).wav,
 *  Multis/Moog_Bass/Moog_Bass_C1.wav, Special_Sauce/Crackle_01.wav, exportados/loop bateria.wav */
public class Importer {
    public enum Cat { KICK, SNARE, CLAP, HAT, OHAT, SHAKER, PERC, BASS, STAB, MELO, LOOP, TEXTURE, VOCAL, OTHER }
    public static class Entry { public String path; public Cat cat; public double bpm; public byte[] bytes; }

    static final Pattern BPM = Pattern.compile("(\\d{2,3})\\s*bpm", Pattern.CASE_INSENSITIVE);
    static final Pattern NOTE = Pattern.compile("(?i)[_\\- ]([a-g]#?)([0-4])\\.wav$");

    public static Cat classify(String path){
        String p = path.toLowerCase(Locale.ROOT).replace('\\','/');
        String file = p.substring(p.lastIndexOf('/')+1);
        String noExt = file.replaceAll("\\.(wav|mp3|flac|ogg|m4a|aif|aiff)$","");
        boolean inLoops = p.contains("/loops/") || p.contains("bonus_beat") || p.contains("/beats/") && !p.contains("drum_hits");
        if (file.contains("loop") || file.contains("bateria")) return Cat.LOOP;
        if (inLoops && (noExt.contains("fullmix")||noExt.contains("drums")||noExt.contains("beat")||
            noExt.contains("bass")||noExt.contains("keys")||noExt.contains("guitar")||noExt.contains("horn")||
            noExt.contains("string")||noExt.contains("stab")||noExt.contains("sauce")||noExt.contains("atmos")||
            noExt.contains("piano")||noExt.contains("chord")||noExt.contains("ep")||noExt.contains("org")))
            return Cat.LOOP;
        if (p.contains("special_sauce") && !p.contains("/loops/")) return Cat.TEXTURE;
        if (noExt.contains("crackle")||noExt.contains("noise")||noExt.contains("wax")||noExt.contains("rev")) return Cat.TEXTURE;
        if (noExt.contains("kick")||noExt.contains("bd_")||noExt.endsWith("bd")) return Cat.KICK;
        if (noExt.contains("snare")||noExt.contains("sd_")) return Cat.SNARE;
        if (noExt.contains("clap")) return Cat.CLAP;
        if (noExt.contains("ohat")||noExt.contains("openhat")||noExt.contains("open_hat")) return Cat.OHAT;
        if (noExt.contains("hat")||noExt.contains("hh_")||noExt.contains("hihat")) return Cat.HAT;
        if (noExt.contains("shaker")||noExt.contains("shalker")||noExt.contains("tamb")) return Cat.SHAKER;
        if (noExt.contains("808")||noExt.contains("bass")||noExt.contains("sub_")||p.contains("/multis/")) return Cat.BASS;
        if (noExt.contains("stab")) return Cat.STAB;
        if (noExt.contains("vox")||noExt.contains("vocal")||noExt.contains("voice")||noExt.contains("huh")) return Cat.VOCAL;
        if (noExt.contains("perc")||noExt.contains("rim")||noExt.contains("cymbal")||noExt.contains("tom")||noExt.contains("ride")||noExt.contains("crash")||
            noExt.contains("roll")||noExt.contains("huh")||noExt.contains("vox")||noExt.contains("vocal")) return Cat.PERC;
        if (noExt.contains("keys")||noExt.contains("string")||noExt.contains("synth")||noExt.contains("guitar")||
            noExt.contains("horn")||noExt.contains("piano")||noExt.contains("chord")||noExt.contains("melod")) return Cat.MELO;
        if (p.contains("/hits/")) return Cat.MELO;
        return Cat.OTHER;
    }
    public static double bpmOf(String path){
        Matcher m=BPM.matcher(path); return m.find()?Double.parseDouble(m.group(1)):0;
    }
    public static boolean isAudio(String n){
        String l=n.toLowerCase(Locale.ROOT);
        return l.endsWith(".wav")||l.endsWith(".mp3")||l.endsWith(".flac")||l.endsWith(".ogg")||l.endsWith(".m4a")||l.endsWith(".aif")||l.endsWith(".aiff");
    }
    /** Read zip, keep only useful candidates (bounded memory): up to N per category, smallest first for one-shots. */
    public static List<Entry> readZip(InputStream in, Progress prog) throws IOException {
        Map<Cat,List<Entry>> byCat=new EnumMap<>(Cat.class);
        ZipInputStream zis=new ZipInputStream(new BufferedInputStream(in));
        ZipEntry ze; int seen=0;
        while((ze=zis.getNextEntry())!=null){
            if(ze.isDirectory()||!isAudio(ze.getName())) continue;
            seen++; if(prog!=null && seen%50==0) prog.onProgress(seen);
            Cat cat=classify(ze.getName());
            List<Entry> list=byCat.computeIfAbsent(cat,k->new ArrayList<>());
            int cap = cat==Cat.LOOP?24: cat==Cat.BASS?16:10;
            long size=ze.getSize();
            if(list.size()>=cap && cat!=Cat.LOOP){
                // keep smallest one-shots: skip big files when full
                long max=0; for(Entry e:list) max=Math.max(max,e.bytes.length);
                if(size>0 && size>max) continue;
            }
            byte[] bytes=Decode.readAll(zis);
            if(bytes.length<1000) continue;
            if(cat!=Cat.LOOP && bytes.length>6_000_000) continue; // one-shot cap
            if(cat==Cat.LOOP && bytes.length>20_000_000) continue;
            Entry e=new Entry(); e.path=ze.getName(); e.cat=cat; e.bpm=bpmOf(ze.getName()); e.bytes=bytes;
            list.add(e);
            if(list.size()>cap){
                list.sort(Comparator.comparingInt(a->a.bytes.length));
                while(list.size()>cap) list.remove(list.size()-1);
            }
        }
        List<Entry> all=new ArrayList<>();
        for(List<Entry> l:byCat.values()) all.addAll(l);
        return all;
    }
    public interface Progress { void onProgress(int seen); }

    /** Build bankA (16 one-shots) + bankB (16 loops) from classified entries. Returns summary. */
    public static String buildBanks(List<Entry> entries, Engine.Sound[] bankA, Engine.Sound[] bankB){
        Map<Cat,List<Entry>> byCat=new EnumMap<>(Cat.class);
        for(Entry e:entries) byCat.computeIfAbsent(e.cat,k->new ArrayList<>()).add(e);
        for(List<Entry> l:byCat.values()) l.sort(Comparator.comparingInt(a->a.bytes.length));
        // pad order: kick,kick,snare,clap,hat,ohat,shaker,perc,bass x4,stab,melo,melo,texture
        Cat[] order={Cat.KICK,Cat.KICK,Cat.SNARE,Cat.CLAP,Cat.HAT,Cat.OHAT,Cat.SHAKER,Cat.PERC,
                     Cat.BASS,Cat.BASS,Cat.BASS,Cat.BASS,Cat.STAB,Cat.MELO,Cat.MELO,Cat.TEXTURE};
        String[] names={"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Shaker","Perc",
                        "Bass 1","Bass 2","Bass 3","Bass 4","Stab","Melo 1","Melo 2","Textura"};
        Map<Cat,Integer> used=new EnumMap<>(Cat.class);
        int filled=0;
        for(int pad=0;pad<16;pad++){
            Cat c=order[pad]; List<Entry> list=byCat.get(c);
            Engine.Sound s=null;
            if(list!=null){
                int idx=used.getOrDefault(c,0);
                // bass: prefer spread notes C,E,G,A if pitched names exist
                while(idx<list.size() && s==null){
                    Entry e=list.get(idx++);
                    s=Decode.fromBytes(e.bytes,names[pad],4);
                }
                used.put(c,idx);
            }
            if(s!=null){ bankA[pad]=s; filled++; }
        }
        int loops=0;
        List<Entry> loopList=byCat.getOrDefault(Cat.LOOP,new ArrayList<>());
        // prefer loops with BPM tag, then user's own exports first
        loopList.sort((a,b)->{
            boolean ae=a.path.toLowerCase().contains("exportados"), be=b.path.toLowerCase().contains("exportados");
            if(ae!=be) return ae?-1:1;
            return Double.compare(b.bpm,a.bpm);
        });
        for(int pad=0;pad<16 && pad<loopList.size();pad++){
            Entry e=loopList.get(pad);
            String nm=e.path.substring(e.path.lastIndexOf('/')+1).replaceAll("\\.(wav|mp3|flac|ogg)$","");
            if(nm.length()>18) nm=nm.substring(0,18);
            Engine.Sound s=Decode.fromBytes(e.bytes,nm,16);
            if(s!=null){ s.nativeBpm=e.bpm; bankB[pad]=Engine.prepareLoop(s); loops++; }
        }
        StringBuilder sb=new StringBuilder();
        sb.append(filled).append("/16 pads, ").append(loops).append(" loops. ");
        for(Cat c:Cat.values()){ List<Entry> l=byCat.get(c); if(l!=null&&!l.isEmpty()) sb.append(c).append(":").append(l.size()).append(" "); }
        return sb.toString();
    }
}
