# Projeto: app de pedais de ambiência para violão

29 de dez. de 2026 · @Gustavo

## Resumo

O Bojo é um app Android, offline, que transforma o tablet Xiaomi Pad 11 num pedalboard de ambiência para tocar violão ao vivo: reverbs e delays no estilo Strymon BigSky e TimeLine, um reverb com IRs de espaços reais e pedais novos chegando por atualização.

O tablet se liga à pedaleira Valeton GP-180 por um único cabo USB-C. A GP-180 continua cuidando do som do violão. O app acrescenta só a ambiência (reverb e delay), que volta pela GP-180 e segue para a mesa de som.

Por quê: você quer ter na sua cadeia pedais no padrão do BigSky e da Strymon, criados aqui, ligados à pedaleira e chegando à mesa de som. O app faz isso com nome e visual próprios, no tablet que você já tem.

A interface segue a organização do [Kiln](https://www.kilnpedals.com/): rack no topo, pedais realistas sobre madeira no meio, a cadeia de pedais embaixo e cenas de A a H. O controle pelo pé é feito por um M-Vave Chocolate, por Bluetooth.

## Objetivos, fora do escopo e o que seria fracasso

**Objetivos da primeira versão**

- Reverbs e delays de ambiência bonitos no violão, no estilo BigSky e TimeLine.
- Funcionar ao vivo: ligado à GP-180 por um cabo e saindo pela mesa de som.
- Controle pelo pé durante o show; ajustes finos na tela antes do show.
- Visual de pedalboard realista, com knobs, na organização do Kiln e com identidade própria.
- Presets com 8 cenas (A a H), cada preset ligado a um patch da GP-180.
- Reverb com IR: carregar IRs de espaços reais (igreja, auditório, estúdio).
- Pedais em módulos: cada pedal novo chega numa atualização, sem mexer nos outros nem nos presets.
- Editor no PC: ajustar os timbres na tela grande do computador, com o som saindo do tablet.

**Fora do escopo agora**

- Amps, drives, compressor, EQ, IR de corpo de violão e capturas NAM. Eles mudam o som seco e ficam na GP-180 (veja a divisão abaixo).
- Versão para iPad ou iPhone, e uma versão do Bojo que processe o som no PC (no PC, só o editor que controla o tablet).
- Publicação na Google Play e venda do app.
- Backup na nuvem ou qualquer recurso que dependa de internet.

**Seria fracasso, mesmo que "funcione"**

- Uma falha ou travada do tablet cortar o som do violão no show. O som seco nunca pode depender do app.
- Atraso perceptível na nota que você toca.
- Copiar nome, marca ou visual da Strymon. O estilo de som pode ser parecido; a identidade é própria.

## Equipamento e resultados dos testes

Os testes de 1º de dezembro confirmaram que o tablet reconhece a GP-180 como placa de áudio e como dispositivo MIDI, e que o som enviado pelo tablet sai pelas saídas da pedaleira.

| Item | Resultado | O que significa para o app |
| --- | --- | --- |
| Instrumento | Violão, ligado na GP-180 | Pedais pensados para violão |
| Tablet | Xiaomi Pad 11, Android | App Android, tela em modo paisagem |
| GP-180 como placa de áudio | Reconhecida: "USB-Audio – GP-180 USB device", 48 kHz, 2 canais, entrada e saída | Um único cabo USB-C leva e traz o áudio |
| Som do tablet saindo pela GP-180 | Confirmado no teste de loop (sinal chegou forte) | O efeito do app chega à mesa pelas saídas da GP-180 |
| Latência ida e volta | Cerca de 50 ms (estimativa do Android: 48,8 ms; modos de baixa latência do tablet não ativam) | Tudo passando pelo tablet ficaria atrasado; em paralelo, só com reverb e delay, funciona |
| MIDI pelo USB | A GP-180 aparece como "GP-180 MIDI", com entrada e saída | O app pode receber e enviar comandos pelo mesmo cabo |
| Clock MIDI | Chega pelo USB quando "Clock Out (USB)" está ligado | O delay pode seguir o tap tempo da GP-180 |
| Troca de patch e CTRL | Não enviaram mensagens no teste | O app não fica sabendo sozinho da troca de patch |
| Footswitch MIDI (FS A, canal 1, CC0, valor 80) | Nenhuma mensagem chegou pelo USB no teste | Ainda a investigar (modo da pedaleira, saída TRS) |

Ajustes já feitos na GP-180: Output Ch (USB) = 1; Clock Out (USB) desligado durante o teste (religar para usar o delay sincronizado).

## Como tudo se liga

O som seco do violão vai direto da GP-180 para a mesa; o tablet recebe uma cópia pelo USB e devolve só o reverb e o delay, que a GP-180 mistura nas saídas.

*Diagram: O violão seco nunca passa pelo tablet: o app só acrescenta a ambiência (caminho do som em paralelo · 1 cabo USB-C)*

Violão\
GP-180 · som do violão e mistura\
Mesa de som\
App no tablet · reverb e delay · devolve só o efeito\
Controlador de pé · Bluetooth, opcional\
P10\
seco + efeito (L/R)\
violão + clock (USB)\
só o efeito volta (USB)\
MIDI

Se o tablet travar ou o cabo soltar, some só a ambiência: o violão continua soando na mesa.

## O que fica na GP-180 e o que fica no app

Tudo que muda o som seco do violão fica na GP-180; o app só acrescenta ambiência. Em série, o caminho pelo tablet atrasaria a nota em cerca de 50 ms; em paralelo, um efeito que muda o timbre somaria com o som seco e soaria dobrado.

| Onde | O quê | Por quê |
| --- | --- | --- |
| GP-180 (som seco, em série) | IR de corpo de violão, captura NAM (preamp de violão, DI valvulado), compressor, EQ, anti-microfonia, volume | Muda o timbre do violão e precisa de latência baixa. A GP-180 converte e carrega arquivos NAM e aceita até 20 IRs de terceiros, de 1024 e 2048 pontos ([ficha da GP-180](https://www.omega.be/nl/product=valeton-gp-180&id=valex2fn3c)) |
| App (só acrescenta, em paralelo) | Hall, Plate, Room, Shimmer, Cloud/Bloom, Swell, IR Reverb, Delay | Efeitos de ambiência, em que o atraso de 50 ms vira pré-delay |

Regra para pedais novos: entram no app os de ambiência ou de camada (reverb, delay, pad, drone, uma oitava “de fundo”). Os que mudam o som seco (drive, compressor, chorus, IR de corpo, NAM) ficam na GP-180.

## Pedais da primeira versão

São seis reverbs, um reverb de IR e um delay, escolhidos para violão; as máquinas mais "de guitarra" do BigSky (Spring, Magneto, Nonlinear) ficam de fora por enquanto.

Todo reverb segue a organização do BigSky: 5 knobs fixos na face do pedal (Decay, Pre-delay, Mix, Tone, Mod) + 2 knobs próprios de cada pedal (como os Param 1 e 2) + uma seção "avançado" com o resto. Como o app trabalha em paralelo, o Mix controla o volume do efeito; o som seco é sempre o da GP-180.

| Pedal | Como soa | 2 knobs próprios | Avançado |
| --- | --- | --- | --- |
| Hall | Salão grande e natural | Size, Low End | Mid |
| Plate | Denso e brilhante, bom para dedilhado | Size, Low End | Diffusion |
| Room | Ambiência curta, dá corpo sem embolar | Size, Diffusion | Low End |
| Shimmer | Cauda com oitavas acima, celestial | Amount, Shift 1 (+12 / +7 / −12) | Shift 2, Mode, Low End |
| Cloud/Bloom | Reverb gigante que vira um tapete atrás do violão | Diffusion, Bloom (crescimento da cauda) | Low End |
| Swell | Pad que cresce suave atrás do violão; o ataque do som seco continua, e quem o tira é o pedal de volume da GP-180 | Rise (tempo de subida), Sensitivity | Low End |
| IR Reverb | A acústica de um espaço real (igreja, auditório, estúdio), a partir de um arquivo de IR | IR (escolha do arquivo), Length (encurta a cauda) | Low Cut, High Cut, Stereo Width |
| Delay (Digital/Dual) | Repetições limpas no tempo da música | Subdivisão (1/4, 1/8 pontuada…), Modo (simples, duplo, ping-pong) | — |

O delay segue os 7 controles do TimeLine: Time, Repeats, Mix, Filter, Grit, Mod Speed e Mod Depth ([manual do TimeLine](https://www.strymon.net/manuals/TimeLine_UserManual_REVF.pdf)). O Time pode vir do tap tempo da GP-180.

**Em todos os pedais**

- **Persist**: ao desligar o pedal, a cauda termina naturalmente, sem corte.
- **Freeze**: congela o reverb para segurar um acorde como um tapete, acionável pelo pé.
- **Compensação de atraso**: o app desconta os cerca de 50 ms do caminho USB do Pre-delay, para que o valor no knob seja o que você ouve.

Os nomes dos parâmetros vêm do [manual do BigSky](https://www.manualslib.com/manual/963033/Strymon-Bigsky.html?page=23). A escolha de quais vão na face e quais no avançado é proposta minha, ajustável depois de ouvir.

**Arquivos de IR**: arquivos WAV, mono ou estéreo, guardados na pasta “Meus arquivos” do app e escolhidos no knob IR. O app converte para 48 kHz ao carregar. No IR Reverb, os knobs Decay e Tone viram Length e High Cut, e o Mod fica desligado.

## Controle pelo pé

O controlador principal é um M-Vave Chocolate (ou Chocolate Plus), que fala com o app por Bluetooth. O app recebe a pisada, liga ou desliga os próprios pedais e, se configurado, manda a GP-180 trocar de patch pelo USB. Os outros dois caminhos ficam como reserva.

| Caminho | Como funciona | Situação |
| --- | --- | --- |
| A. Footswitch MIDI da GP-180 | Cada footswitch da GP-180 é configurado em "Footswitch MIDI" para enviar um comando ao app pelo USB | A investigar: não chegou nada no teste. Falta testar os modos (botão MODE) e reconectar o cabo |
| B. M-Vave Chocolate (Bluetooth) | 4 footswitches programáveis, MIDI por Bluetooth e USB, bateria de 300 mAh que dura cerca de 12 horas (\[manual\](https://m.media-amazon.com/images/I/91mtZEE46HL.pdf)); o app troca a cena ou o preset e manda a GP-180 trocar de patch junto, pelo USB | Escolhido. Falta comprar e confirmar quais comandos a GP-180 aceita para trocar de patch |
| C. Footswitches na tela | Os footswitches desenhados no pedalboard do app ligam e desligam cada pedal | Sempre disponível, como reserva |

O app terá uma tela de "aprender MIDI": você pisa no botão e escolhe a função (ligar e desligar, próximo preset, preset anterior, Freeze). Assim, qualquer um dos caminhos A ou B funciona sem mexer no código.

**Mapa inicial do Chocolate** (trocável na tela de “aprender MIDI”):

| Botão | Função |
| --- | --- |
| A | Cena anterior |
| B | Próxima cena |
| C | Liga/desliga o pedal escolhido (por exemplo, o delay) |
| D | Freeze; segurar o botão troca para o próximo preset |

Na Valeton GP-5, prima menor da GP-180, a troca de preset é feita por mensagens CC, e não Program Change, sempre no canal MIDI 1 ([guia da Morningstar](https://www.morningstar.io/post/valeton-gp-5-usb-midi-control-with-morningstar-mc6-pro-simple-guide)). A GP-180 provavelmente segue o mesmo padrão, o que será confirmado na etapa 6.

**Tempo do delay**: vem do clock MIDI que a GP-180 já envia pelo USB, então o tap tempo da pedaleira comanda o delay do app. Para isso, o Clock Out (USB) da GP-180 precisa estar ligado.

## Visual

O app segue a organização do [Kiln](https://www.kilnpedals.com/), um simulador de amps e pedais: uma tela principal em modo paisagem, com equipamento desenhado como real e controles direto nos pedais, sem menus escondidos.

*Diagram: A tela do show: rack em cima, pedais no meio, cadeia embaixo (tela principal · modo paisagem)*

Input · Output\
‹ Preset · patch GP-180 ›\
Cenas · A · B · C · D · E · F · G · H\
Pedalboard sobre madeira · toque no corpo para ajustar\
Hall\
Shimmer\
IR Reverb\
Delay\
Hall · Shimmer · IR Reverb · Delay · + · + · + · + · arraste para reordenar · + adiciona\
Afinador · Tap · BPM · GP-180 · Chocolate · Meus arquivos · Salvar

Os pedais e a cadeia mostram a mesma ordem: o que muda numa muda na outra.

**Tela principal, de cima para baixo**

1. **Rack fixo no topo**: knob de Input, medidores de entrada e saída (verdes, para ver se o sinal da GP-180 está chegando), knob de Output. Ao lado, o nome do preset num visor com setas, o patch da GP-180 ligado a ele e os botões de cena de A a H.
2. **Pedalboard no meio**: os pedais desenhados lado a lado sobre um piso de madeira, cada um com sua cor, knobs, LED e footswitch. Tocar no footswitch liga e desliga; tocar no corpo abre o ajuste fino.
3. **Faixa da cadeia embaixo**: miniaturas dos pedais em ordem, com um “+” entre eles para adicionar pedais. Arrastar uma miniatura muda a ordem. Cada pedal novo de uma atualização aparece na lista do “+”.
4. **Barra inferior**: afinador, tap tempo com BPM, estado da conexão com a GP-180 e com o Chocolate, pasta “Meus arquivos” (IRs) e Salvar.

**Cenas de A a H**: cada preset guarda até 8 variações (quais pedais ligados e os valores dos knobs). Trocar de cena não corta a cauda do reverb.

**Ajuste fino**: knobs grandes que se giram arrastando o dedo, com o valor em número (“8 s”, “40%”). Os 5 knobs fixos e os 2 próprios em destaque, a seção “avançado” abre por baixo.

**Identidade**: o app se chama Bojo, o corpo do violão onde o som ressoa. Logotipo, cores e desenho dos pedais são próprios, sem referência visual à Strymon ou ao Kiln. Do Kiln vem só a organização da tela.

## Editor no PC

O PC vira um painel de controle do tablet: cada knob girado no computador muda o pedal no tablet na hora, e o som continua sendo processado no tablet com a GP-180. O que se ouve ao timbrar é exatamente o que soa ao vivo.

**Como funciona**

1. O Bojo no tablet abre um pequeno servidor só na rede local e mostra na tela um endereço, um QR code e um código de pareamento.
2. No PC, você abre esse endereço no Chrome ou no Edge e digita o código. Funciona igual no Windows e no Mac, e pode ser instalado como app pelo próprio navegador.
3. O editor mostra a mesma tela do tablet, maior: rack, pedais, cadeia, cenas e ajuste fino. As mudanças aparecem nos dois lados ao mesmo tempo.
4. Salvar no editor salva o preset no tablet; também dá para exportar e importar presets e enviar IRs do PC para o tablet.

**Sem internet**: basta o PC e o tablet na mesma rede Wi-Fi, ou o PC ligado ao roteador do próprio tablet. O editor serve para preparar os timbres; o show não depende dele, e o servidor pode ficar desligado no palco.

## Abordagens consideradas

Você escolheu a 1: criar o nosso próprio app de pedais para o Android.

| Abordagem | Vantagem | Desvantagem | Decisão |
| --- | --- | --- | --- |
| 1. App próprio no Android | É exatamente o que você descreveu; usa o tablet que você já tem; nome e visual seus | Mais trabalhoso; a qualidade do som depende de ajuste de ouvido | Escolhida |
| 2. Apps prontos no Android | Mais rápido | Poucos apps com reverb desse nível no Android | Descartada |
| 3. Notebook com plugins (por exemplo, Valhalla Supermassive) | Melhor som com menor esforço | Levar um notebook para o palco | Descartada |
| 4. Comprar o Kiln (versão Android em teste) | App pronto, com amps, pedais, IR e NAM | Roda tudo em série, então no tablet teria os mesmos 50 ms de atraso; Android ainda não lançado | Usado só como referência de interface |

Também foi decidido **como** o som passa pelo tablet:

- **Em série** (tudo passa pelo tablet): descartado, porque os cerca de 50 ms de atraso deixariam a nota "mole" e um travamento cortaria o som.
- **Em paralelo** (o tablet só acrescenta o efeito): escolhido. O atraso vira pré-delay da cauda, e se o tablet falhar o violão continua soando.

## Decisões técnicas e como o app chega no tablet

As escolhas abaixo são minhas, com o motivo de cada uma; você pode questionar qualquer uma.

| Parte | Escolha | Por quê |
| --- | --- | --- |
| Telas | Kotlin + Jetpack Compose, pedais desenhados em código | Padrão atual do Android; desenha knobs e pedais com fluidez |
| Motor de áudio | C++ com a biblioteca Oboe do Google (a mesma do OboeTester) | Menor atraso possível no Android; processamento em tempo real |
| Áudio | 48 kHz, estéreo, saída só com o efeito (100% wet) | Formato confirmado no teste; o som seco fica na GP-180 |
| MIDI | API de MIDI do Android, pelo USB e pelo Bluetooth | Recebe clock e comandos da GP-180 e de um controlador de pé |
| Algoritmos | Reverbs por redes de atraso com modulação; Plate clássico; Shimmer com mudança de afinação dentro da cauda; Swell com controle automático de volume; delay sincronizado ao clock | Técnicas consagradas para esse estilo de som, sem copiar código de ninguém |
| Presets | Salvos no próprio tablet, com opção de exportar e importar um arquivo | Funciona offline; dá para fazer cópia de segurança manual |
| Durante o show | Tela sempre acesa e o app pedindo prioridade de áudio ao Android | Evita cortes por economia de energia |
| Pedais em módulos | Cada pedal é um módulo com nome, knobs e processamento próprios, registrado numa lista que alimenta o “+” da cadeia | Pedal novo entra numa atualização sem mexer nos outros; presets antigos continuam abrindo |
| IR Reverb | Convolução particionada, com IR de até cerca de 6 s | Cabe no processador do tablet; o limite exato sai do teste da etapa 3 |
| Cenas | 8 por preset, com transição suave dos knobs e caudas preservadas | Troca pelo pé sem corte no som |
| Motor de áudio portátil | Os pedais ficam num código C++ separado do Android; só a entrada e a saída de áudio usam o Oboe | Mantém aberta uma versão futura para PC sem reescrever os pedais |
| Formato de preset | Arquivo JSON com versão, pedais, ordem, cenas e valores dos knobs | O mesmo arquivo serve para o tablet, o editor no PC e as cópias de segurança |
| Editor no PC | Servidor local dentro do app (Ktor) servindo uma página web; knobs sincronizados em tempo real por WebSocket; pareamento por código | Nada para instalar no PC além do navegador; funciona no Windows e no Mac, sem internet |

**Como o app chega no tablet**

1. Você cria um repositório **privado** no GitHub (por exemplo, `app-pedais`) e me passa o nome.
2. Eu escrevo e envio o código para lá.
3. O GitHub compila sozinho e gera o arquivo de instalação (APK). O plano gratuito inclui 2.000 minutos de compilação por mês, bem mais do que o projeto usa.
4. Você baixa o APK no tablet e instala. Na primeira vez, o Android pede para liberar "instalar apps de fontes desconhecidas".
5. Cada versão nova se instala por cima, mantendo seus presets.

Uma observação: nos testes, o tablet se identificou como modelo 23073RPBFL, que parece ser o Redmi Pad SE de 11 polegadas. Vou confirmar o processador, porque ele define quantos pedais pesados (como o Shimmer) dá para ligar ao mesmo tempo.

## Etapas de construção

O app sai em versões pequenas, cada uma testável no violão, para descobrir problemas cedo. Cada etapa termina com um APK para você instalar e me dar retorno.

1. **Caminho do som**: o app abre a GP-180, recebe o violão e devolve um reverb simples, com um knob de volume. Teste: o reverb sai na mesa, o som seco não muda, e desligar o app não corta o violão.
2. **Primeiro pedal de verdade**: o Hall completo, com os 5 knobs fixos, os 2 próprios, Persist e Freeze, numa tela simples. Teste: soa bonito no violão? Ajustamos de ouvido.
3. **Os outros reverbs**: Plate, Room, Shimmer, Cloud/Bloom, Swell e IR Reverb. Teste: cada um soa como esperado e o tablet aguenta.
4. **Delay**: com os controles do TimeLine e o tempo vindo do tap da GP-180. Teste: as repetições acompanham o tap.
5. **Pedalboard realista**: a tela no estilo do Kiln, com rack, pedais desenhados, faixa da cadeia com “+”, cenas de A a H, afinador e pasta de arquivos.
6. **Controle pelo pé**: o Chocolate por Bluetooth e a tela de "aprender MIDI", testando também a troca de patch da GP-180. Teste: trocar de patch e ligar ou desligar sem tocar no tablet.
7. **Ensaio geral**: uso real num ensaio, com ajustes finais de som e de visual.
8. **Editor no PC**: o servidor local no tablet e a página do editor no navegador. Teste: girar um knob no PC muda o som no tablet sem atraso perceptível, e o preset salvo no PC aparece no tablet.

Depois do ensaio geral, pedais novos chegam em atualizações, um de cada vez, seguindo a regra de ambiência ou camada.

## Pontos em aberto e riscos

**Para você decidir ou testar**

- [ ] Testar o Footswitch MIDI nos modos da GP-180 (botão MODE), com o cabo reconectado.
- [ ] Criar o repositório privado no GitHub e me passar o nome.
- [ ] Comprar o M-Vave Chocolate (ou Chocolate Plus).
- [ ] Verificar se o tablet aguenta um show inteiro na bateria ligado à GP-180; se não, comprar um hub USB-C com carregamento.
- [ ] Carregar na GP-180 um IR de corpo de violão e, se quiser, uma captura NAM convertida no editor da Valeton.
- [ ] Separar alguns IRs de espaços reais (WAV) para testar o IR Reverb.

**Para eu confirmar durante a construção**

- Qual sinal a GP-180 manda para o tablet pelo USB: o som do violão já processado por ela ou o seco. Define onde o reverb entra na cadeia.
- Quais comandos MIDI a GP-180 aceita para trocar de patch (necessário no caminho B).
- O processador do tablet e quantos pedais pesados rodam juntos.

**Riscos**

| Risco | Efeito | Como lidar |
| --- | --- | --- |
| A qualidade dos reverbs não chegar ao nível do BigSky de primeira | Som bonito, mas abaixo do esperado | Ajuste de ouvido com seu retorno a cada etapa |
| Cabo USB solto ou desconectado no show | O efeito some (o som seco continua) | Aviso claro na tela e reconexão automática |
| O Android cortar o áudio para economizar energia | Falhas no efeito | Tela sempre acesa e prioridade de áudio |
| A GP-180 carregar o tablet pela própria bateria | A pedaleira descarrega antes do fim do show | Testar a duração; usar fonte ou hub com carregamento |
| A GP-180 não aceitar comandos MIDI para troca de patch | Caminho B troca só o preset do app | Trocar os patches na GP-180 e os presets do app separadamente, ou só ligar e desligar pelo pé |
| IR Reverb pesado demais para o processador | Estalos ou falhas com outros pedais ligados | Limitar o comprimento do IR e usar um IR Reverb por preset |
| Bluetooth do Chocolate cair no show | Pisadas sem efeito | Reconexão automática, aviso na tela e footswitches da tela como reserva |
| Wi-Fi instável durante o ajuste no PC | O editor perde a conexão | O tablet guarda cada mudança na hora; o editor reconecta sozinho e recarrega o estado do tablet |
