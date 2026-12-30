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

**Etapa 2 — o Hall completo:** knobs Decay, Pre-delay, Mix, Tone e Mod; Size e Low End; Mid no "Avançado"; Persist e Freeze. O pre-delay já desconta os cerca de 50 ms do caminho USB. Os ajustes ficam salvos no tablet.

Antes de compilar, o workflow roda os testes do som (`tests/dsp/hall_test.cpp`): se algum falhar, o APK não sai.

## Como o código está organizado

- `app/src/main/cpp/core/`: motor portátil em C++ puro, sem Android. `Pedal.h` é a interface comum dos pedais; `Board.h` é a cadeia (liga/desliga e Persist iguais para todos, fila de knobs sem travas, troca de cadeia sem estalo); `Registry.h` é a lista de pedais do "+".
- `app/src/main/cpp/pedals/` e `dsp/`: os pedais e os algoritmos (por enquanto, o Hall).
- `app/src/main/cpp/AudioEngine.*`: só a entrada e a saída de áudio (Oboe).
- `app/src/main/java/br/bojo/app/pedals/`: a descrição de cada pedal para a tela (nome, cor, knobs, curvas). As chaves dos knobs são as mesmas do C++.
- `app/src/main/java/br/bojo/app/preset/`: presets em JSON com número de versão. Guardam o valor real dos knobs (4,0 s, 80 ms) pela chave; knob que falta usa o padrão, e o que a versão não conhece é mantido.
- `app/src/main/java/br/bojo/app/state/`: o estado único do pedalboard (`BojoStore`), usado pela tela e, na etapa 8, pelo editor no PC.

Pedal novo: o algoritmo em `pedals/`, uma linha em `Registry.h` e uma entrada em `PedalCatalog`.

Testes: `tests/dsp/` (C++, som e cadeia) e `app/src/test/` (Kotlin, presets e estado). O workflow roda todos antes de gerar o APK.
