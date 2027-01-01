<div align="center">

# 🎛️ SMC Pad Player

**Turn the M-Vave SMC-PAD 16 into a fingerdrumming instrument on Android — plug in and play.**

*Transforme o M-Vave SMC-PAD 16 num instrumento de fingerdrumming no Android — plugou, tocou.*

[![Version](https://img.shields.io/badge/version-v2.50-111111?style=flat-square)](https://github.com/unhawav/smc-pad-player)
[![MIT License](https://img.shields.io/badge/license-MIT-2ea44f?style=flat-square)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white)
[![Plain Java](https://img.shields.io/badge/Java-plain%2C%20no%20Gradle-ed8b00?style=flat-square&logo=openjdk&logoColor=white)
[![BLE and USB MIDI](https://img.shields.io/badge/MIDI-BLE%20%7C%20USB-6e40c9?style=flat-square)

**[English](#english) · [Português](#português)**

Made by **[@unha.wav](https://www.instagram.com/unha.wav/)** (dj unha) ·
Instagram [@unha.wav](https://www.instagram.com/unha.wav/) ·
Reddit [u/unha_wav](https://www.reddit.com/user/unha_wav/)

</div>

> [!WARNING]
> **Independent project, not affiliated with M-VAVE.** SMC Pad Player is not
> an official product, and is not endorsed or supported by M-VAVE or any
> hardware maker. "SMC-PAD 16" and "M-VAVE" are trademarks of their respective
> owners, mentioned only to indicate compatibility. Use at your own risk.
>
> *Projeto independente, sem afiliação com a M-VAVE. Não é um produto oficial,
> não é endossado nem suportado pela M-VAVE ou por qualquer fabricante de
> hardware. "SMC-PAD 16" e "M-VAVE" são marcas dos seus respectivos donos,
> citadas aqui só para indicar compatibilidade. Use por sua conta e risco.*

---

## English

A **native** Android app (plain Java, no Gradle, no AndroidX) that connects to
the **M-Vave SMC-PAD 16** over **Bluetooth MIDI (BLE)** or **USB** with
zero-config auto-mapping, low-latency audio and a UI that mirrors the hardware:
16 pads, 8 knobs and buttons exactly where they are on the device.

It started from a simple frustration: the controller is great and cheap, but
there was no decent app to actually play it on a phone. So it became a real
instrument — kits, loops, sampler, MPC-style recording and a step sequencer,
all in your pocket.

| | |
|---|---|
| 🎛️ **Hardware** | M-Vave SMC-PAD 16 — 16 pads, 8 knobs, banks A–D |
| 🔌 **Connection** | Bluetooth MIDI (BLE) or USB MIDI, zero setup |
| 📱 **Android** | 8.0 or newer (minSdk 26), native plain-Java app |
| 🥁 **Inside** | 5 kits, loops, sampler, MPC-style recording, step sequencer |
| 🎚️ **Latency** | Low-latency AudioTrack, dedicated audio thread, DSP in Java |
| 📄 **License** | [MIT](LICENSE) — truly open source |

### ✨ Features

- **True plug & play** — BLE MIDI and USB MIDI auto-detected; pads, knobs
  (CC30–45) and buttons mapped with zero setup. Velocity preserved, on-screen
  touch always works.
- **Hardware-mirroring UI** — big pads in the center lighting up on hit, knobs
  on the left, transport column on the right.
- **8 knobs = 8 perform FX** — DJ filter, reverb, BPM-synced delay, quantized
  chop/stutter, pitch ±12, crush/drive, synced trance gate and flanger. Turn
  the hardware knob or drag on screen.
- **Banks A–D** — drums, loops (bar-quantized on/off with time-stretch to
  BPM), voice & chop, and a free bank. The hardware Pad Bank syncs with the app.
- **5 kits** (Boombap/Dusty 92, Trap 808 140, Funk/Percussion 130,
  Electronic/House 124, Bounce 98), each with 16 loops generated from its own
  pads on Bank B — no repeated pads.
- **♪ Loops** — dedicated tab with search: **Strings + Bass** pairs as separate
  stems (melody on one pad, bass on the next, same key/BPM), Bank B loops and
  your own imported loops.
- **Import your own pack** — sample ZIP read on-device, sorted by
  category/folder (beats, drum hits, loops, multis…), persistent library,
  blank-kit builder, per-pad sample picker with preview.
- **Sampler** — chop any loop/sample into 8 or 16 boom-bap-style slices, with
  vocal/bass removal. Clicking a loop opens it straight in the Sampler
  (Bank D, so drums/loops/voice banks stay untouched), with pair preview,
  bass chopping and whole-loop-to-pad actions right on the loop's row.
- **Sampler, pro controls** — original key detection with confidence, target
  pitch display (Am +3 st → Cm), per-chop attack/release/volume/filter and
  time-stretch (50%–200% duration, pitch unchanged), apply-to-all-16, and a
  choke toggle: a new chop cuts the previous one, drums never choke each
  other. Large MP3s load with streaming decode and a memory cap with a clear
  warning instead of crashing.
- **Per-pad sound shaping** — every pad has its own volume, 8-band EQ and FX;
  copy EQ/FX from any pad to any other. Master stays global.
- **Bank latch** — hold PAD BANK + top-row pad to lock banks A/B/C/D (the
  hardware bank is momentary; the app latches it), so chops in C/D stay
  playable from the physical pads. Recorded notes remember their bank:
  record and play chops over drums, each note sounding from its own bank,
  and playback lights only light the active bank.
- **Autosave** — the full session (kit, bank, BPM/swing, track with per-note
  banks, sampler chops, per-pad EQ/FX/volume, loops, mute/solo) restores on
  reopen, no reloading. Named projects stay manual and separate — autosave
  never overwrites them.
- **Categorized main screen** — Sounds / Create / Project / Settings tabs
  with compact options inside each; transport (Play/Stop/REC/**Track**/BPM),
  knobs, banks A–D and the 16 pads always stay visible, with the Track
  button highlighted so the track editor is never buried in a menu. The
  "More" screen is category cards you swipe through.
- **Knobs that feel right** — proportional, velocity-sensitive response with
  no dead zone: slow turns are fine-grained, fast turns sweep, direction
  changes respond instantly.
- **MPC-style live recording** — REC/Overdub, TC (1/32–1/8 quantization or
  free), swing, quantize already-recorded hits, on-screen erase, undo/redo,
  independent bars, ready-made boom bap patterns, WAV export, saved projects.
- **Step sequencer** — 32 steps per bar, per-kit grooves, BPM/swing, note repeat.
- **Details that matter while playing** — full velocity, automatic silence
  trim and normalization, per-pad mono retrigger, per-pad volume, FULL LEVEL,
  kits/assignments persist between launches.
- **Latency taken seriously** — low-latency AudioTrack, preloaded float
  buffers, dedicated audio thread, DSP in Java (no NDK).

### Changelog

**v2.51–v2.58 (in testing)**
- Playback lights now follow recorded notes from any bank, including the
  physical pad LEDs.
- New Project button (clears patterns, keeps your kit).
- 14 ready kits, including synthesized TR-808 and TR-909, boom bap and
  dusty fingers — no sample packs to assemble.
- Exportable MIDI monitor log (copy or send as .txt), for debugging
  knob behavior on real hardware.
- Known issue, still open: pausing mid-turn and resuming can make the
  knobs respond wrong. Fix in progress, tested on device before release.

### 📸 Screenshots

*Coming soon — main screen, Record, ♪ Loops and Library. Demo video on the way too.*

### 📲 Install

Download the APK from the Releases page *(once published)*, open it on your
phone and allow "install from unknown sources" for the app opening the file.
Android 8.0+ (minSdk 26). Permissions: Bluetooth (BLE MIDI), microphone
(voice/chop recording), and location only on Android ≤ 10 (legacy BLE requirement).

### 🛠️ Build from source

Requires **JDK 17** and the **Android SDK** (build-tools 34.0.0, platform
android-34). No Gradle: `javac + aapt2 + d8 + zipalign + apksigner`, with DEX
class verification.

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_SDK=/path/to/android-sdk
./build.sh
# Debug-signed APK (generated locally) at build/smc-pad-player.apk
```

### 🎧 About samples (important)

This repository is **code only — no third-party samples are versioned here**,
not even freely licensed ones. The official build's kits and Strings+Bass
loops use **CC0** (public domain) material, but the audio files stay out of the
repo on purpose: `.gitignore` blocks audio files in every folder.

In practice, a build from this source alone opens fine, but the built-in kits
and stems come up empty. You have three options:

1. **Import your own sample ZIP** inside the app (recommended — it's the main flow);
2. Drop your own files locally in the expected layout —
   [`app/src/main/assets/kits/README.md`](app/src/main/assets/kits/README.md) and
   [`app/src/main/assets/loops/README.md`](app/src/main/assets/loops/README.md);
3. Use the official APK from Releases, which ships with the CC0 kits embedded.

Please don't attach third-party samples, presets or files to issues/PRs without
a proven free license. See [CONTRIBUTING.md](CONTRIBUTING.md).

### If it helped you, spread the word 🙏

The SMC-PAD 16 is a controller lots of people own and few can use well on a
phone. If this app unlocked yours, the biggest support is **telling people**:

- ⭐ Star the repository — it helps other SMC-PAD owners find it.
- 📣 Share it where fingerdrummers/beatmakers hang out (groups, forums,
  controller communities) — an honest post about what worked for you beats
  any ad.
- 🎥 Posted a video playing with it? Tag **[@unha.wav](https://www.instagram.com/unha.wav/)**
  on Instagram — I'd love to see it (and repost, with your OK).
- 🐛 Found a bug or have an idea? Open an issue with your device, Android
  version and what happened. PRs welcome.

No spam, no pressure: just tell whoever has this controller sitting in a
drawer. That person is exactly who this app exists for.

### Support the project ☕

The app is free and open source, built in spare time. If it was worth
something to you and you'd like to give back, any amount helps keep the
project alive (and funds the next kit's coffee):

**Pix (random key, Brazil):**

```
a597ecc8-9c6c-4bc6-abbe-7b683bd42657
```

Donating is entirely optional — using, sharing and contributing is already
plenty of support. Thank you!

### 🗺️ Roadmap

- **Community plugins** — a plugin system so the community can build and
  share its own **synths and FX** for the app: new instruments and effects
  made by whoever wants to contribute, not just the built-in ones.
- **Documentation** — proper docs are coming: how the app is structured, how
  to build it, and how to write a plugin once the plugin system lands.

No fixed dates — this is a spare-time project. Ideas and PRs are welcome in
the issues.

### 📄 License

[MIT](LICENSE) — use, modify and distribute freely, keeping the copyright
notice. The code is MIT; samples you import remain their owners' property
under their own licenses.

### 👤 Author

**Deozin — [@unha.wav](https://www.instagram.com/unha.wav/)** (dj unha),
rap/trap producer from Sorocaba, Brazil. Beats, visualizers and this app:
[instagram.com/unha.wav](https://www.instagram.com/unha.wav/) ·
Reddit: [u/unha_wav](https://www.reddit.com/user/unha_wav/)

---

## Português

App Android **nativo** (Java puro, sem Gradle e sem AndroidX) que conecta no
**M-Vave SMC-PAD 16** por **Bluetooth MIDI (BLE)** ou **USB**, com mapeamento
automático zero-configuração, áudio de baixa latência e interface espelhando o
hardware: 16 pads, 8 knobs e botões no mesmo lugar do aparelho físico.

Nasceu de uma frustração simples: o controlador é ótimo e barato, mas não tinha
um app decente pra tocar ele no celular. Então virou um instrumento de verdade:
kits, loops, sampler, gravação estilo MPC e sequenciador — tudo no bolso.

| | |
|---|---|
| 🎛️ **Hardware** | M-Vave SMC-PAD 16 — 16 pads, 8 knobs, bancos A–D |
| 🔌 **Conexão** | Bluetooth MIDI (BLE) ou USB MIDI, zero configuração |
| 📱 **Android** | 8.0 ou mais novo (minSdk 26), app nativo em Java puro |
| 🥁 **Dentro** | 5 kits, loops, sampler, gravação estilo MPC, sequenciador |
| 🎚️ **Latência** | AudioTrack low-latency, thread de áudio dedicada, DSP em Java |
| 📄 **Licença** | [MIT](LICENSE) — código aberto, de verdade |

### ✨ Recursos

- **Plug & play de verdade** — BLE MIDI e USB MIDI detectados sozinhos; pads,
  knobs (CC30–45) e botões mapeados sem configurar nada. Velocity preservada,
  toque na tela sempre funciona.
- **Interface espelhando o hardware** — pads grandes no centro acendendo no hit,
  knobs à esquerda, coluna de transporte à direita.
- **8 knobs = 8 FX performáticos** — filtro DJ, reverb, delay sync no BPM,
  chop/stutter quantizado, pitch ±12, crush/drive, gate trance sync e flanger.
  Gira no aparelho ou arrasta na tela.
- **Bancos A–D** — bateria, loops (liga/desliga quantizado no compasso, com
  time-stretch pro BPM), voz & chop e banco livre. Pad Bank do hardware
  sincroniza com o app.
- **5 kits** (Boombap/Dusty 92, Trap 808 140, Funk/Percussão 130,
  Eletrônico/House 124, Bounce 98), cada um com 16 loops gerados dos próprios
  pads no Banco B — nenhum pad repetido.
- **♪ Loops** — aba própria com busca: pares **Cordas + Baixo** em stems
  separados (melodia num pad, baixo no vizinho, mesmo tom/BPM), loops do
  Banco B e os seus loops importados.
- **Importe seu pack** — ZIP de samples lido no aparelho, classificado por
  categoria/pasta (Beats, drum hits, loops, multis…), biblioteca persistente,
  montar kit em branco, escolher sample por pad com preview.
- **Sampler** — chopa qualquer loop/sample em 8 ou 16 fatias estilo boom bap,
  com tirar voz/baixo do material. Clicar num loop abre ele direto no
  Sampler (Banco D, sem pisar bateria/loops/voz), com ouvir o par, choppar
  o baixo e mandar o loop inteiro pra um pad direto na linha do loop.
- **Sampler, controles pro** — detecção do tom original com % de confiança,
  pitch mostrando o tom alvo (Am +3 st → Cm), attack/release/volume/filter
  por chop e time-stretch (50%–200% de duração sem mudar o tom), aplicar em
  todos os 16 pads, e botão de choke: chop novo corta o anterior, bateria
  nunca corta bateria. MP3 grande carrega com decode streaming e teto de
  memória com aviso claro, sem crashar.
- **Som por pad** — cada pad tem volume, EQ de 8 bandas e FX próprios; dá
  pra copiar EQ/FX de qualquer pad pra qualquer outro. Master continua
  global.
- **Latch de banco** — segurar PAD BANK + pad da fileira de cima trava os
  bancos A/B/C/D (no hardware o banco é momentâneo; o app trava), então os
  chops do C/D ficam tocáveis nos pads físicos. Nota gravada guarda o banco
  dela: grava e toca chop sobre bateria, cada nota soando do seu banco, e a
  luz do playback só acende no banco ativo.
- **Autosave** — a sessão completa (kit, banco, BPM/swing, trilha com banco
  das notas, chops do sampler, EQ/FX/volume por pad, loops, mute/solo)
  restaura ao reabrir, sem recarregar nada. Projeto com nome continua manual
  e separado — autosave nunca sobrescreve.
- **Principal em abas** — Sons / Criar / Projeto / Ajustes, com as opções
  compactas dentro de cada aba; transporte (Play/Stop/REC/**Trilha**/BPM),
  knobs, bancos A–D e os 16 pads sempre visíveis, com o botão Trilha em
  destaque pra nunca ficar enterrado em menu. O "Mais" virou cards por
  categoria deslizando.
- **Knobs com sensação certa** — resposta proporcional e sensível à
  velocidade, sem zona morta: giro devagar é fino, giro rápido varre,
  inversão de direção responde na hora.
- **Gravar ao vivo estilo MPC** — REC/Overdub, TC (quantização 1/32–1/8 ou
  livre), swing, quantizar hits já gravados, apagar na tela, undo/redo,
  compassos independentes, patterns boom bap prontos, exportar WAV e salvar
  projetos.
- **Sequenciador de steps** — 32 passos por compasso, groove por kit,
  BPM/swing, note repeat.
- **Detalhes que importam tocando** — velocity máxima, trim de silêncio e
  normalização automáticos, retrigger mono por pad, volume por pad,
  FULL LEVEL, persistência de kits/atribuições entre aberturas.
- **Latência levada a sério** — AudioTrack em modo low-latency, buffers
  pré-carregados em float, thread de áudio dedicada, DSP em Java (sem NDK).

### Changelog

**v2.51–v2.58 (em teste)**
- Luzes do playback seguem as notas gravadas de qualquer banco,
  inclusive o LED físico dos pads.
- Botão Novo projeto (limpa os padrões, mantém o kit).
- 14 kits prontos, incluindo TR-808 e TR-909 sintetizados, boom bap e
  dusty fingers — sem montar pack na mão.
- Log do monitor MIDI exportável (copiar ou enviar em .txt), pra
  depurar o comportamento dos knobs no hardware real.
- Problema conhecido, ainda aberto: pausar no meio do giro e retomar
  pode fazer os knobs responderem errado. Correção em andamento,
  testada no aparelho antes de publicar.

### 📸 Screenshots

*Em breve — prints da tela principal, Gravar, ♪ Loops e Biblioteca.*
*(Vídeo de demonstração também a caminho.)*

<!--
| Principal | Gravar | ♪ Loops | Biblioteca |
|---|---|---|---|
| ![Principal](docs/screenshots/01-principal.png) | ![Gravar](docs/screenshots/02-gravar.png) | ![Loops](docs/screenshots/03-loops.png) | ![Biblioteca](docs/screenshots/04-biblioteca.png) |
-->

### 📲 Instalação

Baixe o APK da página de Releases *(quando publicada)*, abra no celular e
permita "instalar de fontes desconhecidas" para o app que abrir o arquivo.
Android 8.0+ (minSdk 26). Permissões: Bluetooth (MIDI BLE), microfone (gravar
voz/chop) e localização apenas no Android ≤ 10 (exigência antiga do BLE).

### 🛠️ Build a partir do código

Requer **JDK 17** e **Android SDK** (build-tools 34.0.0, platform android-34).
Sem Gradle: `javac + aapt2 + d8 + zipalign + apksigner`, com verificação de
classes no DEX.

```bash
export JAVA_HOME=/caminho/do/jdk17
export ANDROID_SDK=/caminho/do/android-sdk
./build.sh
# APK assinado (debug, gerado localmente) em build/smc-pad-player.apk
```

### 🎧 Sobre os samples (importante)

Este repositório é **só código — nenhum sample de terceiro é versionado aqui**,
nem mesmo os de licença livre. Os kits e os loops Cordas+Baixo da versão
oficial usam material **CC0** (domínio público), mas os arquivos de áudio ficam
fora do repo de propósito: o `.gitignore` bloqueia qualquer áudio em qualquer
pasta.

Na prática, um build feito só deste código abre normalmente, mas os kits
embutidos e os stems vêm vazios. Você tem três caminhos:

1. **Importar seu próprio ZIP** de samples dentro do app (recomendado — é o
   fluxo principal);
2. Colocar seus arquivos localmente no layout esperado —
   [`app/src/main/assets/kits/README.md`](app/src/main/assets/kits/README.md) e
   [`app/src/main/assets/loops/README.md`](app/src/main/assets/loops/README.md);
3. Usar o APK oficial das Releases, que já vem com os kits CC0 embutidos.

Não envie samples, presets ou arquivos de terceiros em issues/PRs sem licença
livre comprovada. Ver [CONTRIBUTING.md](CONTRIBUTING.md).

### Se isso te ajudou, espalha a palavra 🙏

O SMC-PAD 16 é um controlador que muita gente tem e pouca gente consegue usar
bem no celular. Se o app destravou o seu, o maior apoio é **divulgar**:

- ⭐ Dê uma estrela no repositório — ajuda outros donos de SMC-PAD a achar.
- 📣 Compartilhe onde o pessoal de fingerdrumming/beatmaking se reúne
  (grupos, fóruns, comunidades do controlador) — um post honesto contando o
  que funcionou pra você vale mais que qualquer anúncio.
- 🎥 Postou um vídeo tocando com ele? Marca **[@unha.wav](https://www.instagram.com/unha.wav/)**
  no Instagram — quero ver (e repostar, com seu ok).
- 🐛 Achou bug ou tem ideia? Abre uma issue com aparelho, versão do Android e
  o que aconteceu. PRs são bem-vindos.

Sem spam, sem forçar: só conta pra quem tem o controlador e tá com ele parado
na gaveta. É exatamente pra essa pessoa que o app existe.

### Apoie o projeto ☕

O app é gratuito e open source, feito nas horas vagas. Se ele valeu alguma
coisa pra você e quiser retribuir, qualquer valor ajuda a manter o projeto
vivo (e o café do próximo kit):

**Pix (chave aleatória):**

```
a597ecc8-9c6c-4bc6-abbe-7b683bd42657
```

Doação é totalmente opcional — usar, divulgar e contribuir já é apoio de
sobra. Obrigado!

### 🗺️ Roadmap

- **Plugins da comunidade** — um sistema de plugins pra comunidade criar e
  compartilhar seus próprios **synths e FX** pro app: instrumentos e efeitos
  novos feitos por quem quiser contribuir, não só os que já vêm embutidos.
- **Documentação** — docs de verdade estão a caminho: como o app é
  estruturado, como fazer o build e como escrever um plugin quando o sistema
  de plugins chegar.

Sem data fechada — é um projeto feito nas horas vagas. Ideias e PRs são
bem-vindos nas issues.

### 📄 Licença

[MIT](LICENSE) — use, modifique e distribua livremente, mantendo o aviso de
copyright. O código é MIT; samples que você importar continuam sendo dos
respectivos donos e sob as licenças deles.

### 👤 Autor

**Deozin — [@unha.wav](https://www.instagram.com/unha.wav/)** (dj unha),
produtor de rap/trap de Sorocaba/SP. Beats, visualizers e esse app:
[instagram.com/unha.wav](https://www.instagram.com/unha.wav/) ·
Reddit: [u/unha_wav](https://www.reddit.com/user/unha_wav/)

---

<div align="center">

**SMC Pad Player v2.50** · made by [@unha.wav](https://www.instagram.com/unha.wav/) 🎧

*Plug in and play. / Plugou, tocou.*

</div>
