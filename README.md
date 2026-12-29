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
