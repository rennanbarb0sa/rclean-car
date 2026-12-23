# RClean Car

Tela inicial (launcher) leve para central multimídia Android de carro, no estilo do RClean TV.
Feito para a Soarfly "8+128" (chip 8239, Android 10 real, 32 bits, com root de fábrica).

## O que tem (0.9)

- **Layout cinza-escuro** em três partes: barra lateral, mapa e coluna com relógio, player e
  botões rápidos. Fonte Inter (SIL OFL 1.1, veja `licenses/Inter-OFL.txt`).
- **Barra lateral**: Início, Google Maps, Android Auto, YT Music, VLC e Ajustes da central.
  Segure um atalho para trocar o app dele; segure Início para ver todos os apps.
- **Mapa real da região** (OpenStreetMap, © colaboradores do OpenStreetMap). Toque abre o
  Google Maps. **Enquanto o Maps navega**, a próxima manobra, o tempo, a distância e a chegada
  aparecem no card (lidos da notificação de navegação do Maps).
- **Buscas rápidas**: Posto, Pizzaria, Churrascaria e Hamburgueria abrem o Google Maps com os
  lugares mais perto.
- **Relógio grande com a data.** Segure o relógio para ver a versão, **Atualizar agora**,
  **Limpar agora** e **Mais…**.
- **Player** do que estiver tocando (YT Music): capa, título, artista, curtir, anterior,
  tocar/pausar, próxima e aleatório (curtir e aleatório aparecem quando o app oferece).
- **Botões rápidos**: Wi-Fi (abre o painel do sistema), Bluetooth (liga/desliga) e Não
  Perturbe (pede a permissão uma vez).
- **Ao conectar o celular no Bluetooth**, volta a tocar o que estava tocando; opcionalmente abre
  o Android Auto (Mais…).
- **Wi-Fi sempre ativo**, **limpeza leve** de apps em segundo plano, **desativar apps pesados**
  (agora inclui o Waze; o Google Maps sai da lista) e **atualização automática** pelo GitHub.

Para usar o Google Maps na central sem root, rode uma vez pelo ADB:

```
pm enable com.google.android.apps.maps
pm disable-user --user 0 com.waze
```

A assistente de voz (Jarvis/Aura), o Telefone e as Mensagens saíram na 0.8: agora ficam no
celular, pelo Android Auto. Os destinos, os lembretes e os papéis de parede saíram na 0.9.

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
