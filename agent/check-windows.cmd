@echo off
setlocal DisableDelayedExpansion
set "LIMABOOT_OUTPUT=%~dp0"
cd /d "%SystemRoot%\System32" || exit /b 1
echo limaboot - local checks only. No installation or power commands.
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -NonInteractive -Command ^
  "$ErrorActionPreference = 'Stop';" ^
  "$report = [ordered]@{format = 2; checkedUtc = [datetime]::UtcNow.ToString('o'); python = 'unknown'; tailscale = 'unknown'; serve8443 = 'unknown'; agent18789 = 'unknown'; stream47989 = 'unknown'; stream48989 = 'unknown'; setup = 'unknown'; policy = 'unknown'};" ^
  "try {" ^
  "  $report.policy = (Get-ExecutionPolicy).ToString();" ^
  "  $report.setup = if (Test-Path -LiteralPath (Join-Path $env:LOCALAPPDATA 'limaboot')) { 'existing-folder' } else { 'absent' };" ^
  "} catch {};" ^
  "try {" ^
  "  if (Get-Command py.exe -CommandType Application -ErrorAction SilentlyContinue) {" ^
  "    $versions = py.exe -0 2>$null;" ^
  "    if ($LASTEXITCODE -eq 0) { $report.python = if ($versions -match '3\.(1[0-9]|[2-9][0-9])\b') { '3.10+-listed' } else { 'check-version' } }" ^
  "  } else { $report.python = 'launcher-missing' }" ^
  "} catch {};" ^
  "try {" ^
  "  $listeners = [System.Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners();" ^
  "  $report.agent18789 = if ($listeners.Port -contains 18789) { 'occupied' } else { 'free' };" ^
  "  $report.stream47989 = if ($listeners.Port -contains 47989) { 'listening' } else { 'no-listener' };" ^
  "  $report.stream48989 = if ($listeners.Port -contains 48989) { 'listening' } else { 'no-listener' };" ^
  "} catch {};" ^
  "try {" ^
  "  if (Get-Command tailscale.exe -CommandType Application -ErrorAction SilentlyContinue) {" ^
  "    $status = tailscale.exe status --json 2>$null | ConvertFrom-Json;" ^
  "    if ($LASTEXITCODE -eq 0 -and $status.BackendState) {" ^
  "      $owner = [string]$status.Self.UserID;" ^
  "      $report.tailscale = if ($status.BackendState -ne 'Running') { 'not-running' } elseif (!$owner -or !$status.User.$owner.LoginName -or $status.Self.DNSName -notmatch '\.ts\.net\.?$') { 'check-identity' } else { 'running' };" ^
  "    };" ^
  "    $serve = tailscale.exe serve status --json 2>$null | ConvertFrom-Json;" ^
  "    if ($LASTEXITCODE -eq 0 -and $null -ne $serve) {" ^
  "      $report.serve8443 = if ($serve.TCP.'8443' -or ($serve.Foreground -and $serve.Foreground.PSObject.Properties.Name)) { 'review-existing' } else { 'no-conflict-found' };" ^
  "    }" ^
  "  } else { $report.tailscale = 'cli-missing' }" ^
  "} catch {};" ^
  "$file = 'limaboot-check-' + [datetime]::UtcNow.ToString('yyyyMMdd-HHmmss-fff') + '.json';" ^
  "$json = $report | ConvertTo-Json; Write-Output $json;" ^
  "try { $json | Out-File -LiteralPath (Join-Path $env:LIMABOOT_OUTPUT $file) -Encoding utf8 -NoClobber; Write-Output ('Saved next to this script: ' + $file) } catch { Write-Output 'Cannot save here. Extract to a writable folder and run again.'; exit 1 }"
if errorlevel 1 (
  echo Check incomplete. No installation was attempted.
  pause
  exit /b 1
)
echo Copy only the JSON report back to your phone.
pause
