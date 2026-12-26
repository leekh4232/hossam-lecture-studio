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
function Start-Helper([string]$file, [string[]]$arguments) {
    $start = [Diagnostics.ProcessStartInfo]::new($file, $arguments)
    $start.RedirectStandardInput = $start.RedirectStandardOutput = $true
    [Diagnostics.Process]::Start($start)
}
# Open as a service has it: others may read and rename it. By a process of its
# own, as an installer that does not go around it closes that process.
function Hold([scriptblock]$work) {
    $open = "`$held = [IO.File]::Open('$exe', 'Open', 'Read', 'Read, Delete'); 'open'; [Console]::ReadLine()"
    $holder = Start-Helper (Get-Process -Id $PID).Path @('-NoProfile', '-Command', $open)
    if ($holder.StandardOutput.ReadLine() -ne 'open') { throw 'the program could not be opened' }
    & $work
    if ($holder.HasExited) { throw 'the process that had the program open was closed' }
    $holder.Kill(); $holder.WaitForExit()
}
# The number of the program's file: another once it was put in anew. Its times
# do not tell, as Windows gives a file made in the place of one just gone that one's.
function Get-Number { (fsutil file queryFileID $exe) -join '' }
function Install([string]$arguments) {
    $was = Get-Number
    Hold { Run $Setup "$arguments /D=$dir" }
    if ((Get-Number) -eq $was) { throw 'the program was not put in anew' }
}

Run $Setup "/S /D=$dir"
Install '/S'

# an update while an AI has the app's bridge running
$bridge = Start-Helper $exe @('--mcp-stdio')
try {
    Install '/S /UPDATE'
    $bridge.StandardInput.WriteLine('{"jsonrpc":"2.0","id":1,"method":"ping"}')
    if ($bridge.StandardOutput.ReadLine() -notmatch '"id":1') { throw 'the bridge does not answer after the update' }
} finally { $bridge.Kill(); $bridge.WaitForExit() }

# _?= has the uninstaller work where it is, so its end can be waited for
Hold { Run (Join-Path $dir 'uninstall.exe') "/S _?=$dir" }
if (Test-Path $exe) { throw 'the program is still there after the uninstall' }
Remove-Item $dir -Recurse -Force -ErrorAction SilentlyContinue
'installed, updated and uninstalled over a held program'
