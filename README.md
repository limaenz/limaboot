# Estação

Painel Android para acompanhar um PC com Fedora e Windows, abrir o Nightjar e controlar a alimentação pelo Smart Life. Funciona sem Alexa ou TriggerCMD.

<p align="center"><img src="docs/painel.png" width="300" alt="Estação em modo manual, com os atalhos do Nightjar e do Smart Life sobre fundo preto"></p>

## Primeiros passos

1. Instale o app e abra **Smart Life** para escolher a tomada em uso. O painel também reconhece o Tuya Smart.
2. Em **Conexões**, informe o nome do computador pareado no Nightjar. O atalho tenta abrir a sessão Desktop. Deixe o campo em branco para abrir a biblioteca.
3. Para acompanhar o sistema ativo, configure o [agente opcional](docs/agentes.md) em cada sistema. Use **Conectar PC** para cadastrar o endereço privado e a chave de cada um.

Em modo manual os atalhos funcionam sem servidor próprio. As tomadas continuam dependendo do aplicativo e do serviço do fabricante. Para iniciar o PC ao energizar a tomada, o firmware precisa estar configurado para ligar após o retorno da energia.

## Com o agente

- **Fedora** mostra o estado do PC e as ações administrativas habilitadas. Os atalhos de jogos ficam ocultos.
- **Windows** permite aguardar o sistema e a porta local do Rubylight antes de abrir o Nightjar. A negociação do vídeo ocorre no Nightjar.
- **Home Assistant** pode disponibilizar estado e potência de duas tomadas Tuya. Para ligar o PC quando ele está desligado, o serviço de tomadas precisa estar em outro host disponível. O Smart Life continua acessível pelo atalho.
- **Segurança** exige confirmação para reiniciar ou desligar o sistema. O agente nunca corta a energia. Perda de conexão não comprova desligamento.

## Compilar e testar

Use JDK 17, Android SDK 36 e Python 3.10 ou superior. Configure `ANDROID_HOME` ou `android/local.properties`.

```sh
./android/gradlew -p android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
python3 -m unittest discover -s agente -v
```

O APK de desenvolvimento fica em `android/app/build/outputs/apk/debug/app-debug.apk`. O Android mínimo é 8.0. Os testes do agente simulam as operações de energia.

## Estado do projeto

Versão experimental 0.2.0. O painel foi conferido em um Galaxy S25 FE. A interface passa para duas colunas em janelas largas. O fluxo completo de dual boot, o streaming com o Windows ativo e a operação com controles no DeX ainda precisam de validação física.

## Design e licença

Kotlin e Jetpack Compose. O tema usa a [paleta Vantablack](https://omarchytheme.com/themes/vantablack/), preto OLED, superfícies translúcidas e curvas desenhadas no Canvas. O código original está sob a [licença MIT](LICENSE). O Gradle Wrapper mantém a [licença Apache 2.0](android/gradle/LICENSE).
