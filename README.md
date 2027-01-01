# Bojo

App Android de pedais de ambiência para violão: recebe uma cópia do violão pela Valeton GP-180 (USB-C) e devolve só o reverb e o delay, em paralelo. O som seco nunca passa pelo tablet.

Projeto completo: [docs/PROJETO.md](docs/PROJETO.md). Regras para quem mexe no código: [CLAUDE.md](CLAUDE.md).

## Instalar no tablet

1. Abra a página **Releases** deste repositório no navegador do tablet e baixe o `Bojo-0.1.N.apk` mais recente.
2. Toque no arquivo baixado. Na primeira vez, o Android pede para liberar "instalar apps desconhecidos" para o navegador.
3. Versões novas instalam por cima e mantêm os presets.

## Como é compilado

Cada push na branch `main` roda o workflow `.github/workflows/apk.yml`, que compila e assina o APK. A chave de assinatura fica nos Secrets do repositório (`BOJO_KEYSTORE_BASE64`, `BOJO_KEYSTORE_PASSWORD`, `BOJO_KEY_ALIAS`, `BOJO_KEY_PASSWORD`) e nunca vai para o código. Sem a mesma chave, o Android não aceita a atualização por cima.

## Etapa atual

**Etapa 8 — editor no PC:** ajustar os timbres na tela grande do computador, com o som saindo do tablet. Não se instala nada no PC.
1. No tablet, toque em **Editor no PC** (barra de baixo) e ligue a chave. Aparecem o endereço (por exemplo `http://192.168.0.12:8080`), um QR code e um código de 4 números.
2. No PC, ligado na **mesma rede Wi-Fi**, abra esse endereço no navegador (Chrome, Edge, Firefox ou Safari) e digite o código. O navegador lembra do pareamento; "Código novo" no tablet desconecta todos os PCs.
3. O PC mostra a mesma tela: visor com as setas ‹ › e a lista de presets (clique no visor), cenas A–H, os pedais com footswitch e 4 knobs, o ajuste fino (clique no corpo do pedal: todos os knobs, Persist, Freeze, escolher ou enviar o IR, tirar da cadeia), a cadeia com o "+" e arrastar para mudar a ordem, Tap, Salvar (nome, patch, salvar como novo) e Meus arquivos (baixar e abrir presets .json, enviar e apagar IRs .wav).
- Knobs: arrastar girando, roda do mouse (Shift = passo fino), duplo clique volta ao padrão. Teclado: ← → trocam de preset, A–H trocam de cena.
- Cada mudança fica guardada no tablet na hora. Se o Wi-Fi cair, o som não muda e a página reconecta sozinha.
- **Atualizar o app pelo editor:** em Meus arquivos → "Enviar APK novo…", escolha o `Bojo-local.apk`. O tablet confere se é o Bojo com a mesma chave e abre a instalação do Android: lá, toque em Atualizar (na primeira vez, o Android pede para permitir que o Bojo instale apps). Presets, cenas e IRs continuam. O app reinicia com o editor ligado; é só digitar o código novo no navegador.
- **Celular:** o app também roda num celular deitado. A tela do tablet encolhe por igual para caber e as barras do sistema somem (puxe da borda para ver). A página do editor se ajusta ao navegador do celular, em pé ou deitado.
- Segurança: só aparelhos da rede local abrem a página (qualquer endereço de fora recebe "proibido"), nada funciona sem o código, 5 códigos errados travam por 30 s, e o servidor só roda com a chave ligada. A permissão de rede do Android serve só para isso: o app continua sem acessar a internet. No palco, pode deixar desligado.

**Etapa 7 — ensaio geral:** roteiro do ensaio em [docs/ENSAIO.md](docs/ENSAIO.md). Antes do ensaio, uma revisão para o uso ao vivo:
- Trocar de preset entre músicas não corta mais a cauda dos pedais que existem nos dois presets (o mesmo pedal, por exemplo de um "Salvar como novo"): ele continua soando com os knobs do preset novo. Os outros somem em 0,1 s, sem estalo. Freeze não passa para o preset seguinte.
- A troca de preset pelo pé ou pela GP-180 não relê mais todos os arquivos de preset, e salvar depois de girar um knob só relê a lista quando o nome ou o patch muda.

Os ajustes finais de som e de visual vêm do que for notado no ensaio.

**Etapa 6 — controle pelo pé:** o botão do Chocolate na barra de baixo abre a janela de MIDI.
- **M-Vave Chocolate (Bluetooth):** "Procurar" acha o aparelho e um toque conecta. O app lembra dele e reconecta sozinho quando ele liga ou volta a ficar perto.
- **Botões do pé:** cada botão tem uma ação ao apertar e outra ao segurar (0,6 s). "Aprender" liga o botão à próxima pisada (Chocolate ou GP-180). Entende os dois jeitos de footswitch mandar CC (momentâneo e alternado), além de Program Change e nota. Mapa inicial do projeto: A cena anterior, B próxima cena, C liga/desliga o 2º pedal, D Freeze (segurar: próximo preset).
- **GP-180:** trocar de preset no app (setas ou pé) manda a GP-180 para o patch ligado ao preset, e trocar de patch na GP-180 abre o preset ligado a ele. A mensagem é configurável (Program Change ou CC, canal, patch 1 = valor 0), porque ainda falta confirmar o que a GP-180 usa. O monitor da janela mostra tudo o que chega pelo MIDI, para descobrir no primeiro teste.

**Etapa 5 — pedalboard realista:** a tela agora tem o rack no topo (knobs Input e Output, medidores, visor do preset com as setas ‹ › e o patch da GP-180 ligado a ele, e as cenas A–H), os pedais desenhados lado a lado sobre madeira (4 knobs, LED e footswitch; tocar no corpo abre o ajuste fino com todos os knobs), a faixa da cadeia embaixo (o "+" põe qualquer pedal do catálogo, pode haver dois do mesmo tipo; segurar e arrastar muda a ordem) e a barra inferior (afinador, Tap com o BPM, estado da GP-180, "Meus arquivos" e Salvar).
- Mudar a ordem, pôr ou tirar pedais não corta a cauda dos que continuam: o motor reaproveita o mesmo pedal na cadeia nova, e o pedal tirado some em 100 ms, sem estalo.
- Cada preset guarda até 8 cenas (quais pedais ligados e os knobs). Trocar de cena só muda valores, sem remontar a cadeia: a cauda continua. Cena vazia começa como cópia da atual.
- Vários presets salvos, cada um num arquivo; as setas do visor passam de um para outro (em ordem de patch da GP-180). "Salvar" renomeia, liga a um patch, salva como novo e apaga. "Meus arquivos" importa e apaga IRs e exporta/importa presets em .json.
- O afinador ouve a cópia do violão que vem da GP-180 (método YIN, precisão de ~1 cent).

**Etapa 4 — o Delay:** os 7 controles na face (Time, Repeats, Mix, Filter, Grit, Mod Speed, Mod Depth), Subdivisão (1/4, 1/8 pontuada, 1/8, tercinas, 1/16, 1/2), Modo (simples, duplo, ping-pong), Persist e Freeze. O tempo segue o tap da GP-180 pelo clock MIDI do USB (na GP-180, ligue **Clock Out (USB)**); sem clock, vale o knob Time e o botão Tap da tela. A 1ª repetição já desconta os cerca de 50 ms do caminho USB, então cai no tempo certo na mesa. No "Avançado", o knob Tempo escolhe entre seguir a GP-180 ou só o knob.

**Etapa 3 — os outros reverbs:** Hall, Plate, Room, Shimmer, Cloud, Swell e IR Reverb, cada um numa aba (o LED da aba mostra se está ligado). Todos com os 5 knobs fixos, os 2 próprios e o "Avançado"; todos com Persist, e todos menos o IR Reverb com Freeze. O IR Reverb usa um IR embutido ou um WAV importado pelo botão "Importar WAV…" (guardado na pasta do app). O painel da esquerda mostra a carga do processador: acima de ~80%, risco de estalos.

Antes de compilar, o workflow roda os testes do som (`tests/dsp/*_test.cpp`) e os do app (incluindo um que confere se os knobs do Kotlin são iguais aos do C++): se algum falhar, o APK não sai.

## Como o código está organizado

- `app/src/main/cpp/core/`: motor portátil em C++ puro, sem Android. `Pedal.h` é a interface comum dos pedais; `Board.h` é a cadeia (liga/desliga e Persist iguais para todos, fila de knobs sem travas, troca de cadeia sem estalo e sem cortar a cauda dos pedais que continuam); `Registry.h` é a lista de pedais do "+".
- `app/src/main/cpp/pedals/` e `dsp/`: os pedais e os algoritmos. Hall, Plate, Room, Cloud, Shimmer e Swell são a mesma rede de atraso (`dsp/Fdn.h`) com configurações próprias; o IR Reverb é convolução particionada (`dsp/Convolver.h`), com o trabalho espalhado pelos blocos de áudio para não dar picos; o Delay fica em `pedals/DelayPedal.h`.
- `app/src/main/cpp/dsp/Pitch.h` e `app/src/main/java/br/bojo/app/tuner/`: o afinador (detecção da nota e nome/cents).
- `app/src/main/java/br/bojo/app/Pedalboard.kt`: a tela da etapa 5 (rack, pedalboard, cadeia, barra e janelas).
- `app/src/main/java/br/bojo/app/foot/`: MIDI em Kotlin puro (leitura das mensagens, botões do pé com apertar/segurar, aprender MIDI, mensagens de patch da GP-180).
- `MidiHub.kt`: o MIDI do Android (GP-180 pelo USB, Chocolate pelo Bluetooth). `MidiView.kt`: a janela de MIDI.
- `app/src/main/java/br/bojo/app/tempo/`: o tempo vindo do clock MIDI da GP-180 e o tap.
- `app/src/main/cpp/AudioEngine.*`: só a entrada e a saída de áudio (Oboe).
- `app/src/main/java/br/bojo/app/pedals/`: a descrição de cada pedal para a tela (nome, cor, knobs, curvas). As chaves dos knobs são as mesmas do C++.
- `app/src/main/java/br/bojo/app/preset/`: presets em JSON com número de versão (versão 2: cenas e patch da GP-180), um arquivo por preset (`PresetLibrary`). Guardam o valor real dos knobs (4,0 s, 80 ms) pela chave; knob que falta usa o padrão, e o que a versão não conhece é mantido.
- `app/src/main/java/br/bojo/app/state/`: o estado único do pedalboard (`BojoStore`), usado pela tela e pelo editor no PC.
- `app/src/main/java/br/bojo/app/editor/`: o editor no PC. `EditorServer` (Ktor, portas 8080 a 8089, só rede local), `Pairing` (código e token), `EditorProtocol` (mensagens JSON pelo WebSocket). A página fica em `app/src/main/assets/editor/index.html` (HTML e JavaScript puro, sem nada da internet). `EditorView.kt`: a janela do tablet com endereço, QR code e código.

Pedal novo: o algoritmo em `pedals/`, uma linha em `Registry.h` e uma entrada em `PedalCatalog`.

Testes: `tests/dsp/` (C++, som e cadeia) e `app/src/test/` (Kotlin, presets e estado). O workflow roda todos antes de gerar o APK.
