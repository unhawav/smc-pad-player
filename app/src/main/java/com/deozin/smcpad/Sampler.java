package com.deozin.smcpad;

import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;

/** Sampler estilo Serato (v2.39, etapa 1): carrega um audio do aparelho,
 *  mostra a waveform, corta em 16 fatias mapeadas nos pads do banco
 *  escolhido, toca nos pads fisicos e da tela, pontos de corte
 *  arrastaveis e pitch por pad reaproveitando o FX 5 (knob 5) que ja
 *  existe. As fatias sao JANELAS no buffer da fonte (Engine.Sound
 *  startFrame/endFrame), sem copia: arrastar o corte move a janela e o
 *  proximo toque ja sai com o corte novo. Salva no projeto: fonte em
 *  sampler.wav + banco/cortes na linha "sampler=" (pitch vai no padfx
 *  que o projeto ja salvava). Etapa 2/3 (transient, time-stretch sem
 *  mudar pitch, deteccao de key) ficam pra depois — aqui o corte
 *  inicial e em 16 partes iguais e o pitch e tape (muda a duracao). */
public class Sampler {
    static final int REQ_PICK = 45;
    static final double MAX_SEC = 240; // 4 min: float stereo ~92MB no teto

    final MainActivity act;
    View overlay;
    WaveView wave;
    TextView nameLabel, infoLabel, pitchLabel;
    Button loadBtn, hearBtn, allBtn, noVoiceBtn, noBassBtn;
    final Button[] bankBtns = new Button[4];
    final Button[] padBtns = new Button[16];

    Engine.Sound source;                 // audio carregado (janela inteira)
    String sourceName = "";
    final int[] cuts = new int[17];      // pontos de corte em frames
    final Engine.Sound[] slices = new Engine.Sound[16];
    int bank = 2;                        // banco escolhido (padrao C: nao pisa na bateria)
    int appliedBank = -1;                // banco onde as fatias foram aplicadas
    int selected = 0;                    // fatia/pad selecionado
    boolean pitchAll = false;            // pitch +/- vale pra todos os pads
    int procMask = 0;                    // filtro rapido v2.40: Engine.PROC_CENTER|PROC_HP
    Engine.Sound previewSound;           // "Ouvir tudo" vivo: toggle muda na hora
    boolean loading = false;

    float[] peakMin, peakMax;            // waveform pre-calculada
    float peakAbs = 1f;
    double viewStart = 0, viewEnd = 0;   // janela visivel da waveform (frames)

    String statusOverride = ""; long statusOverrideUntil = 0;
    int playingPad = -1; long playingStartMs = 0; double playingDurMs = 0;
    boolean previewAll = false; long previewStartMs = 0; double previewDurMs = 0;
    final Runnable tick = new Runnable() {
        public void run() {
            long now = System.currentTimeMillis();
            boolean alive = false;
            if (playingPad >= 0) {
                if (now - playingStartMs < playingDurMs) alive = true;
                else { playingPad = -1; refresh(); }
            }
            if (previewAll) {
                if (now - previewStartMs < previewDurMs) alive = true;
                else { previewAll = false; refresh(); }
            }
            if (!statusOverride.isEmpty() && now > statusOverrideUntil) {
                statusOverride = ""; refresh();
            } else if (!statusOverride.isEmpty()) alive = true;
            if (wave != null) wave.invalidate();
            if (alive && visible()) act.ui.postDelayed(this, 50);
        }
    };

    Sampler(MainActivity act) { this.act = act; }

    boolean visible() { return overlay != null && overlay.getVisibility() == View.VISIBLE; }

    /** Status da principal fica escondido atras do overlay: a frase
     *  aparece na linha de info por alguns segundos e depois volta. */
    void showStatus(String s) {
        statusOverride = s;
        statusOverrideUntil = System.currentTimeMillis() + 3600;
        refresh();
        kickTick();
    }

    // ---------- tela ----------
    View buildOverlay() {
        LinearLayout ov = new LinearLayout(act);
        ov.setOrientation(LinearLayout.VERTICAL);
        ov.setBackgroundColor(MainActivity.C_BG);
        ov.setPadding(act.dp(8), act.dp(8), act.dp(8), act.dp(8));

        LinearLayout head = act.rowOf(ov, 44);
        Button back = act.keyBtn(head, "← Voltar", 0.8f); back.setTextSize(13);
        back.setOnClickListener(v -> close());
        TextView title = new TextView(act); title.setText("Sampler");
        title.setTextSize(16); title.setTextColor(MainActivity.C_TEXT);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setGravity(Gravity.CENTER); title.setSingleLine(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.4f));
        head.addView(title);
        Button help = act.keyBtn(head, "?", 0.4f);
        help.setTextColor(MainActivity.C_MUTED);
        help.setOnClickListener(v -> act.helpDialog("sampler"));

        LinearLayout loadRow = act.rowOf(ov, 42);
        loadBtn = act.keyBtn(loadRow, "Carregar áudio", 1.25f); loadBtn.setTextSize(13);
        loadBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        loadBtn.setOnClickListener(v -> pickAudio());
        hearBtn = act.keyBtn(loadRow, "▶ Ouvir tudo", 1f); hearBtn.setTextSize(13);
        hearBtn.setOnClickListener(v -> toggleHearAll());

        nameLabel = new TextView(act);
        nameLabel.setTextSize(11.5f); nameLabel.setTextColor(MainActivity.C_MUTED);
        nameLabel.setSingleLine(true);
        nameLabel.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        nameLabel.setGravity(Gravity.CENTER_VERTICAL);
        nameLabel.setPadding(act.dp(2), 0, act.dp(2), 0);
        nameLabel.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, act.dp(18)));
        ov.addView(nameLabel);

        LinearLayout bankRow = act.rowOf(ov, 40);
        for (int b = 0; b < 4; b++) {
            final int bb = b;
            Button seg = act.keyBtn(bankRow, "Banco " + "ABCD".charAt(b), 1f);
            seg.setTextSize(13); seg.setTypeface(null, android.graphics.Typeface.BOLD);
            seg.setOnClickListener(v -> chooseBank(bb));
            bankBtns[b] = seg;
        }

        wave = new WaveView(act);
        LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, act.dp(158));
        wLp.setMargins(0, act.dp(4), 0, act.dp(2));
        wave.setLayoutParams(wLp);
        ov.addView(wave);

        infoLabel = new TextView(act);
        infoLabel.setTextSize(12.5f); infoLabel.setTextColor(MainActivity.C_ACCENT);
        infoLabel.setGravity(Gravity.CENTER); infoLabel.setSingleLine(true);
        infoLabel.setEllipsize(null);
        infoLabel.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1,
            android.util.TypedValue.COMPLEX_UNIT_SP);
        infoLabel.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, act.dp(22)));
        ov.addView(infoLabel);

        LinearLayout pitchRow = act.rowOf(ov, 42);
        Button pMinus = act.keyBtn(pitchRow, "Pitch −", 1f); pMinus.setTextSize(13);
        pMinus.setOnClickListener(v -> pitchStep(-1));
        pitchLabel = new TextView(act);
        pitchLabel.setTextColor(MainActivity.C_TEXT);
        pitchLabel.setTypeface(null, android.graphics.Typeface.BOLD);
        pitchLabel.setGravity(Gravity.CENTER); pitchLabel.setSingleLine(true);
        pitchLabel.setEllipsize(null);
        pitchLabel.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1,
            android.util.TypedValue.COMPLEX_UNIT_SP);
        pitchLabel.setBackground(act.pillBg(MainActivity.C_PANEL, MainActivity.C_BORDER, 6));
        LinearLayout.LayoutParams plLp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1.4f);
        plLp.setMargins(act.dp(2), act.dp(2), act.dp(2), act.dp(2));
        pitchLabel.setLayoutParams(plLp);
        pitchRow.addView(pitchLabel);
        Button pPlus = act.keyBtn(pitchRow, "Pitch +", 1f); pPlus.setTextSize(13);
        pPlus.setOnClickListener(v -> pitchStep(1));
        allBtn = act.keyBtn(pitchRow, "Todos ○", 1f); allBtn.setTextSize(13);
        allBtn.setOnClickListener(v -> { pitchAll = !pitchAll; refresh(); });
        Button pZero = act.keyBtn(pitchRow, "Zerar", 1f); pZero.setTextSize(13);
        pZero.setOnClickListener(v -> pitchZero());

        // Filtro rapido (v2.40): tirar voz/baixo sem stems — centro e
        // high-pass em tempo real nas fatias (e no Ouvir tudo). Honesto
        // no rotulo e na ajuda: nao e Demucs, nao separa de verdade.
        LinearLayout procRow = act.rowOf(ov, 40);
        noVoiceBtn = act.keyBtn(procRow, "Tirar voz (centro) ○", 1.15f); noVoiceBtn.setTextSize(13);
        noVoiceBtn.setOnClickListener(v -> toggleProc(Engine.PROC_CENTER));
        noBassBtn = act.keyBtn(procRow, "Tirar baixo (HP) ○", 1.15f); noBassBtn.setTextSize(13);
        noBassBtn.setOnClickListener(v -> toggleProc(Engine.PROC_HP));

        LinearLayout zoomRow = act.rowOf(ov, 40);
        Button zMinus = act.keyBtn(zoomRow, "Zoom −", 1f); zMinus.setTextSize(13);
        zMinus.setOnClickListener(v -> zoom(1 / 1.6));
        Button zPlus = act.keyBtn(zoomRow, "Zoom +", 1f); zPlus.setTextSize(13);
        zPlus.setOnClickListener(v -> zoom(1.6));
        Button zFit = act.keyBtn(zoomRow, "Ver tudo", 1f); zFit.setTextSize(13);
        zFit.setOnClickListener(v -> { fitView(); refresh(); });
        Button equal = act.keyBtn(zoomRow, "16 iguais", 1f); equal.setTextSize(13);
        equal.setOnClickListener(v -> equalize());

        LinearLayout grid = new LinearLayout(act);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        int[][] padRows = {{12, 13, 14, 15}, {8, 9, 10, 11}, {4, 5, 6, 7}, {0, 1, 2, 3}};
        for (int[] row : padRows) {
            LinearLayout r = new LinearLayout(act);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            for (int pp : row) {
                final int pad = pp;
                Button b = new Button(act);
                b.setAllCaps(false); b.setTextSize(16);
                b.setTypeface(null, android.graphics.Typeface.BOLD);
                b.setMinWidth(0); b.setMinimumWidth(0);
                b.setMinHeight(0); b.setMinimumHeight(0);
                b.setPadding(0, 0, 0, 0); b.setStateListAnimator(null); b.setElevation(0);
                act.styleLight(b, false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                lp.setMargins(act.dp(2), act.dp(2), act.dp(2), act.dp(2));
                b.setLayoutParams(lp);
                b.setOnClickListener(v -> selectAndPlay(pad, 0.95f));
                b.setOnLongClickListener(v -> { selectOnly(pad); return true; });
                padBtns[pad] = b;
                r.addView(b);
            }
            grid.addView(r);
        }
        ov.addView(grid);
        overlay = ov;
        refresh();
        return ov;
    }

    void open() {
        if (overlay == null) return;
        overlay.setVisibility(View.VISIBLE);
        if (source != null) {
            act.engine.currentBank = bank;
            act.lastPad = selected;
            act.engine.selectedBank = bank;
            act.engine.selectedPad = selected;
        }
        refresh();
        act.refreshLabels();
    }

    void close() {
        if (previewAll) { act.engine.stopPreview(); previewAll = false; }
        playingPad = -1;
        if (overlay != null) overlay.setVisibility(View.GONE);
        act.refreshLabels();
    }

    // ---------- carregar audio do aparelho ----------
    void pickAudio() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "application/ogg"});
        try { act.startActivityForResult(i, REQ_PICK); }
        catch (Exception e) { act.setStatus("Não consegui abrir o seletor de arquivos: " + e.getMessage()); }
    }

    void onPicked(Uri uri) {
        if (uri == null) return;
        try { act.getContentResolver().takePersistableUriPermission(uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
        final String name = displayName(uri);
        loading = true; refresh();
        act.setStatus("Carregando " + name + "…");
        new Thread(() -> {
            Engine.Sound snd = null; String err = null;
            try {
                byte[] bytes;
                try (InputStream in = act.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new java.io.IOException("não abriu o arquivo");
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) {
                        bos.write(buf, 0, n);
                        if (bos.size() > 120_000_000)
                            throw new java.io.IOException("arquivo grande demais (máx. 120 MB)");
                    }
                    bytes = bos.toByteArray();
                }
                // sem trim/normalize: waveform e cortes honestos, iguais ao arquivo
                snd = Decode.fromBytes(bytes, baseName(name), MAX_SEC, false);
                if (snd == null || snd.frames() < Engine.SR / 10)
                    err = "não consegui decodificar esse áudio (wav/mp3/flac/ogg/m4a)";
            } catch (Exception e) {
                err = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final Engine.Sound fsnd = snd; final String ferr = err;
            act.ui.post(() -> {
                loading = false;
                if (ferr != null || fsnd == null) {
                    refresh();
                    act.setStatus("Sampler: " + ferr);
                    Toast.makeText(act, "Sampler: " + ferr, Toast.LENGTH_LONG).show();
                    return;
                }
                setSource(fsnd, name, null);
                boolean capped = fsnd.frames() >= (MAX_SEC - 0.5) * Engine.SR;
                act.engine.stopPreview();
                act.setStatus("Sampler: " + name + " · " + fmtTime(fsnd.frames() / (double) Engine.SR)
                    + (capped ? " (primeiros 4:00)" : "")
                    + " · 16 fatias prontas pro Banco " + "ABCD".charAt(bank));
                applyToBank(bank, true, null);
                refresh();
            });
        }).start();
    }

    String displayName(Uri uri) {
        try (Cursor c = act.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Exception ignored) {}
        String seg = uri.getLastPathSegment();
        return seg == null ? "áudio" : seg;
    }

    static String baseName(String name) {
        String n = name == null ? "áudio" : name;
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0) n = n.substring(slash + 1);
        int dot = n.lastIndexOf('.');
        if (dot > 0) n = n.substring(0, dot);
        return n.isEmpty() ? "áudio" : n;
    }

    void setSource(Engine.Sound snd, String name, int[] savedCuts) {
        // fatias antigas saem dos pads: recarregar nao pede confirmacao
        // contra o proprio sampler anterior
        if (appliedBank >= 0) {
            Engine.Sound[] old = act.bankArray(appliedBank);
            for (int i = 0; i < 16; i++) if (old[i] == slices[i]) old[i] = null;
            if (appliedBank == 0) act.engine.refreshLivePadSounds();
        }
        source = snd;
        sourceName = name == null ? "" : name;
        String base = baseName(sourceName);
        if (base.length() > 18) base = base.substring(0, 18);
        for (int i = 0; i < 16; i++) {
            Engine.Sound s = new Engine.Sound(snd.data, snd.channels, (i + 1) + " " + base);
            s.edgeFadeFrames = 64; // ~1,3ms anti-clique nas bordas do corte
            s.sliceProc = procMask;
            slices[i] = s;
        }
        int total = snd.frames();
        if (savedCuts != null && savedCuts.length == 17) {
            System.arraycopy(savedCuts, 0, cuts, 0, 17);
            cuts[0] = Math.max(0, Math.min(cuts[0], total));
            for (int i = 1; i < 17; i++)
                cuts[i] = Math.max(cuts[i - 1] + 1, Math.min(cuts[i], total));
            cuts[16] = Math.min(total, Math.max(cuts[16], cuts[15] + 1));
        } else {
            for (int i = 0; i < 17; i++) cuts[i] = (int) ((long) total * i / 16);
        }
        updateSliceWindows();
        computePeaks();
        fitView();
        selected = 0;
        appliedBank = -1;
        playingPad = -1; previewAll = false;
    }

    void clearState() {
        source = null; sourceName = ""; procMask = 0; previewSound = null;
        for (int i = 0; i < 16; i++) slices[i] = null;
        appliedBank = -1; playingPad = -1; previewAll = false;
        peakMin = peakMax = null;
        refresh();
    }

    void computePeaks() {
        int frames = source.frames(), ch = source.channels;
        int buckets = 8192;
        peakMin = new float[buckets]; peakMax = new float[buckets];
        peakAbs = 0.0001f;
        for (int b = 0; b < buckets; b++) {
            int f0 = (int) ((long) frames * b / buckets);
            int f1 = Math.max(f0 + 1, (int) ((long) frames * (b + 1) / buckets));
            float mn = 0, mx = 0;
            for (int f = f0; f < f1 && f < frames; f++)
                for (int c = 0; c < ch; c++) {
                    float v = source.data[f * ch + c];
                    if (v < mn) mn = v;
                    if (v > mx) mx = v;
                }
            peakMin[b] = mn; peakMax[b] = mx;
            peakAbs = Math.max(peakAbs, Math.max(-mn, mx));
        }
    }

    void updateSliceWindows() {
        for (int i = 0; i < 16; i++) if (slices[i] != null) {
            slices[i].startFrame = cuts[i];
            slices[i].endFrame = cuts[i + 1];
        }
    }

    // ---------- banco / aplicar nos pads ----------
    boolean isApplied() {
        if (source == null || appliedBank != bank) return false;
        Engine.Sound[] arr = act.bankArray(bank);
        for (int i = 0; i < 16; i++) if (arr[i] != slices[i]) return false;
        return true;
    }

    boolean isSlice(int b, int pad, Engine.Sound snd) {
        return snd != null && appliedBank == b && pad >= 0 && pad < 16 && slices[pad] == snd;
    }

    boolean bankOccupiedByOthers(int b) {
        Engine.Sound[] arr = act.bankArray(b);
        for (int i = 0; i < 16; i++)
            if (arr[i] != null && arr[i] != slices[i]) return true;
        return false;
    }

    void chooseBank(int b) {
        if (source == null) {
            bank = b;
            act.setStatus("Sampler: Banco " + "ABCD".charAt(b) + " escolhido — carrega um áudio");
            refresh();
            return;
        }
        if (b == bank && isApplied()) {
            act.engine.currentBank = b; act.lastPad = selected;
            act.refreshLabels(); refresh();
            return;
        }
        applyToBank(b, true, null);
    }

    void applyToBank(int b, boolean confirm, Runnable after) {
        if (source == null) { act.setStatus("Sampler: carrega um áudio primeiro"); return; }
        if (confirm && bankOccupiedByOthers(b)) {
            AlertDialog dlg = new AlertDialog.Builder(act)
                .setTitle("Substituir o Banco " + "ABCD".charAt(b) + "?")
                .setMessage("As 16 fatias ocupam os 16 pads do Banco " + "ABCD".charAt(b)
                    + " e substituem os sons que estão lá. Os outros bancos não mudam.")
                .setPositiveButton("Substituir", (d, w) -> { doApply(b); if (after != null) after.run(); })
                .setNegativeButton("Cancelar", (d, w) -> refresh())
                .create();
            act.showDarkDialog(dlg);
            return;
        }
        doApply(b);
        if (after != null) after.run();
    }

    void doApply(int b) {
        if (appliedBank >= 0 && appliedBank != b) {
            Engine.Sound[] old = act.bankArray(appliedBank);
            for (int i = 0; i < 16; i++) if (old[i] == slices[i]) old[i] = null;
            if (appliedBank == 0) act.engine.refreshLivePadSounds();
        }
        bank = b; appliedBank = b;
        Engine.Sound[] arr = act.bankArray(b);
        for (int i = 0; i < 16; i++) {
            arr[i] = slices[i];
            act.assignments.remove(b + "_" + i);
            act.assignmentSounds.remove(b + "_" + i);
        }
        act.persistAssignments();
        if (b == 1) { // loops ligados passam a soar com as fatias
            act.engine.suspendLoopsForBankSwap();
            act.engine.resumeLoopsAfterBankSwap();
        }
        if (b == 0) act.engine.refreshLivePadSounds();
        act.engine.currentBank = b;
        act.lastPad = selected;
        act.engine.selectedBank = b;
        act.engine.selectedPad = selected;
        act.setStatus("Sampler: 16 fatias nos pads do Banco " + "ABCD".charAt(b)
            + " — toca nos pads do SMC ou da tela");
        refresh();
        act.refreshLabels();
    }

    // ---------- tocar / selecionar / pitch ----------
    /** Pad fisico com a tela do sampler aberta e no banco das fatias:
     *  toca na hora (sem quantize, sem ligar loop do Banco B). Fora
     *  disso devolve false e o padHit normal manda. */
    boolean handlePhysicalPad(int pad, float vel) {
        if (!visible() || source == null || !isApplied()) return false;
        if (act.engine.currentBank != bank) return false;
        selectAndPlay(pad, vel);
        return true;
    }

    void selectOnly(int pad) {
        selected = pad;
        act.lastPad = pad;
        act.engine.currentBank = bank;
        act.engine.selectedBank = bank;
        act.engine.selectedPad = pad;
        refresh();
        act.refreshSelPadLabel();
    }

    void selectAndPlay(int pad, float vel) {
        if (source == null) {
            act.setStatus("Sampler: carrega um áudio primeiro (botão Carregar áudio)");
            return;
        }
        if (!isApplied()) { applyToBank(bank, true, () -> selectAndPlay(pad, vel)); return; }
        selectOnly(pad);
        act.engine.auditionPad(bank, pad, vel);
        previewAll = false;
        playingPad = pad;
        playingStartMs = System.currentTimeMillis();
        playingDurMs = (cuts[pad + 1] - cuts[pad]) * 1000.0 / Engine.SR / pitchRate(pad);
        refresh();
        kickTick();
    }

    float pitchSt(int pad) { return (act.engine.padFx[bank][pad][4] - 0.5f) * 24f; }
    double pitchRate(int pad) { return Math.pow(2.0, pitchSt(pad) / 12.0); }

    void pitchStep(int dir) {
        if (source == null) { act.setStatus("Sampler: carrega um áudio primeiro"); return; }
        int from = pitchAll ? 0 : selected, to = pitchAll ? 15 : selected;
        for (int pad = from; pad <= to; pad++) {
            float cur = pitchSt(pad);
            float target = dir > 0 ? (float) Math.floor(cur + 0.001f) + 1
                                   : (float) Math.ceil(cur - 0.001f) - 1;
            target = Math.max(-12f, Math.min(12f, target));
            act.engine.padFx[bank][pad][4] = 0.5f + target / 24f;
            act.savePadFx(bank, pad);
        }
        refresh();
        act.refreshSelPadLabel();
    }

    void pitchZero() {
        if (source == null) { act.setStatus("Sampler: carrega um áudio primeiro"); return; }
        int from = pitchAll ? 0 : selected, to = pitchAll ? 15 : selected;
        for (int pad = from; pad <= to; pad++) {
            act.engine.padFx[bank][pad][4] = 0.5f;
            act.savePadFx(bank, pad);
        }
        refresh();
        act.refreshSelPadLabel();
    }

    /** Liga/desliga tirar voz (cancelamento de centro) ou tirar baixo
     *  (high-pass 180 Hz). Vale na hora pras 16 fatias e pro Ouvir
     *  tudo, sem copiar o audio e sem apagar nada: desligar volta o
     *  original. Nao e separacao de stems (ver ajuda). */
    void toggleProc(int bit) {
        if (source == null) { act.setStatus("Sampler: carrega um áudio primeiro"); return; }
        procMask ^= bit;
        for (int i = 0; i < 16; i++) if (slices[i] != null) slices[i].sliceProc = procMask;
        if (previewSound != null) previewSound.sliceProc = procMask;
        boolean on = (procMask & bit) != 0;
        if (bit == Engine.PROC_CENTER)
            act.setStatus(on
                ? (source.channels == 1
                    ? "Tirar voz ligado, mas esse áudio é MONO: não tem centro pra cancelar, não muda nada"
                    : "Tirar voz (centro) ligado: sai o que está no meio (voz, baixo, kick, snare) e fica o que está aberto — não é stem, reverb da voz fica")
                : "Tirar voz desligado — fatias de volta ao original");
        else
            act.setStatus(on
                ? "Tirar baixo (high-pass 180 Hz) ligado: corta o grave do baixo/kick, o resto fica — não separa baixo de outro grave"
                : "Tirar baixo desligado — fatias de volta ao original");
        refresh();
    }

    void toggleHearAll() {
        if (source == null) { act.setStatus("Sampler: carrega um áudio primeiro"); return; }
        if (previewAll) {
            act.engine.stopPreview(); previewAll = false; refresh(); return;
        }
        Engine.Sound whole = new Engine.Sound(source.data, source.channels, source.name);
        whole.startFrame = 0; whole.endFrame = source.frames(); // inteiro, sem janela NiFox
        whole.sliceProc = procMask; previewSound = whole;
        act.engine.previewSound(whole);
        playingPad = -1;
        previewAll = true;
        previewStartMs = System.currentTimeMillis();
        previewDurMs = source.frames() * 1000.0 / Engine.SR;
        refresh();
        kickTick();
    }

    void kickTick() {
        act.ui.removeCallbacks(tick);
        act.ui.postDelayed(tick, 50);
    }

    // ---------- cortes / zoom ----------
    int minSlice() {
        int region = Math.max(16, cuts[16] - cuts[0]);
        return Math.max(48, Math.min(1440, region / 32)); // 1ms..30ms
    }

    void dragCut(int idx, int frame) {
        if (source == null) return;
        int total = source.frames(), min = minSlice();
        int lo = idx == 0 ? 0 : cuts[idx - 1] + min;
        int hi = idx == 16 ? total : cuts[idx + 1] - min;
        cuts[idx] = Math.max(lo, Math.min(hi, frame));
        updateSliceWindows();
        selected = idx == 16 ? 15 : idx;
        act.lastPad = selected;
        act.engine.selectedBank = bank;
        act.engine.selectedPad = selected;
        refresh();
    }

    void equalize() {
        if (source == null) { act.setStatus("Sampler: carrega um áudio primeiro"); return; }
        int a = cuts[0], b = cuts[16];
        for (int i = 0; i < 17; i++) cuts[i] = a + (int) ((long) (b - a) * i / 16);
        updateSliceWindows();
        act.setStatus("Sampler: 16 fatias iguais entre " + fmtTime(a / (double) Engine.SR)
            + " e " + fmtTime(b / (double) Engine.SR));
        refresh();
    }

    void fitView() {
        viewStart = 0;
        viewEnd = source == null ? Engine.SR : source.frames();
    }

    void zoom(double factor) {
        if (source == null) return;
        double span = viewEnd - viewStart;
        double center = (cuts[selected] + cuts[selected + 1]) / 2.0;
        if (center < viewStart || center > viewEnd) center = (viewStart + viewEnd) / 2;
        double newSpan = Math.max(Engine.SR * 0.2,
            Math.min(source.frames(), span / factor));
        viewStart = center - newSpan / 2;
        viewEnd = center + newSpan / 2;
        clampView();
        refresh();
    }

    void clampView() {
        if (source == null) return;
        double span = viewEnd - viewStart, total = source.frames();
        if (span >= total) { viewStart = 0; viewEnd = total; return; }
        if (viewStart < 0) { viewStart = 0; viewEnd = span; }
        if (viewEnd > total) { viewEnd = total; viewStart = total - span; }
    }

    // ---------- projeto ----------
    void appendProject(StringBuilder sb) {
        if (source == null) return;
        sb.append("\nsampler=").append(bank).append('|')
          .append(sourceName.replaceAll("[|;=\\n\\r]", " ")).append('|');
        for (int i = 0; i < 17; i++) { if (i > 0) sb.append(','); sb.append(cuts[i]); }
        sb.append('|').append(selected).append('|').append(procMask);
    }

    boolean excludeAssignmentKey(String key) {
        return source != null && isApplied() && key.startsWith(bank + "_");
    }

    void writeProjectSource(File dir) throws Exception {
        File f = new File(dir, "sampler.wav");
        if (source == null) { if (f.exists()) f.delete(); return; }
        int ch = source.channels, frames = source.frames();
        try (java.io.BufferedOutputStream out =
                 new java.io.BufferedOutputStream(new FileOutputStream(f), 1 << 16)) {
            int dataLen = frames * ch * 2;
            out.write(new byte[]{'R', 'I', 'F', 'F'});
            write32(out, 36 + dataLen);
            out.write(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
            write32(out, 16); write16(out, 1); write16(out, ch);
            write32(out, Engine.SR); write32(out, Engine.SR * ch * 2);
            write16(out, ch * 2); write16(out, 16);
            out.write(new byte[]{'d', 'a', 't', 'a'});
            write32(out, dataLen);
            byte[] chunk = new byte[65536 * 2];
            int ci = 0, base = source.offset() * ch;
            for (int i = base; i < base + frames * ch; i++) {
                int v = (int) (Math.max(-1f, Math.min(1f, source.data[i])) * 32767f);
                chunk[ci++] = (byte) (v & 0xff);
                chunk[ci++] = (byte) ((v >> 8) & 0xff);
                if (ci == chunk.length) { out.write(chunk); ci = 0; }
            }
            if (ci > 0) out.write(chunk, 0, ci);
        }
    }

    private static void write16(java.io.OutputStream out, int v) throws Exception {
        out.write(v & 0xff); out.write((v >> 8) & 0xff);
    }
    private static void write32(java.io.OutputStream out, int v) throws Exception {
        write16(out, v); write16(out, v >> 16);
    }

    /** Restaura o sampler do projeto. Devolve nota pra somar no status. */
    String loadProject(java.util.Map<String, String> kv, File dir) {
        String v = kv.get("sampler");
        if (v == null || v.isEmpty()) { clearState(); return ""; }
        try {
            String[] parts = v.split("\\|", -1);
            int b = Math.max(0, Math.min(3, Integer.parseInt(parts[0])));
            String name = parts.length > 1 ? parts[1] : "áudio";
            int[] saved = new int[17];
            String[] cs = parts[2].split(",");
            for (int i = 0; i < 17 && i < cs.length; i++) saved[i] = Integer.parseInt(cs[i]);
            File f = new File(dir, "sampler.wav");
            if (!f.exists()) { clearState(); return " · sampler do projeto não achei (sampler.wav)"; }
            byte[] bytes = java.nio.file.Files.readAllBytes(f.toPath());
            Engine.Sound snd = Decode.fromBytes(bytes, baseName(name), MAX_SEC, false);
            if (snd == null) { clearState(); return " · sampler do projeto não decodificou"; }
            procMask = 0;
            if (parts.length > 4) {
                try { procMask = Integer.parseInt(parts[4])
                        & (Engine.PROC_CENTER | Engine.PROC_HP); }
                catch (Exception ignored) {}
            }
            setSource(snd, name, saved);
            if (parts.length > 3) {
                try { selected = Math.max(0, Math.min(15, Integer.parseInt(parts[3]))); }
                catch (Exception ignored) {}
            }
            doApply(b);
            return " · sampler: " + name + " (Banco " + "ABCD".charAt(b) + ")";
        } catch (Exception e) {
            clearState();
            return " · sampler do projeto falhou: " + e.getMessage();
        }
    }

    // ---------- formatacao / refresh ----------
    static String fmtTime(double sec) {
        int m = (int) (sec / 60);
        double s = sec - m * 60;
        return m + ":" + String.format(Locale.US, "%04.1f", s).replace('.', ',');
    }
    static String fmtDur(double sec) {
        return String.format(Locale.US, "%.2f s", sec).replace('.', ',');
    }
    static String fmtSt(float st) {
        if (Math.abs(st - Math.round(st)) < 0.01f) {
            int r = Math.round(st);
            return (r > 0 ? "+" : "") + r + " st";
        }
        return String.format(Locale.US, "%+.1f st", st).replace('.', ',');
    }

    void refresh() {
        act.ui.post(() -> {
            if (loadBtn != null) loadBtn.setText(loading ? "Carregando…" : "Carregar áudio");
            if (hearBtn != null) hearBtn.setText(previewAll ? "■ Parar" : "▶ Ouvir tudo");
            if (nameLabel != null) nameLabel.setText(source == null
                ? "Nenhum áudio carregado"
                : sourceName + " · " + fmtTime(source.frames() / (double) Engine.SR)
                    + " · Banco " + "ABCD".charAt(bank) + (isApplied() ? " ●" : " ○"));
            for (int b = 0; b < 4; b++) if (bankBtns[b] != null) {
                bankBtns[b].setText("Banco " + "ABCD".charAt(b)
                    + (b == bank ? (isApplied() ? " ●" : " ○") : ""));
                act.styleLight(bankBtns[b], b == bank);
            }
            if (infoLabel != null) infoLabel.setText(
                !statusOverride.isEmpty() && System.currentTimeMillis() < statusOverrideUntil
                ? statusOverride
                : source == null ? "—"
                : "PAD" + (selected + 1) + " · início " + fmtTime(cuts[selected] / (double) Engine.SR)
                    + " · " + fmtDur((cuts[selected + 1] - cuts[selected]) / (double) Engine.SR)
                    + " · pitch " + fmtSt(pitchSt(selected)));
            if (pitchLabel != null) {
                float st = pitchSt(selected);
                pitchLabel.setText("PAD" + (selected + 1) + " · "
                    + (Math.abs(st) < 0.01f ? "original" : fmtSt(st)));
            }
            if (noVoiceBtn != null) {
                boolean on = (procMask & Engine.PROC_CENTER) != 0;
                noVoiceBtn.setText("Tirar voz (centro) " + (on ? "●" : "○"));
                act.styleLight(noVoiceBtn, on);
            }
            if (noBassBtn != null) {
                boolean on = (procMask & Engine.PROC_HP) != 0;
                noBassBtn.setText("Tirar baixo (HP) " + (on ? "●" : "○"));
                act.styleLight(noBassBtn, on);
            }
            if (allBtn != null) {
                allBtn.setText(pitchAll ? "Todos ●" : "Todos ○");
                act.styleLight(allBtn, pitchAll);
            }
            for (int pad = 0; pad < 16; pad++) if (padBtns[pad] != null) {
                float st = source == null ? 0 : pitchSt(pad);
                padBtns[pad].setText(Math.abs(st) < 0.01f
                    ? String.valueOf(pad + 1)
                    : (pad + 1) + "\n" + fmtSt(st));
                padBtns[pad].setTextSize(Math.abs(st) < 0.01f ? 16 : 12);
                act.styleLight(padBtns[pad], pad == selected && source != null);
                if (pad == playingPad) {
                    padBtns[pad].setBackground(act.pillState(
                        MainActivity.C_AMBER, MainActivity.C_AMBER, MainActivity.C_AMBER, 6));
                    padBtns[pad].setTextColor(0xFF1B1C20);
                }
            }
            if (wave != null) wave.invalidate();
        });
    }

    // ---------- waveform ----------
    class WaveView extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int dragCut = -1;
        float downX, downY; double downViewStart;
        boolean panned;
        long downMs, lastTapMs; float lastTapX;

        WaveView(android.content.Context c) { super(c); }

        float plotL() { return act.dp(6); }
        float plotR() { return getWidth() - act.dp(6); }
        float xOf(double frame) {
            double span = Math.max(1, viewEnd - viewStart);
            return plotL() + (float) ((frame - viewStart) / span * (plotR() - plotL()));
        }
        double frameOf(float x) {
            double span = Math.max(1, viewEnd - viewStart);
            return viewStart + (x - plotL()) / Math.max(1, plotR() - plotL()) * span;
        }

        protected void onDraw(Canvas cv) {
            float l = plotL(), r = plotR(), t = act.dp(6), b = getHeight() - act.dp(6);
            float mid = (t + b) / 2, half = (b - t) / 2;
            p.setStyle(Paint.Style.FILL);
            p.setColor(MainActivity.C_PANEL);
            cv.drawRoundRect(new RectF(0, 0, getWidth(), getHeight()), act.dp(6), act.dp(6), p);
            if (source == null || peakMin == null) {
                p.setColor(MainActivity.C_BORDER);
                p.setStrokeWidth(1);
                cv.drawLine(l, mid, r, mid, p);
                for (int i = 1; i < 16; i++) {
                    float x = l + (r - l) * i / 16f;
                    cv.drawLine(x, t, x, b, p);
                }
                return;
            }
            // regioes das fatias
            for (int i = 0; i < 16; i++) {
                float x0 = Math.max(l, xOf(cuts[i])), x1 = Math.min(r, xOf(cuts[i + 1]));
                if (x1 <= x0) continue;
                if (i == playingPad) p.setColor(0x40E8A33D);
                else if (i == selected) p.setColor(0x335FA8CC);
                else if (i % 2 == 0) p.setColor(0xFF26272E);
                else continue;
                cv.drawRect(x0, t, x1, b, p);
            }
            // waveform (picos pre-calculados, escala pelo pico do arquivo)
            int buckets = peakMin.length;
            p.setStrokeWidth(Math.max(1f, act.dp(1) * 0.7f));
            for (float x = l; x < r; x += Math.max(1f, act.dp(1) * 0.7f)) {
                double f0 = frameOf(x), f1 = frameOf(x + Math.max(1f, act.dp(1) * 0.7f));
                int b0 = (int) Math.max(0, Math.min(buckets - 1, f0 / source.frames() * buckets));
                int b1 = (int) Math.max(b0, Math.min(buckets - 1, f1 / source.frames() * buckets));
                float mn = 0, mx = 0;
                for (int bb = b0; bb <= b1; bb++) {
                    mn = Math.min(mn, peakMin[bb]);
                    mx = Math.max(mx, peakMax[bb]);
                }
                boolean inRegion = f0 >= cuts[0] && f0 < cuts[16];
                p.setColor(inRegion ? MainActivity.C_ACCENT : MainActivity.C_MUTED);
                float y0 = mid - mx / peakAbs * half * 0.92f;
                float y1 = mid - mn / peakAbs * half * 0.92f;
                cv.drawLine(x, y0, x, Math.max(y0 + 1, y1), p);
            }
            // fora da regiao cortada: escurece
            p.setColor(0x66000000);
            float rx0 = xOf(cuts[0]), rx1 = xOf(cuts[16]);
            if (rx0 > l) cv.drawRect(l, t, Math.min(rx0, r), b, p);
            if (rx1 < r) cv.drawRect(Math.max(rx1, l), t, r, b, p);
            // linhas de corte + numero da fatia
            p.setTextSize(act.dp(10));
            p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            for (int i = 0; i < 17; i++) {
                float x = xOf(cuts[i]);
                if (x < l - 2 || x > r + 2) continue;
                boolean edge = i == 0 || i == 16;
                p.setColor(edge ? MainActivity.C_AMBER : 0xFFE8E9EC);
                p.setStrokeWidth(act.dp(edge ? 2 : 1.4f));
                cv.drawLine(x, t, x, b, p);
                // alca em cima e embaixo (onde o dedo pega)
                p.setStyle(Paint.Style.FILL);
                cv.drawRect(x - act.dp(3), t, x + act.dp(3), t + act.dp(7), p);
                cv.drawRect(x - act.dp(3), b - act.dp(7), x + act.dp(3), b, p);
                if (i < 16) {
                    float nx = xOf(cuts[i + 1]);
                    if (nx - x > act.dp(16)) {
                        p.setColor(i == selected ? MainActivity.C_AMBER : MainActivity.C_MUTED);
                        cv.drawText(String.valueOf(i + 1), x + act.dp(4), t + act.dp(16), p);
                    }
                }
            }
            // playhead
            double headFrame = -1;
            long now = System.currentTimeMillis();
            if (playingPad >= 0 && now - playingStartMs < playingDurMs)
                headFrame = cuts[playingPad]
                    + (now - playingStartMs) / 1000.0 * Engine.SR * pitchRate(playingPad);
            else if (previewAll && now - previewStartMs < previewDurMs)
                headFrame = (now - previewStartMs) / 1000.0 * Engine.SR;
            if (headFrame >= 0) {
                float x = xOf(headFrame);
                if (x >= l && x <= r) {
                    p.setColor(MainActivity.C_AMBER);
                    p.setStrokeWidth(act.dp(2));
                    cv.drawLine(x, t, x, b, p);
                }
            }
        }

        public boolean onTouchEvent(MotionEvent e) {
            if (source == null) return true;
            float x = e.getX(), y = e.getY();
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN: {
                    getParent().requestDisallowInterceptTouchEvent(true);
                    downX = x; downY = y; downMs = System.currentTimeMillis();
                    downViewStart = viewStart; panned = false; dragCut = -1;
                    float best = act.dp(18);
                    for (int i = 0; i < 17; i++) {
                        float d = Math.abs(x - xOf(cuts[i]));
                        if (d < best) { best = d; dragCut = i; }
                    }
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (dragCut >= 0) {
                        dragCut(dragCut, (int) Math.round(frameOf(x)));
                    } else if (Math.abs(x - downX) > act.dp(8)) {
                        panned = true;
                        double span = viewEnd - viewStart;
                        double shift = (downX - x) / Math.max(1, plotR() - plotL()) * span;
                        viewStart = downViewStart + shift;
                        viewEnd = viewStart + span;
                        clampView();
                        invalidate();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    long now = System.currentTimeMillis();
                    if (dragCut >= 0) {
                        int idx = dragCut; dragCut = -1;
                        int pad = idx == 16 ? 15 : idx;
                        // soltar o corte ouve a fatia: ajuste de ouvido
                        if (Math.abs(x - downX) > act.dp(4)) selectAndPlay(pad, 0.95f);
                        else { selected = pad; refresh(); }
                        return true;
                    }
                    if (!panned && now - downMs < 400) {
                        double frame = frameOf(x);
                        int pad = -1;
                        for (int i = 0; i < 16; i++)
                            if (frame >= cuts[i] && frame < cuts[i + 1]) { pad = i; break; }
                        boolean dbl = now - lastTapMs < 350 && Math.abs(x - lastTapX) < act.dp(30);
                        lastTapMs = now; lastTapX = x;
                        if (dbl && pad >= 0) {
                            selected = pad;
                            double sliceSpan = cuts[pad + 1] - cuts[pad];
                            if (viewEnd - viewStart > sliceSpan * 3) {
                                viewStart = cuts[pad] - sliceSpan * 0.2;
                                viewEnd = cuts[pad + 1] + sliceSpan * 0.2;
                                clampView();
                            } else fitView();
                            refresh();
                        } else if (pad >= 0) selectAndPlay(pad, 0.95f);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    dragCut = -1;
                    return true;
            }
            return true;
        }
    }
}
