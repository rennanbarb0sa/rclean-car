# RClean Car

Tela inicial (launcher) leve para central multimídia Android de carro, no estilo do RClean TV.
Feito para a Soarfly "8+128" (chip 8239, Android 10 real, 32 bits, com root de fábrica).

## O que tem

- **Tela inicial escura** com hora, data, Bluetooth e RAM livre.
- **Tocando agora**: nome, artista, capa e controles do YouTube Music (ou do que estiver tocando).
- **Navegação**: toque abre o Waze já com rota para Casa. Segure para abrir o Waze normal.
- **Atalhos**: Auto/CarPlay, YT Music, Bluetooth, Rádio, Vídeos (VLC) e Apps.
  Segure qualquer atalho para trocar o app dele.
- **Limpeza leve**: ao voltar para a tela inicial (no máximo a cada 5 minutos), fecha apps de
  usuário que ficaram em segundo plano. Não mexe em apps do sistema (MCU, CAN bus, rádio,
  câmera, Bluetooth, CarPlay) nem no que está tocando.
- **Vídeos**: lista os vídeos da central e do pendrive por pasta, marca com ⚠ os formatos
  pesados (VP9, AV1, HEVC) e toca a pasta em sequência. No player, arraste para o lado para
  passar para o próximo ou voltar.
- **Desativar apps pesados**: na primeira abertura da 0.2 pergunta se pode desativar Netflix,
  YouTube, Spotify, Chrome, Maps, HERE WeGo, Net Navi, Deepnity AI e DAB+ (reversível em
  Mais… > Reativar apps).
- **Jarvis** (0.3): diga "Jarvis", ele responde e executa comandos por voz — rota no Waze
  ("quero ir pra casa", "me leva na Pizzaria Tal"), ligações para contatos favoritos, tocar
  música no YT Music, pausar/próxima/volume e horas. A escuta da palavra usa o **Vosk**
  (offline, gratuito, Apache 2.0); o modelo em português (~31 MB) é baixado uma vez nas
  configurações do Jarvis (segure o botão laranja de microfone). O comando usa o
  reconhecimento do Google quando há internet e o Vosk quando não há.
- **Visual 0.4**: vidro minimalista em azul-marinho, capa grande da música com 5 controles,
  **mapa real da região** (OpenStreetMap, tema escuro, © colaboradores do OpenStreetMap) com
  botão "Ir para casa · Waze", ícones próprios grandes e Jarvis em azul/rosa.
- **Ao conectar o celular no Bluetooth**, volta a tocar o que estava tocando na central.
- **Wi-Fi sempre ativo**: segura o Wi-Fi acordado e reconecta sozinho (desliga em Mais…).
- **Importar voz do pendrive**: coloque `vosk-model-small-pt-0.3.zip` na raiz do pendrive.
- **IA no Jarvis (0.5)**: perguntas livres vão para o Gemini (plano grátis do Google AI Studio);
  comandos do carro continuam offline. A chave é colada nas configurações do Jarvis e fica só
  na central. Voz brasileira forçada e indicação do reconhecimento em uso.
- **Visual 0.6 estilo iOS/CarPlay** em azul: barra lateral fina com hora, Jarvis e atalhos
  squircle (Android Auto, YT Music, Bluetooth, Rádio, Vídeos, todos os apps); widgets de vidro
  com mapa, música, **clima** (Open-Meteo, grátis, a cada 30 min) e **velocidade pelo GPS**.
  Fonte Inter (SIL OFL 1.1, veja `licenses/Inter-OFL.txt`). O pontinho no orbe mostra o Gemini
  (azul = pronto, cinza = sem chave ou sem internet).
- **Mais leve (0.6)**: Jarvis em modo econômico (começa 1 min após ligar e não ouve durante
  vídeos), animações paradas fora da tela inicial, mapa só redesenha quando o carro anda,
  tela inicial carrega primeiro e o resto depois, "Limpar" nunca fecha o app de música.
- **Atualização automática** pelo GitHub (veja abaixo).
- Segure a **hora** (topo da barra lateral) para ver a versão, **Atualizar agora**, **Limpar agora** e **Mais…**.

## Como a atualização automática funciona

1. A central confere este repositório ao ligar e a cada 3 horas, quando tem internet.
2. Se houver um Release mais novo, baixa o `rclean-car.apk` (poucos MB).
3. Só aceita o APK se for o mesmo app, mais novo e **assinado com a mesma chave**.
4. Instala sozinha via root quando a tela inicial não está aberta e nada está tocando,
   quando a tela apaga ou quando a central liga.

## Publicar uma versão nova

No GitHub: aba **Actions** > **Release** > **Run workflow** > digite a versão (ex.: `0.2.0`).
O GitHub compila, assina e publica. A versão precisa ser maior que a anterior.

## Configuração única: chave de assinatura (Secrets)

Em **Settings** > **Secrets and variables** > **Actions** > **New repository secret**, crie:

| Nome | Valor |
|---|---|
| `KEYSTORE_BASE64` | conteúdo do arquivo `keystore-base64.txt` |
| `KEYSTORE_PASSWORD` | senha da chave |
| `KEY_ALIAS` | `rclean` |
| `KEY_PASSWORD` | senha da chave |

Guarde uma cópia da chave (`rclean-car.jks`) fora do GitHub. Sem ela não dá para publicar
atualizações que a central aceite. **Nunca** coloque a chave no repositório.

## Primeira instalação na central

1. Baixe o `rclean-car.apk` do primeiro Release e copie para um pendrive.
2. Instale na central e escolha **RClean Car** como tela inicial quando o Android perguntar.
3. Na primeira abertura ele libera, via root, o acesso para ler a música que está tocando.
