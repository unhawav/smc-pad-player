package com.deozin.smcpad;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Persistent sample library.
 *  Imported zips are copied once into filesDir/library/ and indexed
 *  (entry name + category + bpm) in index.tsv, so the picker works after
 *  reopening the app without re-importing. Sounds decode on demand from
 *  the stored zip (ZipFile random access) — the 139MB pack stays one file.
 *  Embedded CC0 kits (assets/kits/<kit>/, v2.28) listed as source=asset.
 *  Derived slices (chop de stems importados) ficam em library/online/
 *  (pasta herdada das versoes com busca online, removida na v2.28). */
public class Library {
    public static class Item {
        public String id;        // stable: source + "|" + entry
        public String source;    // "asset" or zip filename in library dir
        public String entry;     // asset filename or zip entry path
        public String name;      // display name
        public Importer.Cat cat;
        public double bpm;
        public String license, creator, sourceUrl; // derivados/salvos antigos (null no zip/embutido)
    }

    private final Context ctx;
    private final File dir;
    private final List<Item> items = new ArrayList<>();
    private final Map<String, Item> byId = new HashMap<>();
    private final Map<String, Engine.Sound> cache = new LinkedHashMap<String, Engine.Sound>() {
        protected boolean removeEldestEntry(Map.Entry<String, Engine.Sound> e) { return size() > 32; }
    };

    public Library(Context ctx) {
        this.ctx = ctx;
        dir = new File(ctx.getFilesDir(), "library");
        dir.mkdirs();
        addEmbedded();
        loadIndex();
        reindexOrphans();
    }

    private void addEmbedded() {
        // Kits CC0 v2.28: Boochi44 free-drum-samples + Fischer TR-808
        // (tools/build_kits.py). 5 kits x (16 pads + 4 loops Banco B).
        String[][] kits = {
            {"boombap","Boombap/Dusty","92"},{"trap808","Trap 808","140"},
            {"funk","Funk/Percussão","130"},{"house","Eletrônico/House","124"},
            {"bounce","Bounce","98"}};
        // Rotulos iguais aos pads do kit (MainActivity.KIT_LABELS): o nome
        // na biblioteca e o som que toca, sem "Perc 3" generico desencontrado.
        String[][] roles = {
            {"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Maraca","Tom Grave","Bass","Bass 2","Bass 3","Bass 4","Tom Agudo","Tom Médio","Prato","FX Prato"},
            {"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Rimshot","Cowbell","808","808 2","808 3","808 4","Tom Grave","Rim Agudo","Prato","FX Prato"},
            {"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Maraca","Claves","808","808 2","808 3","808 4","Conga Grave","Conga Aguda","Cowbell","Tom"},
            {"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Maraca","Rimshot","808","808 2","808 3","808 4","Tom Agudo","Tom Grave","Prato","Cowbell"},
            {"Kick","Kick 2","Snare","Clap","Hat","Open Hat","Tom Agudo","Tom Grave","808","808 2","808 3","808 4","Tom Médio","Claves","Prato","Cowbell"}};
        Importer.Cat[] cats = {Importer.Cat.KICK,Importer.Cat.KICK,Importer.Cat.SNARE,Importer.Cat.CLAP,
            Importer.Cat.HAT,Importer.Cat.OHAT,Importer.Cat.SHAKER,Importer.Cat.PERC,
            Importer.Cat.BASS,Importer.Cat.BASS,Importer.Cat.BASS,Importer.Cat.BASS,
            Importer.Cat.PERC,Importer.Cat.PERC,Importer.Cat.OHAT,Importer.Cat.TEXTURE};
        for (int k = 0; k < kits.length; k++) {
            for (int i = 0; i < 16; i++) {
                Item it = new Item();
                it.source = "asset";
                it.entry = "kits/" + kits[k][0] + "/p" + String.format("%02d", i + 1) + ".wav";
                it.name = kits[k][1] + " " + roles[k][i];
                it.cat = cats[i]; it.bpm = 0;
                it.id = it.source + "|" + it.entry;
                items.add(it); byId.put(it.id, it);
            }
            // Loops do Banco B nao sao assets: o app gera 16 variantes dos
            // pads do kit (compasso exato), sem pad repetido.
        }
        // v2.41: pares melodia(cordas)+baixo em STEMS SEPARADOS (mesmo
        // tom/BPM, 4 compassos), arranjos proprios renderizados das
        // cordas reais da VSCO-2 CE (Versilian Studios), CC0 1.0 -
        // tools/build_cordas_loops.py + assets/loops/LICENCAS.txt.
        String[][] cordas = {
            {"cordas01","Noite em Am","Am","90"},{"cordas02","Andaluza Dm","Dm","86"},
            {"cordas03","Cinema Cm","Cm","92"},{"cordas04","Verde Em","Em","88"},
            {"cordas05","Fumaca Gm","Gm","94"},{"cordas06","Bossa F","F","96"},
            {"cordas07","Pizzicato Am","Am","98"},{"cordas08","Dourada Dm","Dm","84"}};
        for (String[] c : cordas) {
            for (String stem : new String[]{"melodia","baixo"}) {
                Item it = new Item();
                it.source = "asset";
                it.entry = "loops/" + c[0] + "-" + stem + ".ogg";
                it.name = c[1] + " · " + stem + " (" + c[2] + " " + c[3] + " BPM)";
                it.cat = Importer.Cat.LOOP;
                it.bpm = Double.parseDouble(c[3]);
                it.license = "CC0 1.0";
                it.creator = "VSCO-2 CE (Versilian Studios)";
                it.sourceUrl = "https://github.com/sgossner/VSCO-2-CE";
                it.id = it.source + "|" + it.entry;
                items.add(it); byId.put(it.id, it);
            }
        }
    }

    private File indexFile() { return new File(dir, "index.tsv"); }

    private void loadIndex() {
        File f = indexFile();
        if (!f.exists() || f.length() == 0) {
            File bak = new File(dir, "index.tsv.bak");
            if (bak.exists() && bak.length() > 0) f = bak; else return;
        }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", -1);
                if (p.length < 5) continue;
                Item it = new Item();
                it.source = p[0]; it.entry = p[1];
                try { it.cat = Importer.Cat.valueOf(p[2]); } catch (Exception e) { it.cat = Importer.Cat.OTHER; }
                try { it.bpm = Double.parseDouble(p[3]); } catch (Exception e) { it.bpm = 0; }
                it.name = p[4];
                if (p.length > 7) { it.license = p[5]; it.creator = p[6]; it.sourceUrl = p[7]; }
                it.id = it.source + "|" + it.entry;
                if (!byId.containsKey(it.id)) { items.add(it); byId.put(it.id, it); }
            }
        } catch (Exception ignored) {}
    }

    private synchronized void saveIndex() {
        boolean any = false;
        for (Item it : items) if (!it.source.equals("asset")) { any = true; break; }
        if (!any && indexFile().exists() && indexFile().length() > 0) return; // nunca apaga indice bom com lista vazia
        File tmp = new File(dir, "index.tsv.tmp");
        try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
            for (Item it : items) {
                if (it.source.equals("asset")) continue;
                w.write(it.source + "\t" + it.entry + "\t" + it.cat.name() + "\t"
                        + it.bpm + "\t" + clean(it.name)
                        + "\t" + clean(it.license) + "\t" + clean(it.creator)
                        + "\t" + clean(it.sourceUrl) + "\n");
            }
        } catch (Exception ignored) { tmp.delete(); return; }
        try {
            File cur = indexFile();
            if (cur.exists() && cur.length() > 0)
                java.nio.file.Files.copy(cur.toPath(), new File(dir, "index.tsv.bak").toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            java.nio.file.Files.move(tmp.toPath(), cur.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {}
    }

    /** If index.tsv was lost/old-format but pack zip still in library dir, re-index it. */
    private void reindexOrphans() {
        try {
            // derivados/salvos antigos orfaos (index perdido): reindexa pelo arquivo
            File odir = new File(dir, "online");
            File[] ofs = odir.listFiles();
            if (ofs != null) {
                boolean ch = false;
                for (File of : ofs) {
                    if (!of.isFile() || !Importer.isAudio(of.getName())) continue;
                    String src = "online/" + of.getName();
                    boolean known = false;
                    for (Item it : items) if (it.source.equals(src)) { known = true; break; }
                    if (known) continue;
                    Item it = new Item();
                    it.source = src;
                    it.entry = it.name = of.getName().replaceAll("(?i)\\.(wav|mp3|flac|ogg|m4a)$", "");
                    it.cat = Importer.classify(of.getName()); it.bpm = Importer.bpmOf(of.getName());
                    it.id = it.source + "|" + it.entry;
                    if (!byId.containsKey(it.id)) { items.add(it); byId.put(it.id, it); ch = true; }
                }
                if (ch) saveIndex();
            }
            File[] zips = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".zip"));
            if (zips == null) return;
            boolean changed = false;
            for (File z : zips) {
                boolean known = false;
                for (Item it : items) if (it.source.equals(z.getName())) { known = true; break; }
                if (known) continue;
                try (ZipFile zf = new ZipFile(z)) {
                    Enumeration<? extends ZipEntry> en = zf.entries();
                    while (en.hasMoreElements()) {
                        ZipEntry ze = en.nextElement();
                        if (ze.isDirectory() || !Importer.isAudio(ze.getName())) continue;
                        if (ze.getSize() > 0 && ze.getSize() < 1000) continue;
                        Item it = new Item();
                        it.source = z.getName(); it.entry = ze.getName();
                        it.cat = Importer.classify(ze.getName());
                        it.bpm = Importer.bpmOf(ze.getName());
                        String base = ze.getName().substring(ze.getName().lastIndexOf('/') + 1);
                        it.name = base.replaceAll("(?i)\\.(wav|mp3|flac|ogg|m4a|aif|aiff)$", "");
                        it.id = it.source + "|" + it.entry;
                        if (!byId.containsKey(it.id)) { items.add(it); byId.put(it.id, it); changed = true; }
                    }
                } catch (Exception ignored) {}
            }
            if (changed) saveIndex();
        } catch (Exception ignored) {}
    }
    static String clean(String v) { return v == null ? "" : v.replace('\t', ' ').replace('\n', ' '); }
    public boolean isDerived(Item it) { return it.source.startsWith("online/"); }
    public boolean hasImported() {
        for (Item it : items) if (!it.source.equals("asset") && !isDerived(it)) return true;
        return false;
    }
    public int importedCount() {
        int n = 0; for (Item it : items) if (!it.source.equals("asset") && !isDerived(it)) n++;
        return n;
    }
    /** Salva sample derivado (chop de stem importado) na biblioteca persistente. */
    public synchronized Item addDerived(byte[] bytes, String title, Importer.Cat cat,
                                       String license, String creator, String sourceUrl,
                                       String ext) throws IOException {
        for (Item it : items)
            if (isDerived(it) && sourceUrl != null && sourceUrl.equals(it.sourceUrl)) return it;
        File odir = new File(dir, "online"); odir.mkdirs();
        String base = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (base.isEmpty()) base = "sample";
        if (base.length() > 40) base = base.substring(0, 40);
        String fname = base + "-" + System.currentTimeMillis() + "." + ext;
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(new File(odir, fname)))) {
            out.write(bytes);
        }
        Item it = new Item();
        it.source = "online/" + fname; it.entry = title; it.name = title;
        it.cat = cat; it.bpm = Importer.bpmOf(title);
        it.license = license; it.creator = creator; it.sourceUrl = sourceUrl;
        it.id = it.source + "|" + it.entry;
        items.add(it); byId.put(it.id, it);
        saveIndex();
        return it;
    }
    /** Resolve id salvo em versao anterior mesmo se o nome do zip mudou
     *  (pack-<timestamp>.zip reimportado/reindexado): cai pra mesma entry
     *  em qualquer fonte, depois basename, depois titulo salvo. */
    public Item byId(String id) {
        if (id == null) return null;
        Item exact = byId.get(id);
        if (exact != null) return exact;
        int bar = id.indexOf('|');
        String entry = bar >= 0 ? id.substring(bar + 1) : id;
        for (Item it : items) if (it.entry.equals(entry)) return it;
        String base = entry.substring(entry.lastIndexOf('/') + 1);
        Item found = null;
        for (Item it : items) {
            String ib = it.entry.substring(it.entry.lastIndexOf('/') + 1);
            if (ib.equalsIgnoreCase(base)) { if (found != null) return found; found = it; }
        }
        if (found != null) return found;
        for (Item it : items) if (it.name.equalsIgnoreCase(entry)) return it;
        return null;
    }
    public int totalCount() { return items.size(); }
    public List<Item> all() { return items; }

    public List<Item> filter(Importer.Cat cat, String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Item> out = new ArrayList<>();
        for (Item it : items) {
            if (cat != null && it.cat != cat) continue;
            if (!q.isEmpty() && !(it.name.toLowerCase(Locale.ROOT).contains(q)
                    || it.entry.toLowerCase(Locale.ROOT).contains(q))) continue;
            out.add(it);
        }
        out.sort((a, b) -> {
            boolean ae = a.source.equals("asset"), be = b.source.equals("asset");
            if (ae != be) return ae ? 1 : -1; // imported first, embedded as alternatives
            return a.entry.compareToIgnoreCase(b.entry);
        });
        return out;
    }

    /** A 'fluxo': pre-made beat / folder set whose elements match. */
    public static class Group {
        public String key, title; public double bpm; public boolean beat;
        public final List<Item> items = new ArrayList<>();
    }
    /** Group imported items by pack structure: Beats/Beat_XX(BPM) (incl.
     *  its Drum_Hits subfolder), Bonus_Beat_NN prefixes, Multis/<instrument>,
     *  and plain folders (Drum_Hits, Loops, Hits, Special_Sauce, exportados). */
    public List<Group> groups() {
        Map<String, Group> map = new LinkedHashMap<>();
        for (Item it : items) {
            if (it.source.equals("asset") || isDerived(it)) continue;
            String[] seg = it.entry.split("/");
            String key = null, title = null; boolean beat = false;
            for (int i = 0; i + 1 < seg.length; i++) {
                if (seg[i].equalsIgnoreCase("Beats")) {
                    title = seg[i + 1]; key = "beat|" + title; beat = true; break;
                }
                if (seg[i].equalsIgnoreCase("Multis")) {
                    title = "Multis · " + seg[i + 1]; key = "folder|" + title; break;
                }
            }
            if (key == null) {
                java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(?i)(bonus[_ ]?beat[_ ]?\\d+)").matcher(it.name);
                if (m.find()) { title = m.group(1).replace('_', ' '); key = "beat|" + title; beat = true; }
            }
            if (key == null) {
                title = seg.length > 1 ? seg[seg.length - 2] : "Pack";
                key = "folder|" + title;
            }
            Group g = map.get(key);
            if (g == null) { g = new Group(); g.key = key; g.title = title; g.beat = beat; map.put(key, g); }
            g.items.add(it);
            if (g.bpm == 0 && it.bpm > 0) g.bpm = it.bpm;
        }
        // Bonus_Beat_NN soltos (1 arquivo cada) viram uma pasta só, não 34 fluxos
        Group bonus = null;
        for (Group g : new ArrayList<>(map.values())) {
            if (g.beat && g.items.size() == 1 && g.title.toLowerCase(Locale.ROOT).contains("bonus")) {
                if (bonus == null) {
                    bonus = new Group(); bonus.key = "folder|Bonus_Beats";
                    bonus.title = "Bonus_Beats"; bonus.beat = false;
                    map.put(bonus.key, bonus);
                }
                bonus.items.addAll(g.items);
                if (bonus.bpm == 0) bonus.bpm = g.bpm;
                map.remove(g.key);
            }
        }
        List<Group> out = new ArrayList<>(map.values());
        for (Group g : out) g.items.sort((a, b) -> a.entry.compareToIgnoreCase(b.entry));
        out.sort((a, b) -> a.beat != b.beat ? (a.beat ? -1 : 1)
                : a.title.compareToIgnoreCase(b.title));
        return out;
    }

    public Map<Importer.Cat, Integer> counts() {
        Map<Importer.Cat, Integer> m = new EnumMap<>(Importer.Cat.class);
        for (Item it : items) m.merge(it.cat, 1, Integer::sum);
        return m;
    }

    /** Copy zip into library storage + index every audio entry. Returns count added. */
    public int importZip(Uri uri, Importer.Progress prog) throws IOException {
        String packName = "pack-" + System.currentTimeMillis() + ".zip";
        File dest = new File(dir, packName);
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(dest))) {
            if (in == null) throw new IOException("não abriu o arquivo");
            byte[] buf = new byte[65536]; int n; long total = 0;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n); total += n;
                if (prog != null && total % (8 * 1024 * 1024) < 65536)
                    prog.onProgress((int) (total / (1024 * 1024)));
            }
        }
        int added = 0;
        java.util.Set<String> existingEntries = new java.util.HashSet<>();
        for (Item it : items) if (!it.source.equals("asset")) existingEntries.add(it.entry);
        try (ZipFile zf = new ZipFile(dest)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (ze.isDirectory() || !Importer.isAudio(ze.getName())) continue;
                if (ze.getSize() > 0 && ze.getSize() < 1000) continue;
                Item it = new Item();
                it.source = packName; it.entry = ze.getName();
                it.cat = Importer.classify(ze.getName());
                it.bpm = Importer.bpmOf(ze.getName());
                String base = ze.getName().substring(ze.getName().lastIndexOf('/') + 1);
                it.name = base.replaceAll("(?i)\\.(wav|mp3|flac|ogg|m4a|aif|aiff)$", "");
                it.id = it.source + "|" + it.entry;
                if (existingEntries.contains(it.entry)) continue; // mesmo pack reimportado
                if (!byId.containsKey(it.id)) { items.add(it); byId.put(it.id, it); added++; }
            }
        } catch (IOException e) {
            dest.delete();
            throw e;
        }
        if (added == 0) { dest.delete(); return 0; } // já importado ou sem áudio: quem chama avisa
        saveIndex();
        return added;
    }

    public synchronized void clearCache(){ cache.clear(); }
    private byte[] readFromZip(File z, String entry) {
        if (!z.exists()) return null;
        try (ZipFile zf = new ZipFile(z)) {
            ZipEntry ze = zf.getEntry(entry);
            if (ze == null) return null;
            try (InputStream in = zf.getInputStream(ze)) { return Decode.readAll(in); }
        } catch (Exception e) { return null; }
    }
    private byte[] readBasenameFromZip(File z, String base) {
        if (!z.exists()) return null;
        try (ZipFile zf = new ZipFile(z)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                String zb = ze.getName().substring(ze.getName().lastIndexOf('/') + 1);
                if (!ze.isDirectory() && zb.equalsIgnoreCase(base))
                    try (InputStream in = zf.getInputStream(ze)) { return Decode.readAll(in); }
            }
        } catch (Exception ignored) {}
        return null;
    }
    /** Decode inteiro (sem teto de 8/16s) pro Sampler chopar o loop todo. */
    public Engine.Sound decodeFull(Item it) { return decode(it, false, 240); }
    /** Decode (cached). Loops get prepareLoop + nativeBpm when forBankB. */
    public synchronized Engine.Sound decode(Item it, boolean forLoop) {
        return decode(it, forLoop, forLoop ? 16 : 8);
    }
    public synchronized Engine.Sound decode(Item it, boolean forLoop, double maxSec) {
        String key = it.id + (forLoop ? "|loop" : "") + (maxSec > 16 ? "|full" : "");
        Engine.Sound cached = cache.get(key);
        if (cached != null) return cached;
        try {
            byte[] bytes;
            if (isDerived(it)) {
                try (InputStream in = new FileInputStream(new File(dir, it.source))) {
                    bytes = Decode.readAll(in);
                }
            } else if (it.source.equals("asset")) {
                try (InputStream in = ctx.getAssets().open(it.entry)) {
                    bytes = Decode.readAll(in);
                }
            } else {
                bytes = readFromZip(new File(dir, it.source), it.entry);
                if (bytes == null) { // fonte mudou de nome: procura a entry em qualquer zip da biblioteca
                    File[] zips = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".zip"));
                    if (zips != null) for (File z : zips) {
                        bytes = readFromZip(z, it.entry);
                        if (bytes != null) break;
                    }
                }
                if (bytes == null) { // ultimo recurso: basename igual em qualquer zip
                    String base = it.entry.substring(it.entry.lastIndexOf('/') + 1);
                    File[] zips = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".zip"));
                    if (zips != null) for (File z : zips) {
                        bytes = readBasenameFromZip(z, base);
                        if (bytes != null) break;
                    }
                }
                if (bytes == null) return null;
            }
            String nm = it.name.length() > 18 ? it.name.substring(0, 18) : it.name;
            Engine.Sound s = Decode.fromBytes(bytes, nm, maxSec, !it.source.equals("asset"));
            if (s == null) return null;
            s.nativeBpm = it.bpm;
            if (forLoop) s = Engine.prepareLoop(s);
            cache.put(key, s);
            return s;
        } catch (Exception e) {
            return null;
        }
    }
}
