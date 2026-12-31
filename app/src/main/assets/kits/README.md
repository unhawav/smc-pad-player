# Kits embutidos — layout local (áudio fora do repo)

Este repositório **não versiona nenhum arquivo de áudio** (ver `.gitignore`).
Os 5 kits da versão oficial usam samples CC0, mas os `.wav` ficam só na
máquina de quem builda. Sem eles o app abre normalmente e avisa que o kit
carregou 0/16 pads — importe seu ZIP dentro do app ou coloque seus arquivos
neste layout:

```
assets/kits/
  boombap/   p01.wav … p16.wav   (92 BPM)
  trap808/   p01.wav … p16.wav   (140 BPM)
  funk/      p01.wav … p16.wav   (130 BPM)
  house/     p01.wav … p16.wav   (124 BPM)
  bounce/    p01.wav … p16.wav   (98 BPM)
```

Ordem dos pads (p01–p16): kick, kick 2, snare, clap, hat, open hat, perc,
perc 2, bass/808 ×4 (pads 9–12, mesmo som em alturas diferentes), tom, perc 3,
prato, FX — os rótulos exatos por kit estão em `KIT_LABELS` no
`MainActivity.java`. WAV mono/estéreo comum; o app faz trim de silêncio e
normalização na carga.

Use só material seu ou de licença livre comprovada (CC0/equivalente). Não
commita áudio aqui — o `.gitignore` bloqueia, e é de propósito.
