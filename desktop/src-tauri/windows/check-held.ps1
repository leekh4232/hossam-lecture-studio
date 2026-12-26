# Installs, updates and uninstalls the app while another process has its
# program open, as a service of Windows does (hooks.nsh HV_FREE_PROGRAM). For
# a computer without the app: pwsh check-held.ps1 <setup.exe>
param([Parameter(Mandatory)][string]$Setup)
$ErrorActionPreference = 'Stop'
$dir = Join-Path $env:LOCALAPPDATA "hossam-held-$PID"
$exe = Join-Path $dir 'hossam-lecture-studio.exe'

function Run([string]$file, [string]$arguments) {
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $process = Start-Process $file $arguments -PassThru
    if (-not $process.WaitForExit(60000)) { $process.Kill(); throw "not done in 60 seconds: $file $arguments" }
    if ($process.ExitCode -ne 0) { throw "exit code $($process.ExitCode): $file $arguments" }
    "$([int]$clock.Elapsed.TotalSeconds) s: $(Split-Path $file -Leaf) $arguments"
}
# open as a service has it: others may read and rename it
function Hold([scriptblock]$work) {
    $held = [IO.File]::Open($exe, 'Open', 'Read', 'Read, Delete')
    try { & $work } finally { $held.Close() }
}
function Fresh([datetime]$since) {
    if (-not (Test-Path $exe)) { throw 'no program after the install' }
    if ((Get-Item $exe).CreationTime -lt $since) { throw 'the program was not put in anew' }
}

Run $Setup "/S /D=$dir"
$at = Get-Date
Hold { Run $Setup "/S /D=$dir" }
Fresh $at

# an update while an AI has the app's bridge running
$start = [Diagnostics.ProcessStartInfo]::new($exe, '--mcp-stdio')
$start.RedirectStandardInput = $start.RedirectStandardOutput = $true
$bridge = [Diagnostics.Process]::Start($start)
try {
    $at = Get-Date
    Hold { Run $Setup "/S /UPDATE /D=$dir" }
    Fresh $at
    $bridge.StandardInput.WriteLine('{"jsonrpc":"2.0","id":1,"method":"ping"}')
    if ($bridge.StandardOutput.ReadLine() -notmatch '"id":1') { throw 'the bridge does not answer after the update' }
} finally { $bridge.Kill(); $bridge.WaitForExit() }

# _?= has the uninstaller work where it is, so its end can be waited for
Hold { Run (Join-Path $dir 'uninstall.exe') "/S _?=$dir" }
if (Test-Path $exe) { throw 'the program is still there after the uninstall' }
Remove-Item $dir -Recurse -Force -ErrorAction SilentlyContinue
