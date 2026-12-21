# RClean Car

Tela inicial (launcher) leve para central multimídia Android de carro, no estilo do RClean TV.
Feito para a Soarfly "8+128" (chip 8239, Android 10 real, 32 bits, com root de fábrica).

## O que tem (0.8)

- **Tela simples e leve**, tema dourado (ou Pôr do sol / Oceano em Mais… > Papel de parede),
  fonte Inter (SIL OFL 1.1, veja `licenses/Inter-OFL.txt`).
- **Barra lateral**: hora e 4 atalhos — Waze, YT Music, Android Auto e Vídeos — mais o botão de
  todos os apps (Rádio, Bluetooth e o resto). Segure um atalho para trocar o app dele.
- **Mapa real da região** (OpenStreetMap, © colaboradores do OpenStreetMap): toque abre o Waze
  já com rota para Casa; segure para abrir o Waze normal.
- **Música**: capa, título, artista e anterior / tocar / próxima do que estiver tocando.
- **Destinos**: Casa, Trabalho e Mãe abrem o Waze já navegando. Casa e Trabalho usam os
  favoritos do Waze; segure um destino para mudar nome e endereço.
- **Lembretes do carro** (troca de óleo, revisão, IPVA...): cadastre em Mais… > Lembretes do
  carro. O aviso aparece embaixo dos destinos quando faltam 15 dias (vermelho se venceu).
- **Ao conectar o celular no Bluetooth**, volta a tocar o que estava tocando; opcionalmente abre
  o Android Auto (Mais…).
- **Wi-Fi sempre ativo**: segura o Wi-Fi acordado e reconecta sozinho (desliga em Mais…).
- **Vídeos** em grade, com aviso de formatos pesados e player com arrastar para o lado.
- **Limpeza leve** de apps em segundo plano (nunca fecha o app de música nem apps do sistema).
- **Desativar apps pesados** (reversível em Mais… > Reativar apps).
- **Atualização automática** pelo GitHub (veja abaixo).
- Segure a **hora** para ver a versão, **Atualizar agora**, **Limpar agora** e **Mais…**.

A assistente de voz (Jarvis/Aura), o Telefone e as Mensagens saíram na 0.8: agora ficam no
celular, pelo Android Auto. Ao atualizar, a central apaga o modelo de voz e a chave do Gemini.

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
