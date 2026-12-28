# Parse the installer and test only the task matcher with synthetic data.
$ErrorActionPreference = 'Stop'
$errors = $null
$tokens = $null
$ast = [System.Management.Automation.Language.Parser]::ParseFile(
    (Join-Path $PSScriptRoot 'windows.ps1'), [ref]$tokens, [ref]$errors)
if ($errors.Count) { throw 'Invalid installer syntax.' }
$definition = $ast.Find({ param($node)
    $node -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $node.Name -eq 'Test-FedoraTask'
}, $false)
$match = $definition.Body.GetScriptBlock()
function Get-ScheduledTask {
    param($TaskPath, $TaskName, $ErrorAction)
    if ($TaskPath -ne '\' -or $TaskName -ne 'BootControl - Fedora') { throw 'Unexpected task.' }
    return $fixture
}
function Test-Path { param($LiteralPath, $PathType) return $present }
$oldRoot = $env:SystemRoot
$oldPrograms = $env:ProgramFiles
try {
    $env:SystemRoot = Join-Path $PSScriptRoot 'Windows'
    $env:ProgramFiles = Join-Path $PSScriptRoot 'Program Files'
    $path = Join-Path $env:ProgramFiles 'BootControl\BootControl.ps1'
    $action = [pscustomobject]@{
        Execute = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
        Arguments = '-NoProfile -NonInteractive -File "' + $path + '" -Target fedora'
    }
    $present = $true
    $fixture = [pscustomobject]@{State = 'Ready'; Actions = @($action)}
    if (!(& $match)) { throw 'Expected a matching task.' }
    $action.Arguments = $action.Arguments.Replace('-File ', '-ExecutionPolicy Bypass -File ')
    if (!(& $match)) { throw 'Expected the existing task format.' }
    $present = $false
    if (& $match) { throw 'Missing file accepted.' }
    $present = $true
    $fixture.State = 'Disabled'
    if (& $match) { throw 'Disabled task accepted.' }
    $fixture.State = 'Ready'
    $fixture.Actions = @($action, $action)
    if (& $match) { throw 'Extra action accepted.' }
    $fixture.Actions = @($action)
    $action.Arguments += ' -CheckOnly'
    if (& $match) { throw 'Unexpected arguments accepted.' }
    $fixture = $null
    if (& $match) { throw 'Missing task accepted.' }
    Write-Output 'PASS task validation'
} finally {
    $env:SystemRoot = $oldRoot
    $env:ProgramFiles = $oldPrograms
}
