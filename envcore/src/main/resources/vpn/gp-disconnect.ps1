# gp-disconnect.ps1 - GlobalProtect baglantisini arayuzden keser (PanGPS servisi oldurulmez).
[CmdletBinding()]
param(
  [int]$WindowTimeoutSec = 15,
  [int]$DownTimeoutSec = 30
)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
. (Join-Path $PSScriptRoot 'common.ps1')

$Ui = @{
  Exe        = 'C:\Program Files\Palo Alto Networks\GlobalProtect\PanGPA.exe'
  Title      = 'GlobalProtect'
  Class      = '#32770'
  ConnectBtn = 1160
  StatusText = 1165
}
function Fail([string]$code, [string]$text) { Emit-Err $code $text; exit 1 }

Initialize-Automation
$st = Get-VpnAdapterStatus
if ($st.GP -ne 'Up') { Emit-Log 'GlobalProtect adaptoru zaten Down'; Emit-Ok; exit 0 }

Emit-Step 'DISCONNECTING'
Start-Process -FilePath $Ui.Exe | Out-Null
$main = Wait-Until {
  $p = Get-MainProcessId 'PanGPA.exe'
  if ($p -eq 0) { return $null }
  $w = [VpnWin32]::TopWindows($p, $Ui.Class, $Ui.Title) | Where-Object { [VpnWin32]::IsWindowVisible($_) } | Select-Object -First 1
  if ($w) { return $w } else { return $null }
} $WindowTimeoutSec
if (-not $main) { Fail 'WINDOW_NOT_FOUND' 'GlobalProtect penceresi acilmadi' }
Set-Foreground $main

$btn = [VpnWin32]::FindChildById($main, $Ui.ConnectBtn)
if ($btn -eq [IntPtr]::Zero) { Fail 'CONTROL_NOT_FOUND' 'Connect/Disconnect dugmesi (1160) bulunamadi' }
$txt = [VpnWin32]::Text($btn)
Emit-Log ("dugme: '{0}', durum: '{1}'" -f $txt, [VpnWin32]::Text([VpnWin32]::FindChildById($main, $Ui.StatusText)))
if ($txt -notmatch 'Disconnect') {
  Emit-Log 'dugme Disconnect degil; adaptor Up ama arayuz farkli, yine de tiklaniyor'
}
Invoke-ButtonClick $btn
if (Wait-AdapterState 'GP' 'Down' $DownTimeoutSec) {
  Emit-Log 'adaptor Down'
  Emit-Ok
  exit 0
}
Fail 'TIMEOUT_ADAPTER' 'GlobalProtect adaptoru Down olmadi'
