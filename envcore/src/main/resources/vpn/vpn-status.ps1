# vpn-status.ps1 - VPN sanal adaptorlerinin durumunu ve istege bagli host erisilebilirligini yazar.
# Cikti:
#   ADAPTER FORTI Up|Down
#   ADAPTER GP Up|Down
#   REACH <host> true|false      (-CheckHost "h1,h2:port" verilirse)
#   OK
[CmdletBinding()]
param(
  [string]$CheckHost = ""
)
$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
. (Join-Path $PSScriptRoot 'common.ps1')

try {
  $st = Get-VpnAdapterStatus
  Write-Output ("ADAPTER FORTI {0}" -f $st.FORTI)
  Write-Output ("ADAPTER GP {0}" -f $st.GP)
  # Aktif hedef (tunel adi / portal) - yalnizca bagli istemci icin
  $tg = Get-ActiveTargets
  if ($st.FORTI -eq 'Up' -and $tg.FORTI) { Write-Output ("TARGET FORTI {0}" -f $tg.FORTI) }
  if ($st.GP -eq 'Up' -and $tg.GP) { Write-Output ("TARGET GP {0}" -f $tg.GP) }
} catch {
  Emit-Err 'SCRIPT' ("adaptor sorgusu basarisiz: " + $_.Exception.Message)
  exit 1
}

if ($CheckHost) {
  foreach ($h in ($CheckHost -split ',')) {
    $h = $h.Trim()
    if (-not $h) { continue }
    $ok = Test-HostReachable $h 1500
    Write-Output ("REACH {0} {1}" -f $h, ($ok.ToString().ToLower()))
  }
}
Write-Output 'OK'
