# forti-connect.ps1 - FortiClient 7.4.3 SSL VPN tuneline baglanir.
#
# FortiClient konsolu bir Electron uygulamasidir (pencere 'FortiClient - Zero Trust Fabric Agent', Chrome_WidgetWin_1).
# Chromium erisilebilirligi kapali (UIA/MSAA agaci bos) ve CLI yok; bu yuzden adimlar bir makro ile
# (pencereye goreli koordinata tiklama + klavye) yurutulur. Makro: data\forti-macro.json (connect / otp / disconnect).
#
# Onemli: konsol dogrudan Start-Process ile baslatilinca arayuzunu cizmiyor (render sureci olusmuyor);
# Explorer uzerinden Baslat menusu kisayoluyla acilinca 4 sn'de geliyor.
#
# Parametreler: -Tunnel <tunel adi> -User <kullanici> [-MacroFile data\forti-macro.json]   (sifre stdin'in ilk satiri)
# Protokol: LOG / STEP / OTP_REQUIRED (stdin'den kod okur) / OK / ERR <KOD> <metin>
[CmdletBinding()]
param(
  [Parameter(Mandatory = $true)][string]$Tunnel,
  [string]$User = "",
  [string]$MacroFile = "",
  [int]$WindowTimeoutSec = 30,
  [int]$TokenWaitSec = 45,
  [int]$UpTimeoutSec = 90
)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
. (Join-Path $PSScriptRoot 'common.ps1')

$FortiShortcut = 'C:\ProgramData\Microsoft\Windows\Start Menu\Programs\FortiClient VPN\FortiClient VPN.lnk'
$FortiExe = 'C:\Program Files\Fortinet\FortiClient\FortiClient.exe'
$FortiTitle = 'FortiClient'

# Varsayilan makro: 29.10.2026 olcumu (REMOTE ACCESS ekrani). data\forti-macro.json varsa o kullanilir.
# Koordinatlar: cx/cy = pencere sol-ust kosesine gore MANTIKSAL piksel (%100 olcek, pencere 883x704);
# fiziksel konum calisma aninda pencerenin DPI olcegiyle carpilir (monitorler arasi tasinmaya dayanikli).
# Eski bicim x/y (0..1 goreli) de desteklenir ama DPI degisince kayar.
$DefaultMacro = @{
  connect = @(
    @{ type = 'focus' },
    @{ type = 'click'; cx = 473; cy = 409 },     # VPN Name acilir listesi
    @{ type = 'sleep'; ms = 400 },
    @{ type = 'type';  text = '$TUNNEL' },
    @{ type = 'keys';  keys = '{ENTER}' },
    @{ type = 'sleep'; ms = 500 },
    @{ type = 'click'; cx = 473; cy = 440 },     # Username
    @{ type = 'keys';  keys = '^a' },
    @{ type = 'type';  text = '$USER' },
    @{ type = 'click'; cx = 473; cy = 470 },     # Password
    @{ type = 'keys';  keys = '^a' },
    @{ type = 'type';  text = '$PASS' },
    @{ type = 'sleep'; ms = 300 },
    @{ type = 'click'; cx = 433; cy = 533 }      # Connect
  )
  otp = @(
    @{ type = 'focus' },
    @{ type = 'click'; cx = 473; cy = 499 },     # Token alani (Password'un altinda)
    @{ type = 'keys';  keys = '^a' },
    @{ type = 'type';  text = '$OTP' },
    @{ type = 'keys';  keys = '{ENTER}' }        # OK (443,558) yerine Enter: dusuk pencerede dugme kesilebiliyor
  )
  disconnect = @(
    @{ type = 'focus' },
    @{ type = 'click'; cx = 439; cy = 556 }      # Disconnect ('VPN Connected' ekrani, 29.10.2026 olcumu)
  )
}

function Fail([string]$code, [string]$text) { Emit-Err $code $text; exit 1 }

$Pass = Read-StdinLine
if ($null -eq $Pass) { $Pass = '' }

Initialize-Automation

# ---------------------------------------------------------------------------
# Makro yukle
$macro = $DefaultMacro
if ($MacroFile -and (Test-Path $MacroFile)) {
  try {
    $json = Get-Content -Raw -Path $MacroFile | ConvertFrom-Json
    $m = @{}
    foreach ($k in @('connect', 'otp', 'disconnect')) { if ($json.$k) { $m[$k] = @($json.$k) } else { $m[$k] = $DefaultMacro[$k] } }
    $macro = $m
    Emit-Log ("makro dosyasi kullaniliyor: {0}" -f $MacroFile)
  } catch {
    Emit-Log ("makro dosyasi okunamadi, varsayilan kullanilacak: {0}" -f $_.Exception.Message)
  }
} else {
  Emit-Log 'makro dosyasi yok, varsayilan (29.10.2026 olcumu) makro kullaniliyor'
}

# ---------------------------------------------------------------------------
# FortiClient penceresi
function Open-FortiConsole {
  if (Test-Path $FortiShortcut) {
    Start-Process -FilePath 'explorer.exe' -ArgumentList ('"' + $FortiShortcut + '"') | Out-Null
  } else {
    Start-Process -FilePath 'explorer.exe' -ArgumentList ('"' + $FortiExe + '"') | Out-Null
  }
}

Emit-Step 'LAUNCHING'
$st = Get-VpnAdapterStatus
if ($st.FORTI -eq 'Up') { Emit-Log 'Forti adaptoru zaten Up; once kesilmeli (forti-disconnect)' }

$main = Find-FortiWindow
if (-not $main) {
  Emit-Log 'FortiClient konsolu aciliyor (Explorer uzerinden)'
  Open-FortiConsole
  $main = Wait-Until { Find-FortiWindow } $WindowTimeoutSec
}
if (-not $main) { Fail 'WINDOW_NOT_FOUND' 'FortiClient penceresi bulunamadi' }
if (-not (Ensure-Foreground $main)) { Fail 'FOCUS_LOST' 'FortiClient penceresi one alinamadi' }
Set-FortiWindowSize $main
$rect = Get-WindowRect $main
Emit-Log ("FortiClient penceresi hazir (hwnd={0}, {1}x{2})" -f $main, ($rect.Right - $rect.Left), ($rect.Bottom - $rect.Top))

# Onceki deneme yarim kaldiysa (Token ekrani, baglaniyor) once temizle; aksi halde makro kilitli alanlara yazar.
$screen = Wait-Until { $s = Get-FortiScreen $main; if ($s -ne 'UNKNOWN') { return $s } else { return $null } } 8
if (-not $screen) { $screen = 'UNKNOWN' }
Emit-Log ("baslangic ekrani: {0}" -f $screen)
if ($screen -eq 'TOKEN' -or $screen -eq 'BUSY') {
  Emit-Log 'yarim kalmis baglanti temizleniyor'
  Assert-Foreground $main
  if ($screen -eq 'TOKEN') { Invoke-ClickCss $main 558 560 } else { Invoke-ClickCss $main 432 548 }
  $ready = Wait-Until { if ((Get-FortiScreen $main) -eq 'FORM') { return $true } else { return $null } } 15
  if (-not $ready) { Fail 'CONTROL_NOT_FOUND' 'FortiClient giris ekranina donmedi; pencereyi kontrol edin' }
  Start-Sleep -Milliseconds 500
} elseif ($screen -eq 'UNKNOWN') {
  Emit-Log 'UYARI: ekran taninamadi, makro yine de calistiriliyor'
}

# ---------------------------------------------------------------------------
function Invoke-Macro($steps, [hashtable]$vars) {
  foreach ($s in $steps) {
    $type = [string]$s.type
    switch ($type) {
      'focus' { if (-not (Ensure-Foreground $main)) { Fail 'FOCUS_LOST' 'FortiClient penceresi one alinamadi; hicbir sey yazilmadi' } }
      'sleep' { Start-Sleep -Milliseconds ([int]$s.ms) }
      'click' {
        Assert-Foreground $main
        if ($null -ne $s.cx) {
          Invoke-ClickCss $main ([double]$s.cx) ([double]$s.cy)
        } else {
          $r = Get-WindowRect $main
          $x = $r.Left + [int](([double]$s.x) * ($r.Right - $r.Left))
          $y = $r.Top + [int](([double]$s.y) * ($r.Bottom - $r.Top))
          Invoke-MouseClick $x $y
        }
      }
      'type' {
        $t = [string]$s.text
        foreach ($k in $vars.Keys) { $t = $t.Replace('$' + $k, [string]$vars[$k]) }
        Assert-Foreground $main
        Send-Text $t
      }
      'keys' { Assert-Foreground $main; Send-Keys ([string]$s.keys) }
      default { Emit-Log ("bilinmeyen makro adimi: {0}" -f $type) }
    }
    Start-Sleep -Milliseconds 150
  }
}

$vars = @{ TUNNEL = $Tunnel; USER = $User; PASS = $Pass }
Emit-Step 'SELECTING_TARGET'
Emit-Log ("makro calisiyor ({0} adim) - lutfen klavye/fareye dokunmayin" -f $macro.connect.Count)
Emit-Step 'FILLING_CREDENTIALS'
Invoke-Macro $macro.connect $vars
Emit-Log 'Connect tiklandi'

# ---------------------------------------------------------------------------
# Native hata diyalogu (FortiTray) var mi?
function Find-ErrorWindow {
  $pids = @()
  foreach ($n in @('FortiTray', 'FortiClient')) { Get-Process -Name $n -ErrorAction SilentlyContinue | ForEach-Object { $pids += [uint32]$_.Id } }
  foreach ($p in $pids) {
    foreach ($w in [VpnWin32]::TopWindows($p, '#32770', '')) {
      if (-not [VpnWin32]::IsWindowVisible($w)) { continue }
      if ([VpnWin32]::Text($w) -match 'Certificate') { continue }   # sertifika uyarisi hata degil
      $txt = ([VpnWin32]::FindChildren($w, 'Static', '') | ForEach-Object { [VpnWin32]::Text($_) }) -join ' '
      if ($txt -match 'fail|error|invalid|credential|unable|hatal|basarisiz') { return $txt }
    }
  }
  return $null
}

# Connect sonrasi ekran izlenir: sertifika uyarisi gecilir, Token ekrani ya da baglanti beklenir.
$t0 = Get-Date
$tokenSeen = $false
while (((Get-Date) - $t0).TotalSeconds -lt $TokenWaitSec) {
  [void](Resolve-CertWarning)
  $a = Get-VpnAdapterStatus
  if ($a.FORTI -eq 'Up') { Emit-Log 'token istenmeden baglandi'; Emit-Ok; exit 0 }
  $e = Find-ErrorWindow
  if ($e) { Fail 'AUTH_FAILED' $e }
  $s = Get-FortiScreen $main
  if ($s -eq 'TOKEN') { $tokenSeen = $true; break }
  if ($s -eq 'FORM' -and ((Get-Date) - $t0).TotalSeconds -gt 12) {
    Fail 'AUTH_FAILED' 'Connect sonrasi giris ekranina donuldu: sifre reddedildi, tunel secilemedi ya da Connect tiklanamadi'
  }
  Start-Sleep -Milliseconds 500
}
if ($tokenSeen) {
  Emit-Log ("Token ekrani goruldu ({0:n0} sn)" -f ((Get-Date) - $t0).TotalSeconds)
} else {
  Emit-Log ("UYARI: Token ekrani {0} sn icinde taninamadi (son ekran: {1}), kod yine de isteniyor" -f $TokenWaitSec, $s)
}

# Kod beklenirken de sertifika uyarisi cikabilir; okuma bloklamaz, uyarilar gecilmeye devam eder.
Emit-Step 'WAITING_OTP'
Write-Output 'OTP_REQUIRED'
$code = Read-StdinLineWhile { [void](Resolve-CertWarning) }
if (-not $code) {
  if (Ensure-Foreground $main) { Invoke-ClickCss $main 558 560 }   # Token ekranini Cancel ile kapat ki sonraki deneme temiz baslasin
  Fail 'CANCELLED' 'OTP girilmedi'
}

Emit-Step 'SUBMITTING_OTP'
$a = Get-VpnAdapterStatus
if ($a.FORTI -eq 'Up') { Emit-Log 'kod beklenirken baglanti zaten kuruldu'; Emit-Ok; exit 0 }
$main2 = Find-FortiWindow
if ($main2) { $main = $main2 }
# Kod Enter'dan once alanda gorulmeli: alan bossa girdi Forti'ye ulasmamistir, "gonderildi" denmez.
$otpSteps = @($macro.otp)
$lastStep = $otpSteps[-1]
if ($otpSteps.Count -gt 1 -and [string]$lastStep.type -eq 'keys' -and [string]$lastStep.keys -eq '{ENTER}') {
  $typeSteps = @($otpSteps[0..($otpSteps.Count - 2)])
  $ink = 0
  for ($try = 1; $try -le 2 -and $ink -eq 0; $try++) {
    Invoke-Macro $typeSteps (@{ OTP = $code })
    Start-Sleep -Milliseconds 300
    $ink = Get-FortiTokenInk $main
    Emit-Log ("Token alani kontrolu (deneme {0}): {1}" -f $try, $(if ($ink -gt 0) { 'kod yazildi' } else { 'alan bos' }))
  }
  if ($ink -eq 0) { Fail 'OTP_NOT_TYPED' 'kod Token alanina yazilamadi: Forti odakta gorunuyor ama girdi ulasmiyor' }
  Invoke-Macro @($lastStep) (@{})
} else {
  Invoke-Macro $otpSteps (@{ OTP = $code })
}
Emit-Log 'kod gonderildi'

# ---------------------------------------------------------------------------
Emit-Step 'WAIT_UP'
$deadline = (Get-Date).AddSeconds($UpTimeoutSec)
$tokenWarnAt = (Get-Date).AddSeconds(20)
$tokenWarned = $false
while ((Get-Date) -lt $deadline) {
  $a = Get-VpnAdapterStatus
  if ($a.FORTI -eq 'Up') { Emit-Log 'adaptor Up'; Emit-Ok; exit 0 }
  [void](Resolve-CertWarning)
  $e = Find-ErrorWindow
  if ($e) { Fail 'AUTH_FAILED' $e }
  if ((Get-FortiScreen $main) -eq 'FORM' -and ((Get-Date) -gt $deadline.AddSeconds(-($UpTimeoutSec - 8)))) {
    Fail 'AUTH_FAILED' 'kod gonderildikten sonra giris ekranina donuldu: kod reddedilmis olabilir'
  }
  if (-not $tokenWarned -and (Get-Date) -gt $tokenWarnAt -and (Get-FortiScreen $main) -eq 'TOKEN') {
    $tokenWarned = $true
    Emit-Log 'UYARI: kod gonderileli 20 sn oldu, Token ekrani hala acik: kod reddedilmis ya da suresi dolmus olabilir'
  }
  Start-Sleep -Milliseconds 800
}
Fail 'TIMEOUT_ADAPTER' 'Fortinet SSL VPN adaptoru Up olmadi (kod yanlis olabilir ya da makro kalibrasyonu gerekebilir)'
