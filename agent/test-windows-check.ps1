# Exercise the PowerShell payload without running cmd.exe or calling installed tools.
$ErrorActionPreference = 'Stop'
$lines = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'check-windows.cmd')
$parts = foreach ($line in $lines) {
    if ($line -match '^  "([^"]*)"(?: \^)?$') { $Matches[1] }
}
if ($parts.Count -ne @($lines -match '^  "').Count) { throw 'Unexpected command quoting.' }
$source = ($parts -join ' ').Replace('[System.Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()', '$mockListeners')
$payload = [scriptblock]::Create($source)
$previousOutput = $env:LIMABOOT_OUTPUT
$previousLocal = $env:LOCALAPPDATA
$tmp = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
$null = New-Item -ItemType Directory -Path $tmp
try {
    $env:LIMABOOT_OUTPUT = $tmp
    $env:LOCALAPPDATA = $tmp
    function Get-Command { param($Name, $CommandType, $ErrorAction) $case -ne 'missing' }
    function Get-ExecutionPolicy { 'RemoteSigned' }
    function py.exe {
        $script:LASTEXITCODE = 0
        if ($case -eq 'busy') { ' -3.9-64' } else { ' -V:3.13 *' }
    }
    function tailscale.exe {
        $script:LASTEXITCODE = 0
        if ($case -eq 'invalid') { return 'PRIVATE' }
        if ($args[0] -eq 'serve') {
            if ($case -eq 'busy') { return '{"TCP":{"8443":{"HTTPS":true}}}' }
            return '{}'
        }
        if ($case -eq 'busy') { return '{"BackendState":"Stopped"}' }
        return '{"BackendState":"Running","Self":{"DNSName":"PRIVATE.example.ts.net.","UserID":7},"User":{"7":{"LoginName":"PRIVATE"}}}'
    }
    foreach ($case in 'ready','busy','invalid','missing') {
        $mockListeners = [pscustomobject]@{Port = switch ($case) {
            'ready' { 48989 }
            'busy' { 47989 }
            'invalid' { 48989; 47989 }
            default { 18789 }
        }}
        $messages = & $payload
        $files = @(Get-ChildItem -LiteralPath $tmp -Filter 'limaboot-check-*.json')
        if ($files.Count -ne 1) { throw 'Expected one report.' }
        $json = Get-Content -LiteralPath $files[0].FullName -Raw
        if ($json -match 'PRIVATE' -or $messages -match 'PRIVATE') { throw 'Private output leaked.' }
        $result = $json | ConvertFrom-Json
        foreach ($port in 47989,48989) {
            $expectedListener = if ($mockListeners.Port -contains $port) { 'listening' } else { 'no-listener' }
            if ($result."stream$port" -ne $expectedListener) { throw "Wrong listener result for $port" }
        }
        $expected = @{
            ready = '3.10+-listed running no-conflict-found'
            busy = 'check-version not-running review-existing'
            invalid = '3.10+-listed unknown unknown'
            missing = 'launcher-missing cli-missing unknown'
        }
        $actual = @($result.python, $result.tailscale, $result.serve8443) -join ' '
        if ($actual -ne $expected[$case]) { throw "Unexpected result for $case - $actual" }
        Remove-Item -LiteralPath $files[0].FullName
        Write-Output "PASS $case"
    }
} finally {
    $env:LIMABOOT_OUTPUT = $previousOutput
    $env:LOCALAPPDATA = $previousLocal
    Remove-Item -LiteralPath $tmp -Recurse -Force
}
