@echo off
setlocal DisableDelayedExpansion
cd /d "%SystemRoot%\System32" || exit /b 1
echo limaboot - Windows 11 setup
echo Sign in to Tailscale first. Run this as your normal desktop user.
echo This installs private status, shutdown, and switch-to-Fedora controls.
echo It does not change the boot order or run a power command.
echo Keep the pairing key private. Do not share screenshots of this window.
choice /C YN /N /M "Install and show private pairing details? [Y/N] "
if errorlevel 2 exit /b 0
if not errorlevel 1 exit /b 1
set "PS=%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe"
set "LOCAL_POLICY="
"%PS%" -NoProfile -NonInteractive -Command "if (@(Get-ExecutionPolicy -List | Where-Object { $_.ExecutionPolicy -ne 'Undefined' }).Count -eq 0) { exit 0 } else { exit 1 }"
if not errorlevel 1 set "LOCAL_POLICY=-ExecutionPolicy RemoteSigned"
"%PS%" -NoProfile -NonInteractive %LOCAL_POLICY% -File "%~dp0windows.ps1" -Mode Install -PortablePython -EnablePower -UseFedoraTask
if errorlevel 1 goto failed
"%PS%" -NoProfile -NonInteractive %LOCAL_POLICY% -File "%~dp0windows.ps1" -Mode Pair
if errorlevel 1 goto failed
echo Check the Windows 11 status on your phone before trying a restart.
pause
cls
exit /b 0
:failed
echo Setup incomplete. Review the error locally. Do not change security policies.
pause
exit /b 1
