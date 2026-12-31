# Contribuindo / Contributing

Issues e PRs bem-vindos — em português ou inglês.
*Issues and PRs welcome — in Portuguese or English.*

## Antes de abrir uma issue / Before filing an issue

- Diga o aparelho (celular + versão do Android) e como o SMC-PAD está
  conectado (BLE ou USB).
- Se for problema de MIDI, um print do Monitor MIDI do app ajuda demais.
- Descreva o que você fez, o que esperava e o que aconteceu.
- *Tell us your phone + Android version and how the SMC-PAD is connected
  (BLE or USB). For MIDI problems, a screenshot of the app's MIDI Monitor
  helps a lot. Describe what you did, expected and got.*

## Regras do repositório / Repository rules

- **Nenhum sample/áudio de terceiro** — nem em PR, nem anexado em issue, sem
  licença livre comprovada (CC0/equivalente) com a fonte citada. O repo é só
  código; o `.gitignore` bloqueia áudio de propósito. Não tente contornar.
- **Nada de presets/arquivos proprietários** de fabricante (`.spc` etc.).
- Rode `./build.sh` antes do PR — o build verifica as classes no DEX e tem
  que terminar com `apksigner OK`.
- **Latência é o critério nº 1**: mantenha o caminho do hit sem alocação
  pesada e sem trabalho desnecessário na thread de áudio.
- Projeto independente: não use logos/marcas da M-VAVE em contribuições.
- *No third-party audio, ever, without a proven free license and cited source.
  No proprietary manufacturer files. Run `./build.sh` before submitting.
  Latency is the #1 criterion: keep the hit path allocation-light. Don't use
  M-VAVE logos/trademarks in contributions.*

## Autor / Author

Deozin — Instagram [@unha.wav](https://www.instagram.com/unha.wav/) ·
Reddit [u/unha_wav](https://www.reddit.com/user/unha_wav/)
