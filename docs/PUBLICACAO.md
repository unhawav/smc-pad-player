# Checklist de publicação (uso do mantenedor)

Estado: repo preparado localmente a partir do código **v2.41**
(versionCode 43). **Nada foi publicado** — sem `git init`, sem push, sem
release. Publicar é decisão do Deozin, na hora que ele quiser.

## Falta dele antes de publicar

- [ ] **Username do GitHub** (conta onde o repo vai morar; nome sugerido do
      repo: `smc-pad-player`)
- [ ] **Chave Pix** — preencher na seção "Apoie o projeto / Support" do
      README (procurar `TODO(deozin)`)
- [ ] **Conta Ko-fi** (se quiser) — README + descomentar `.github/FUNDING.yml`
- [ ] **Screenshots** — soltar em `docs/screenshots/` (lista lá dentro) e
      descomentar a tabela no README
- [ ] **Vídeo de demonstração** (30–60 s tocando) — Instagram @unha.wav e/ou
      anexo da Release; linkar no README
- [ ] Decidir se a Release leva o **APK oficial com kits CC0 embutidos**
      (recomendado: é a experiência completa; o código-fonte segue sem áudio)

Já resolvido: Instagram [@unha.wav](https://www.instagram.com/unha.wav/) e
Reddit [u/unha_wav](https://www.reddit.com/user/unha_wav/) linkados no README
e no CONTRIBUTING.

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

## Passo a passo quando ele der o ok (não fazer sem ele pedir)

1. Preencher os TODOs acima (`grep -rn "TODO(deozin)" .`).
2. `git init`, primeiro commit, criar o repo no GitHub dele e push.
3. Colar descrição + topics + website no "About"; ativar Issues.
4. Release `v2.41` com o APK oficial (kits CC0 embutidos) + notas curtas
   PT/EN + screenshots/vídeo.
5. Post de divulgação: Instagram @unha.wav + Reddit u/unha_wav nas
   comunidades de fingerdrumming/beatmaking/controladores — post honesto,
   sem spam (o README já tem o pedido educado de divulgação).
