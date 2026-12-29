# Bojo — app Android de pedais de ambiência para violão

O projeto completo (decisões, pedais, interface, etapas e riscos) está em `docs/PROJETO.md`. Leia esse arquivo antes de qualquer tarefa.

## Regras que não mudam

- **Só ambiência, sempre em paralelo.** O app recebe uma cópia do violão pela GP-180 (USB) e devolve só o efeito, 100% wet. O som seco nunca passa pelo app. Motivo: o caminho pelo tablet tem cerca de 50 ms de latência.
- **Pedais que mudam o som seco não entram no app:** amp, drive, compressor, EQ, chorus, IR de corpo e NAM ficam na GP-180. Pedais novos do app são de ambiência ou de camada (reverb, delay, pad, drone, oitava de fundo).
- **Offline.** Sem login, sem internet, sem analytics. Presets, cenas e IRs ficam no aparelho, com exportar e importar por arquivo.
- **Identidade própria.** Nada de nome, logotipo ou visual da Strymon ou do Kiln. Do Kiln vem só a organização da tela.
- **Compensação de latência:** descontar os cerca de 50 ms do pre-delay dos reverbs e do tempo do delay.

## Stack

- Kotlin + Jetpack Compose (telas, pedais desenhados em código), modo paisagem.
- Motor de áudio em C++ com Oboe, 48 kHz, estéreo.
- MIDI pela API do Android: USB (GP-180, clock e troca de patch) e Bluetooth (M-Vave Chocolate).
- Pedais em módulos: cada pedal se registra numa lista que alimenta o "+" da cadeia. Pedal novo não pode quebrar presets antigos.
- Motor de áudio portátil: o código dos pedais (C++) não depende do Android; só a entrada e a saída de áudio usam o Oboe.
- Presets em JSON (com número de versão): pedais, ordem, cenas e valores dos knobs. O mesmo formato serve para o tablet, o editor no PC e os backups.
- Editor no PC (etapa 8): servidor local no app (Ktor) servindo uma página web, knobs sincronizados por WebSocket, pareamento por código, só na rede local. O som continua no tablet; o show não depende do editor.

## Build e instalação

- O GitHub Actions compila e gera o APK assinado a cada push na branch principal.
- A chave de assinatura fica nos Secrets do repositório e nunca vai para o código. Sem a mesma chave, o Android não aceita a atualização por cima.
- O APK novo instala por cima do antigo e mantém os presets.

## Equipamento

- Tablet Redmi Pad SE 11" (modelo 23073RPBFL), Android.
- Valeton GP-180 por USB-C: placa de áudio 48 kHz, 2 canais, e MIDI ("GP-180 MIDI"), saída no canal 1.
- M-Vave Chocolate: 4 footswitches, MIDI por Bluetooth.

## Etapas

Seguir a ordem de `docs/PROJETO.md` (seção "Etapas de construção"). Cada etapa termina com um APK testável no violão.
