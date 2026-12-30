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

**Etapa 4 — o Delay:** os 7 controles na face (Time, Repeats, Mix, Filter, Grit, Mod Speed, Mod Depth), Subdivisão (1/4, 1/8 pontuada, 1/8, tercinas, 1/16, 1/2), Modo (simples, duplo, ping-pong), Persist e Freeze. O tempo segue o tap da GP-180 pelo clock MIDI do USB (na GP-180, ligue **Clock Out (USB)**); sem clock, vale o knob Time e o botão Tap da tela. A 1ª repetição já desconta os cerca de 50 ms do caminho USB, então cai no tempo certo na mesa. No "Avançado", o knob Tempo escolhe entre seguir a GP-180 ou só o knob.

**Etapa 3 — os outros reverbs:** Hall, Plate, Room, Shimmer, Cloud, Swell e IR Reverb, cada um numa aba (o LED da aba mostra se está ligado). Todos com os 5 knobs fixos, os 2 próprios e o "Avançado"; todos com Persist, e todos menos o IR Reverb com Freeze. O IR Reverb usa um IR embutido ou um WAV importado pelo botão "Importar WAV…" (guardado na pasta do app). O painel da esquerda mostra a carga do processador: acima de ~80%, risco de estalos.

Antes de compilar, o workflow roda os testes do som (`tests/dsp/*_test.cpp`) e os do app (incluindo um que confere se os knobs do Kotlin são iguais aos do C++): se algum falhar, o APK não sai.

## Como o código está organizado

- `app/src/main/cpp/core/`: motor portátil em C++ puro, sem Android. `Pedal.h` é a interface comum dos pedais; `Board.h` é a cadeia (liga/desliga e Persist iguais para todos, fila de knobs sem travas, troca de cadeia sem estalo); `Registry.h` é a lista de pedais do "+".
- `app/src/main/cpp/pedals/` e `dsp/`: os pedais e os algoritmos. Hall, Plate, Room, Cloud, Shimmer e Swell são a mesma rede de atraso (`dsp/Fdn.h`) com configurações próprias; o IR Reverb é convolução particionada (`dsp/Convolver.h`), com o trabalho espalhado pelos blocos de áudio para não dar picos; o Delay fica em `pedals/DelayPedal.h`.
- `app/src/main/java/br/bojo/app/tempo/` e `MidiClock.kt`: o tempo vindo do clock MIDI da GP-180 e o tap da tela.
- `app/src/main/cpp/AudioEngine.*`: só a entrada e a saída de áudio (Oboe).
- `app/src/main/java/br/bojo/app/pedals/`: a descrição de cada pedal para a tela (nome, cor, knobs, curvas). As chaves dos knobs são as mesmas do C++.
- `app/src/main/java/br/bojo/app/preset/`: presets em JSON com número de versão. Guardam o valor real dos knobs (4,0 s, 80 ms) pela chave; knob que falta usa o padrão, e o que a versão não conhece é mantido.
- `app/src/main/java/br/bojo/app/state/`: o estado único do pedalboard (`BojoStore`), usado pela tela e, na etapa 8, pelo editor no PC.

Pedal novo: o algoritmo em `pedals/`, uma linha em `Registry.h` e uma entrada em `PedalCatalog`.

Testes: `tests/dsp/` (C++, som e cadeia) e `app/src/test/` (Kotlin, presets e estado). O workflow roda todos antes de gerar o APK.
