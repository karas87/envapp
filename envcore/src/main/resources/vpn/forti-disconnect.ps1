# forti-disconnect.ps1 - FortiClient SSL VPN baglantisini keser (makro ile arayuzden).
# Parametreler: [-MacroFile data\forti-macro.json]
[CmdletBinding()]
param(
  [string]$MacroFile = "",
  [int]$WindowTimeoutSec = 30,
  [int]$DownTimeoutSec = 30
)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
. (Join-Path $PSScriptRoot 'common.ps1')

$FortiShortcut = 'C:\ProgramData\Microsoft\Windows\Start Menu\Programs\FortiClient VPN\FortiClient VPN.lnk'
$FortiExe = 'C:\Program Files\Fortinet\FortiClient\FortiClient.exe'
$DefaultDisconnect = @(
  @{ type = 'focus' },
  @{ type = 'click'; cx = 439; cy = 556 }   # Disconnect ('VPN Connected' ekrani), mantiksal px, DPI ile olceklenir
)
function Fail([string]$code, [string]$text) { Emit-Err $code $text; exit 1 }

Initialize-Automation
$st = Get-VpnAdapterStatus
if ($st.FORTI -ne 'Up') { Emit-Log 'Forti adaptoru zaten Down'; Emit-Ok; exit 0 }

$steps = $DefaultDisconnect
if ($MacroFile -and (Test-Path $MacroFile)) {
  try {
    $json = Get-Content -Raw -Path $MacroFile | ConvertFrom-Json
    if ($json.disconnect) { $steps = @($json.disconnect); Emit-Log ("makro dosyasi kullaniliyor: {0}" -f $MacroFile) }
  } catch { Emit-Log ("makro dosyasi okunamadi: {0}" -f $_.Exception.Message) }
}

Emit-Step 'DISCONNECTING'
$main = Find-FortiWindow
if (-not $main) {
  Emit-Log 'FortiClient konsolu aciliyor (Explorer uzerinden)'
  $target = if (Test-Path $FortiShortcut) { $FortiShortcut } else { $FortiExe }
  Start-Process -FilePath 'explorer.exe' -ArgumentList ('"' + $target + '"') | Out-Null
  $main = Wait-Until { Find-FortiWindow } $WindowTimeoutSec
}
if (-not $main) { Fail 'WINDOW_NOT_FOUND' 'FortiClient penceresi bulunamadi' }
if (-not (Ensure-Foreground $main)) { Fail 'FOCUS_LOST' 'FortiClient penceresi one alinamadi' }
Set-FortiWindowSize $main
$ready = Wait-Until { if ((Get-FortiScreen $main) -eq 'BUSY') { return $true } else { return $null } } 8
if (-not $ready) { Emit-Log ("UYARI: Disconnect ekrani taninamadi (ekran: {0}), yine de tiklaniyor" -f (Get-FortiScreen $main)) }

foreach ($s in $steps) {
  switch ([string]$s.type) {
    'focus' { if (-not (Ensure-Foreground $main)) { Fail 'FOCUS_LOST' 'FortiClient penceresi one alinamadi' } }
    'sleep' { Start-Sleep -Milliseconds ([int]$s.ms) }
    'click' {
      Assert-Foreground $main
      if ($null -ne $s.cx) {
        Invoke-ClickCss $main ([double]$s.cx) ([double]$s.cy)
      } else {
        $r = Get-WindowRect $main
        Invoke-MouseClick ($r.Left + [int](([double]$s.x) * ($r.Right - $r.Left))) ($r.Top + [int](([double]$s.y) * ($r.Bottom - $r.Top)))
      }
    }
    'keys' { Assert-Foreground $main; Send-Keys ([string]$s.keys) }
    'type' { Assert-Foreground $main; Send-Text ([string]$s.text) }
  }
  Start-Sleep -Milliseconds 150
}

if (Wait-AdapterState 'FORTI' 'Down' $DownTimeoutSec) { Emit-Log 'adaptor Down'; Emit-Ok; exit 0 }
Fail 'TIMEOUT_ADAPTER' 'Fortinet SSL VPN adaptoru Down olmadi (makro kalibrasyonu gerekebilir)'
