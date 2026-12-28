# Agentes opcionais

Cada agente escuta em `127.0.0.1` e recebe uma chave própria. O Android usa o [Tailscale Serve](https://tailscale.com/docs/reference/tailscale-cli/serve) via HTTPS privado. Mantenha o serviço restrito aos seus dispositivos com [regras de acesso](https://tailscale.com/docs/reference/examples/grants). Confira se outras regras já permitem acesso amplo. Nunca use Funnel ou encaminhamento público de portas para esse serviço.

## Primeiro teste no Fedora

Na raiz do projeto, em uma sessão de usuário comum, crie uma chave e inicie uma instância temporária em leitura.

```sh
export ESTACAO_KEY="$(python3 -c 'import secrets; print(secrets.token_hex(32))')"
export ESTACAO_ATIVAR=0
python3 -I agente/estacao.py
```

Guarde o valor de `ESTACAO_KEY` localmente para cadastrar no telefone. Em outro terminal, consulte as portas em uso e, se 8443 estiver livre, execute o segundo comando.

```sh
tailscale serve status
tailscale serve --https=8443 http://127.0.0.1:18789
```

No Android, use **Conexões → Fedora** e preencha a URL HTTPS fornecida pelo Serve e a chave de 64 caracteres. Toque em **Salvar e consultar**. O painel deve mostrar Fedora. Para finalizar, interrompa os dois comandos com Ctrl+C e limpe os campos temporários no app.

Para uso persistente, o modelo [estacao.service](../agente/estacao.service) espera o script em `~/.local/lib/estacao/estacao.py` e as variáveis em `~/.config/estacao/fedora.env` (modo 600). Instale a unidade em `~/.config/systemd/user/` e configure a publicação privada separadamente. A unidade acompanha a sessão gráfica.

**Comandos opcionais.** Revise a função `commands_for` antes de ativar operações reais. O exemplo Fedora pressupõe um script de desligamento em `~/.local/bin/workstation-poweroff-fedora` e um utilitário local `/usr/local/sbin/bootcontrol windows` executável via sudo não interativo. Esses dois componentes dependem da implementação de boot do computador e não são distribuídos aqui. Evite conceder sudo amplo. Mantenha `ESTACAO_ATIVAR=0` até validar as permissões e os caminhos. Com valor 1, o agente pode interromper a sessão.

## Windows

Use outra chave e o Python para Windows. Gere a chave em terminal privado com `py -3 -c "import secrets; print(secrets.token_hex(32))"`. No PowerShell, a partir da raiz do projeto, use os comandos abaixo.

```powershell
$env:ESTACAO_KEY = Read-Host "Chave do agente Windows"
$env:ESTACAO_ATIVAR = "0"
py -3 -I agente/estacao.py
```

Repita a publicação no próprio nó Windows e adicione o endereço em **Conexões → Windows 11**. Confira o [modo unattended](https://tailscale.com/docs/how-to/run-unattended) caso precise de acesso antes do login. A porta local verificada é 47989, configurável com `ESTACAO_PORTA_HOST`. Uma porta aberta não garante que o vídeo esteja disponível.

No modo ativo, o desligamento usa `shutdown.exe /s /t 0`. A troca de sistema exige `ESTACAO_BOOTCONTROL` apontando para um executável local confiável que aceite o argumento `fedora` e realize a troca completa.

## Home Assistant e Tuya

Use a [integração Tuya](https://www.home-assistant.io/integrations/tuya/) e confira os IDs das entidades de cada cômodo. O código espera `switch.tomada_sala_socket`, `sensor.tomada_sala_power` e os equivalentes com `escritorio`. Adapte os nomes em `Tomadas` se necessário.

Execute uma instância separada no host do Home Assistant. Configure uma nova `ESTACAO_KEY`, uma porta local livre em `ESTACAO_PORT`, a porta HTTP local do Home Assistant em `ESTACAO_HA_PORT` (padrão do agente 18123), `ESTACAO_HA_TOKEN` e `ESTACAO_ATIVAR=1`. O token fica somente no host. Publique a porta local dessa instância pelo Serve em outra porta HTTPS e cadastre em **Conexões → Tomadas**.

O painel só oferece ligar quando ambas as tomadas informam estado desligado e nenhum PC respondeu. O agente consulta novamente os dois relés antes de enviar o comando de ligar. Um comando aceito não garante que o PC iniciou. Teste com uma tomada sem carga e confira a identificação dos cômodos antes de conectar o PC.
