# Publicação — estado atual

Publicado em 2026-12-30 (horário de Brasília):
**https://github.com/unhawav/smc-pad-player** — público, branch `main`,
código **v2.41** (versionCode 43), licença MIT, README PT/EN.

## Pendências do mantenedor

- [ ] **Ícones PNG** (`app/src/main/res/mipmap-*/ic_launcher*.png`, 10 arquivos):
      o conector usado no push só aceita arquivos de texto (UTF-8), então os
      ícones ficaram de fora — sem eles o build a partir do repo não fecha
      (o `AndroidManifest.xml` referencia `@mipmap/ic_launcher`).
      Subir pelo GitHub web (Add file → Upload files) ou via git local.
- [ ] **About do repo** (descrição, website, topics): sem ferramenta no
      conector — preencher na engrenagem do "About" na página do repo.
      Sugestões abaixo.
- [ ] **Chave Pix / Ko-fi** — README está com "em breve"; preencher quando
      existirem e ativar `.github/FUNDING.yml`.
- [ ] **Screenshots** em `docs/screenshots/` + descomentar a tabela no README.
- [ ] **Vídeo de demonstração** (30–60 s tocando) — Instagram @unha.wav e/ou
      anexo da Release; linkar no README.
- [ ] **Release `v2.41`** com o APK oficial (kits CC0 embutidos) + notas
      PT/EN. O código-fonte segue sem áudio.

## Descrição sugerida do repo (campo "About")

PT: `App Android nativo pra tocar o M-Vave SMC-PAD 16: BLE/USB MIDI plug & play, kits, loops, sampler e gravação estilo MPC. Por @unha.wav. Projeto independente, sem afiliação com a M-VAVE.`

EN: `Native Android app for the M-Vave SMC-PAD 16: plug & play BLE/USB MIDI, kits, loops, sampler and MPC-style recording. By @unha.wav. Independent project, not affiliated with M-VAVE.`

Website do "About": `https://www.instagram.com/unha.wav/`

## Topics sugeridos (GitHub)

```
android  midi  ble-midi  fingerdrumming  beatmaking  sampler
mpc  boom-bap  music-production  java  open-source  smc-pad
m-vave  drum-machine  looper  music
```

(Máximo de 20 topics; os 16 acima cabem. `m-vave`/`smc-pad` são só para
descoberta — o disclaimer de não-afiliação está no topo do README.)

## Divulgação

Instagram @unha.wav + Reddit u/unha_wav nas comunidades de
fingerdrumming/beatmaking/controladores — post honesto, sem spam
(o README já tem o pedido educado de divulgação).
