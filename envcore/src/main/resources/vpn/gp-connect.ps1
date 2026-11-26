# gp-connect.ps1 - GlobalProtect (PanGPA 6.3) ile portala baglanir.
#
# Parametreler: -Portal <adres> -User <kullanici>   (sifre stdin'in ilk satiri)
# Protokol: LOG / STEP / OTP_REQUIRED (stdin'den kod okur) / OK / ERR <KOD> <metin>
#
# Kontrol haritasi (F0 kesfi, GlobalProtect 6.3.3, pencere class '#32770' baslik 'GlobalProtect'):
#   1157 Button        hamburger menu
#   1119 MFCMenuButton portal acilir listesi (metni = aktif portal)
#   1200 ListBox       portal listesi (1119'a tiklaninca gorunur; son oge 'Manage Portals')
#   1160 Button        Connect / Disconnect
#   1165 Static        durum metni (Disconnected / Connecting / Connected ...)
#   Kimlik ve OTP alanlari dinamik: 'Edit' sinifli gorunur kontroller (ES_PASSWORD stili = sifre).
[CmdletBinding()]
param(
  [Parameter(Mandatory = $true)][string]$Portal,
  [string]$User = "",
  [int]$WindowTimeoutSec = 20,
  [int]$CredTimeoutSec = 40,
  [int]$OtpWindowTimeoutSec = 60,
  [int]$UpTimeoutSec = 90
)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
. (Join-Path $PSScriptRoot 'common.ps1')

$Ui = @{
  Exe        = 'C:\Program Files\Palo Alto Networks\GlobalProtect\PanGPA.exe'
  Title      = 'GlobalProtect'
  Class      = '#32770'
  PortalBtn  = 1119
  PortalList = 1200
  ConnectBtn = 1160
  StatusText = 1165
}

function Fail([string]$code, [string]$text) { Emit-Err $code $text; exit 1 }

# Sifreyi stdin'den al (argumanlarda gorunmesin)
$Pass = Read-StdinLine
if ($null -eq $Pass) { $Pass = '' }

Initialize-Automation

# ---------------------------------------------------------------------------
Emit-Step 'LAUNCHING'
$gpPid = Get-MainProcessId 'PanGPA.exe'
if ($gpPid -eq 0) { Emit-Log 'PanGPA calismiyor, baslatiliyor' }
# Pencereyi gostermek icin PanGPA'yi (yeniden) calistirmak yeterli
Start-Process -FilePath $Ui.Exe | Out-Null
$main = Wait-Until {
  $p = Get-MainProcessId 'PanGPA.exe'
  if ($p -eq 0) { return $null }
  $w = [VpnWin32]::TopWindows($p, $Ui.Class, $Ui.Title) | Where-Object { [VpnWin32]::IsWindowVisible($_) } | Select-Object -First 1
  if ($w) { return $w } else { return $null }
} $WindowTimeoutSec
if (-not $main) { Fail 'WINDOW_NOT_FOUND' 'GlobalProtect penceresi acilmadi' }
Set-Foreground $main
Emit-Log ("GlobalProtect penceresi hazir (hwnd={0})" -f $main)

function Get-Ctl([int]$id) { return [VpnWin32]::FindChildById($main, $id) }
function Get-StatusText {
  $h = Get-Ctl $Ui.StatusText
  if ($h -eq [IntPtr]::Zero) { return '' }
  return [VpnWin32]::Text($h)
}
function Get-ConnectBtnText {
  $h = Get-Ctl $Ui.ConnectBtn
  if ($h -eq [IntPtr]::Zero) { return '' }
  return [VpnWin32]::Text($h)
}

# Zaten bagli ve dogru portal ise cik
$portalBtn = Get-Ctl $Ui.PortalBtn
if ($portalBtn -eq [IntPtr]::Zero) { Fail 'CONTROL_NOT_FOUND' 'portal dugmesi (1119) bulunamadi' }
$currentPortal = [VpnWin32]::Text($portalBtn)
Emit-Log ("aktif portal: '{0}', durum: '{1}'" -f $currentPortal, (Get-StatusText))

# ---------------------------------------------------------------------------
Emit-Step 'SELECTING_TARGET'
if ($currentPortal.Trim().ToLower() -ne $Portal.Trim().ToLower()) {
  Emit-Log ("portal degistiriliyor: {0} -> {1}" -f $currentPortal, $Portal)
  Set-Foreground $main
  Invoke-ClickWindowCenter $portalBtn
  $list = Wait-Until {
    $l = Find-ControlById $main $Ui.PortalList 'ListBox'
    if ($l -ne [IntPtr]::Zero -and [VpnWin32]::IsWindowVisible($l)) { return $l } else { return $null }
  } 5
  if (-not $list) {
    # Teshis: surecin gorunur ust pencereleri
    $diag = @()
    foreach ($w in [VpnWin32]::TopWindows([VpnWin32]::Pid($main), '', '')) {
      if ([VpnWin32]::IsWindowVisible($w)) { $diag += ("{0}:{1}:'{2}'" -f $w, [VpnWin32]::Class($w), [VpnWin32]::Text($w)) }
    }
    Emit-Log ("teshis - gorunur ust pencereler: {0}" -f ($diag -join ' ; '))
    Emit-Log ("teshis - on plandaki pencere: {0}" -f [VpnWin32]::GetForegroundWindow())
    [void][VpnWin32]::PostMessage($main, 0x0100, [IntPtr]0x1B, [IntPtr]::Zero)
    Fail 'CONTROL_NOT_FOUND' 'portal listesi (1200) acilmadi'
  }
  Emit-Log ("portal listesi bulundu (hwnd={0})" -f $list)
  $items = Get-ListBoxItems $list
  Emit-Log ("portal listesi: {0}" -f ($items -join ' | '))
  if (-not (Select-ListBoxItem $list $Portal)) {
    [void][VpnWin32]::PostMessage($main, 0x0100, [IntPtr]0x1B, [IntPtr]::Zero)
    Fail 'CONTROL_NOT_FOUND' ("portal listede yok: {0} (GlobalProtect > Manage Portals ile ekleyin)" -f $Portal)
  }
  $ok = Wait-Until {
    $t = [VpnWin32]::Text((Get-Ctl $Ui.PortalBtn))
    if ($t.Trim().ToLower() -eq $Portal.Trim().ToLower()) { return $true } else { return $null }
  } 8
  if (-not $ok) { Fail 'CONTROL_NOT_FOUND' ("portal secimi dogrulanamadi, dugme metni: '{0}'" -f [VpnWin32]::Text((Get-Ctl $Ui.PortalBtn))) }
  Emit-Log 'portal secildi'
  Start-Sleep -Milliseconds 800
} else {
  Emit-Log 'portal zaten secili'
}

# ---------------------------------------------------------------------------
Emit-Step 'FILLING_CREDENTIALS'
$btnText = Get-ConnectBtnText
if ($btnText -match 'Disconnect') {
  Emit-Log 'istemci bagli gorunuyor, once kesiliyor'
  Invoke-ButtonClick (Get-Ctl $Ui.ConnectBtn)
  [void](Wait-AdapterState 'GP' 'Down' 30)
  Start-Sleep -Seconds 1
}
$connectBtn = Get-Ctl $Ui.ConnectBtn
if ($connectBtn -eq [IntPtr]::Zero) { Fail 'CONTROL_NOT_FOUND' 'Connect dugmesi (1160) bulunamadi' }
Set-Foreground $main
Invoke-ButtonClick $connectBtn
Emit-Log 'Connect tiklandi, kimlik alanlari bekleniyor'

# Connect sonrasi uc olasilik:
#   (a) >=2 Edit: kullanici/sifre paneli  (Tekirdag, Gaziantep, Basaksehir)
#   (b) tek Edit: kimlik GlobalProtect'te kayitli, dogrudan OTP kutusu  (kurumsal portal)
#   (c) adaptor Up: kimlik ve kod istenmeden baglandi
$credResult = Wait-Until {
  $a = Get-VpnAdapterStatus
  if ($a.GP -eq 'Up') { return 'UP' }
  $e = @(Get-VisibleChildren $main 'Edit')
  if ($e.Count -ge 1) { return ,$e }
  return $null
} $CredTimeoutSec
if ($credResult -is [string] -and $credResult -eq 'UP') { Emit-Log 'kimlik istenmeden baglandi'; Emit-Ok; exit 0 }
if (-not $credResult) {
  Emit-Log ("giris alani gorunmedi (durum: '{0}'), adaptor bekleniyor" -f (Get-StatusText))
  if (Wait-AdapterState 'GP' 'Up' $UpTimeoutSec) { Emit-Log 'adaptor Up'; Emit-Ok; exit 0 }
  Fail 'CONTROL_NOT_FOUND' ("kullanici/sifre alanlari bulunamadi (durum: '{0}')" -f (Get-StatusText))
}
$edits = @($credResult)
$passEdit = $null; $userEdit = $null; $otpEdit = $null

function Find-SubmitButton {
  foreach ($name in @('Sign In', 'Connect', 'OK', 'Continue', 'Submit', 'Oturum', 'Baglan', 'Tamam')) {
    $b = [VpnWin32]::FindChildren($main, 'Button', $name) | Where-Object { [VpnWin32]::IsWindowVisible($_) } | Select-Object -First 1
    if ($b) { return $b }
  }
  return $null
}
function Invoke-Submit([IntPtr]$edit) {
  $b = Find-SubmitButton
  if ($b) {
    Emit-Log ("gonder dugmesi: '{0}'" -f [VpnWin32]::Text($b))
    Invoke-ButtonClick $b
  } else {
    Emit-Log 'gonder dugmesi bulunamadi, Enter gonderiliyor'
    Set-Foreground $main
    [void][VpnWin32]::PostMessage($edit, 0x0100, [IntPtr]0x0D, [IntPtr]::Zero)
    Send-Keys '{ENTER}'
  }
}

if ($edits.Count -ge 2) {
  foreach ($e in $edits) { if (Test-PasswordEdit $e) { $passEdit = $e } }
  foreach ($e in $edits) { if ($e -ne $passEdit -and -not $userEdit) { $userEdit = $e } }
  if (-not $passEdit) { $passEdit = $edits[1]; $userEdit = $edits[0] }
  Emit-Log ("alanlar: user={0} pass={1}" -f $userEdit, $passEdit)
  if ($User) { Set-EditText $userEdit $User }
  Set-EditText $passEdit $Pass
  Start-Sleep -Milliseconds 300
  Invoke-Submit $passEdit
} else {
  # Kisa bir sure daha bekle: ikinci alan gecikmeli gelebilir
  $more = Wait-Until { $e = @(Get-VisibleChildren $main 'Edit'); if ($e.Count -ge 2) { return ,$e } else { return $null } } 3
  if ($more) {
    $edits = @($more)
    foreach ($e in $edits) { if (Test-PasswordEdit $e) { $passEdit = $e } }
    foreach ($e in $edits) { if ($e -ne $passEdit -and -not $userEdit) { $userEdit = $e } }
    if (-not $passEdit) { $passEdit = $edits[1]; $userEdit = $edits[0] }
    Emit-Log ("alanlar (gecikmeli): user={0} pass={1}" -f $userEdit, $passEdit)
    if ($User) { Set-EditText $userEdit $User }
    Set-EditText $passEdit $Pass
    Start-Sleep -Milliseconds 300
    Invoke-Submit $passEdit
  } else {
    $otpEdit = $edits[0]
    Emit-Log ("tek giris alani gorundu (hwnd={0}): kimlik kayitli, dogrudan kod isteniyor" -f $otpEdit)
  }
}

# ---------------------------------------------------------------------------
# OTP alani: kimlik alanlari kaybolup yeni (bos) bir Edit gelir ya da ayni panelde ek Edit cikar.
# Bazi portallar (ornek: Tekirdag) OTP istemez; adaptor Up ya da durum 'Connected' olursa dogrudan gecilir.
if (-not $otpEdit) { $otpEdit = Wait-Until {
  $a = Get-VpnAdapterStatus
  if ($a.GP -eq 'Up') { return 'CONNECTED' }
  $st = Get-StatusText
  if ($st -match 'Connected' -and $st -notmatch 'Disconnected') { return 'CONNECTED' }
  $e = Get-VisibleChildren $main 'Edit'
  foreach ($x in $e) {
    if ($x -ne $userEdit -and $x -ne $passEdit) { return $x }
  }
  # Ayni alanlar yeniden gelmis olabilir (hatali sifre) - statik metinlerde ipucu ara
  $statics = [VpnWin32]::FindChildren($main, 'Static', '') | Where-Object { [VpnWin32]::IsWindowVisible($_) } | ForEach-Object { [VpnWin32]::Text($_) }
  $joined = ($statics -join ' ')
  if ($joined -match 'invalid|failed|incorrect|hatal|basarisiz|Authentication') { return 'AUTH_FAILED:' + $joined }
  if (($e.Count -eq 1) -and ($joined -match 'code|kod|token|OTP|SMS|passcode|challenge')) { return $e[0] }
  return $null
} $OtpWindowTimeoutSec }

if ($otpEdit -is [string] -and $otpEdit -eq 'CONNECTED') {
  Emit-Log 'OTP istenmeden baglandi'
} elseif ($otpEdit -is [string] -and $otpEdit.StartsWith('AUTH_FAILED:')) {
  Fail 'AUTH_FAILED' $otpEdit.Substring(12)
} elseif (-not $otpEdit) {
  if (Wait-AdapterState 'GP' 'Up' 10) { Emit-Log 'adaptor Up'; Emit-Ok; exit 0 }
  Fail 'CONTROL_NOT_FOUND' ("OTP alani gorunmedi (durum: '{0}')" -f (Get-StatusText))
} else {
  Emit-Step 'WAITING_OTP'
  Write-Output 'OTP_REQUIRED'
  $code = Read-StdinLine
  if (-not $code) { Fail 'CANCELLED' 'OTP girilmedi' }
  Emit-Step 'SUBMITTING_OTP'
  Set-EditText $otpEdit $code
  Start-Sleep -Milliseconds 300
  Invoke-Submit $otpEdit
  Emit-Log 'kod gonderildi'
}

# ---------------------------------------------------------------------------
Emit-Step 'WAIT_UP'
$deadline = (Get-Date).AddSeconds($UpTimeoutSec)
while ((Get-Date) -lt $deadline) {
  $st = Get-VpnAdapterStatus
  if ($st.GP -eq 'Up') { Emit-Log ("adaptor Up, durum: '{0}'" -f (Get-StatusText)); Emit-Ok; exit 0 }
  $txt = Get-StatusText
  if ($txt -match 'fail|error|invalid|hatal|basarisiz') { Fail 'AUTH_FAILED' ("istemci durumu: {0}" -f $txt) }
  Start-Sleep -Milliseconds 800
}
Fail 'TIMEOUT_ADAPTER' ("GlobalProtect adaptoru Up olmadi (durum: '{0}')" -f (Get-StatusText))
