# Run as the interactive Windows user who owns the Tailscale session.
[CmdletBinding()]
param(
    [ValidateSet('Install', 'Run', 'Pair', 'Uninstall')]
    [string]$Mode = 'Install',
    [switch]$EnablePower,
    [switch]$UseFedoraTask,
    [switch]$PortablePython,
    [string]$BootControl = '',
    [ValidateRange(1, 65535)][int]$StreamPort = 47989
)

$ErrorActionPreference = 'Stop'
if ($env:OS -ne 'Windows_NT') { throw 'Windows 11 is required.' }
$root = Join-Path $env:LOCALAPPDATA 'limaboot'
$user = [System.Security.Principal.WindowsIdentity]::GetCurrent()
$taskName = 'limaboot-' + $user.User.Value
$config = Join-Path $root 'service.json'
$secret = Join-Path $root 'key.xml'
$service = Join-Path $root 'limaboot.py'
$launcher = Join-Path $root 'windows.ps1'

function Read-LocalKey {
    $encrypted = Import-Clixml -LiteralPath $secret
    return [System.Net.NetworkCredential]::new('', $encrypted).Password
}

function Test-FedoraTask {
    $task = Get-ScheduledTask -TaskPath '\' -TaskName 'BootControl - Fedora' -ErrorAction SilentlyContinue
    $scriptPath = Join-Path $env:ProgramFiles 'BootControl\BootControl.ps1'
    $enginePath = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
    $expected = '^-NoProfile -NonInteractive (?:-ExecutionPolicy Bypass )?-File "' +
        [regex]::Escape($scriptPath) + '" -Target fedora$'
    return ($null -ne $task -and $task.State -eq 'Ready' -and @($task.Actions).Count -eq 1 -and
        $task.Actions[0].Execute -eq $enginePath -and $task.Actions[0].Arguments -match $expected -and
        (Test-Path -LiteralPath $scriptPath -PathType Leaf))
}

if ($Mode -eq 'Run') {
    $settings = Get-Content -Raw -LiteralPath $config | ConvertFrom-Json
    $env:LIMABOOT_KEY = Read-LocalKey
    $env:LIMABOOT_ENABLED = $settings.enabled
    $env:LIMABOOT_LOGIN = $settings.login
    $env:LIMABOOT_BOOTCONTROL = $settings.bootControl
    $env:LIMABOOT_FEDORA_TASK = '0'
    if ($settings.fedoraTask -and (Test-FedoraTask)) { $env:LIMABOOT_FEDORA_TASK = '1' }
    $env:LIMABOOT_STREAM_PORT = $settings.streamPort
    $env:LIMABOOT_PORT = '18789'
    $env:LIMABOOT_HA_TOKEN = $null
    & $settings.python -I $service
    exit $LASTEXITCODE
}

if ($Mode -eq 'Pair') {
    $settings = Get-Content -Raw -LiteralPath $config | ConvertFrom-Json
    Write-Host 'Enter this URL and key under Windows 11 on your phone. Keep both private.'
    Write-Host $settings.url
    Write-Host (Read-LocalKey)
    return
}

if ($Mode -eq 'Uninstall') {
    if (!(Test-Path $config)) { throw 'No local installation found.' }
    $settings = Get-Content -Raw -LiteralPath $config | ConvertFrom-Json
    if (Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue) {
        Stop-ScheduledTask -TaskName $taskName
        Unregister-ScheduledTask -TaskName $taskName -Confirm:$false
    }
    $current = tailscale serve status --json | ConvertFrom-Json
    if ($LASTEXITCODE -ne 0) { throw 'Check Serve before removing the private endpoint.' }
    $endpoint = ([uri]$settings.url).Authority
    $handlers = $current.Web.$endpoint.Handlers
    if ($handlers.'/'.Proxy -eq 'http://127.0.0.1:18789' -and @($handlers.PSObject.Properties).Count -eq 1) {
        tailscale serve --https=8443 off
        if ($LASTEXITCODE -ne 0) { throw 'Could not remove the Serve endpoint.' }
    }
    if ($settings.portablePython -and (Test-Path -LiteralPath (Join-Path $root 'runtime'))) {
        Remove-Item -LiteralPath (Join-Path $root 'runtime') -Recurse
    }
    foreach ($file in @($secret, $service, $config, $launcher)) {
        if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }
    }
    return
}

if ((Test-Path $root) -and (Get-ChildItem -LiteralPath $root -Force | Select-Object -First 1)) { throw 'Existing configuration found. Review it before reinstalling.' }
if (Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue) { throw 'Task already exists.' }
if ($UseFedoraTask -and (!$EnablePower -or $BootControl -or !(Test-FedoraTask))) {
    throw 'Check the existing BootControl - Fedora task and enable power explicitly. Do not combine switch methods.'
}
if ($BootControl) {
    if (!$EnablePower) { throw 'BootControl requires -EnablePower.' }
    $BootControl = (Resolve-Path -LiteralPath $BootControl).Path
    if ($BootControl -notmatch '^[A-Za-z]:\\.+\.exe$' -or !(Test-Path -LiteralPath $BootControl -PathType Leaf)) {
        throw 'Select a trusted local BootControl executable.'
    }
}
if ($PortablePython) {
    $archive = Join-Path $PSScriptRoot 'python-3.13.17-embed-amd64.zip'
    $expectedHash = '9e35319bffedab8b36ad44d8f377cb4f1733bcec257a0b6d04d94f01486ddb38'
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $expectedHash) {
        throw 'Unexpected Python archive. Check the official release.'
    }
} else {
    $python = py -3 -I -c "import sys; assert sys.version_info >= (3,10); print(sys.executable)"
    if ($LASTEXITCODE -ne 0 -or !$python) { throw 'Install Python 3.10 or newer with the py launcher.' }
}
$status = tailscale status --json | ConvertFrom-Json
if ($LASTEXITCODE -ne 0 -or $status.BackendState -ne 'Running') { throw 'Sign in to Tailscale first.' }
$owner = [string]$status.Self.UserID
$login = $status.User.$owner.LoginName
$dns = $status.Self.DNSName.TrimEnd('.')
if (!$login -or !$dns.EndsWith('.ts.net')) { throw 'Use an untagged Tailscale account with MagicDNS.' }
$serve = tailscale serve status --json | ConvertFrom-Json
if ($LASTEXITCODE -ne 0 -or $serve.TCP.'8443' -or ($serve.Foreground -and $serve.Foreground.PSObject.Properties.Name)) {
    throw 'Check Tailscale Serve for conflicting listeners before installation.'
}
if (Get-NetTCPConnection -LocalPort 18789 -State Listen -ErrorAction SilentlyContinue) {
    throw 'The loopback port is already in use.'
}
New-Item -ItemType Directory -Path $root -Force | Out-Null
if ($PortablePython) {
    $runtime = Join-Path $root 'runtime'
    Expand-Archive -LiteralPath $archive -DestinationPath $runtime
    $python = Join-Path $runtime 'python.exe'
}
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'limaboot.py') -Destination $service
Copy-Item -LiteralPath $PSCommandPath -Destination $launcher
$key = & $python -I -c "import secrets; print(secrets.token_hex(32))"
if ($LASTEXITCODE -ne 0 -or $key -notmatch '^[0-9a-f]{64}$') { throw 'Could not create a key.' }
ConvertTo-SecureString -String $key -AsPlainText -Force | Export-Clixml -LiteralPath $secret
@{
    url = "https://${dns}:8443"
    login = $login
    python = $python
    enabled = [int]$EnablePower.IsPresent
    bootControl = $BootControl
    fedoraTask = $UseFedoraTask.IsPresent
    portablePython = $PortablePython.IsPresent
    streamPort = $StreamPort
} | ConvertTo-Json | Set-Content -Encoding UTF8 -LiteralPath $config

$processPolicy = ''
if ((Get-ExecutionPolicy -Scope Process) -eq 'RemoteSigned' -and
    !@(Get-ExecutionPolicy -List | Where-Object { $_.Scope -ne 'Process' -and $_.ExecutionPolicy -ne 'Undefined' }).Count) {
    $processPolicy = ' -ExecutionPolicy RemoteSigned'
}
$arguments = '-NoProfile -NonInteractive' + $processPolicy + ' -WindowStyle Hidden -File "' + $launcher + '" -Mode Run'
$engine = if ($PSVersionTable.PSEdition -eq 'Core') { 'pwsh.exe' } else { 'powershell.exe' }
$action = New-ScheduledTaskAction -Execute (Join-Path $PSHOME $engine) -Argument $arguments
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $user.Name
$principal = New-ScheduledTaskPrincipal -UserId $user.Name -LogonType Interactive -RunLevel Limited
$options = New-ScheduledTaskSettingsSet -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1) -ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew
Register-ScheduledTask -TaskName $taskName -Action $action -Principal $principal -Trigger $trigger -Settings $options -Description 'limaboot private desktop status and power service' | Out-Null
Start-ScheduledTask -TaskName $taskName
$ready = $false
for ($attempt = 0; $attempt -lt 15; $attempt++) {
    Start-Sleep -Seconds 1
    try {
        $result = Invoke-RestMethod -Uri 'http://127.0.0.1:18789/status' -Headers @{
            Authorization = "Bearer $key"
            'Tailscale-User-Login' = $login
        } -TimeoutSec 2
        if ($result.role -eq 'windows' -and (!$UseFedoraTask -or $result.actions -contains 'switch') -and
            (!$EnablePower -or $result.actions -contains 'shutdown')) { $ready = $true; break }
    } catch { continue }
}
if (!$ready) { throw 'Service did not start. Check Task Scheduler and the script execution policy.' }
tailscale serve --bg --https=8443 http://127.0.0.1:18789
if ($LASTEXITCODE -ne 0) { throw 'Local test passed. Check your Tailscale Serve permissions.' }
Write-Host 'Service ready. Run this script with -Mode Pair in a private terminal.'
