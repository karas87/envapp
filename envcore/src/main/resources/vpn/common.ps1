# common.ps1 - VPN betiklerinin ortak yardimcilari (dot-source ile yuklenir).
# Dosya ASCII tutulur; Turkce etiketler gerekirse [char] kodlariyla yazilir.
#
# Satir protokolu:
#   LOG <metin> | STEP <DURUM> | OTP_REQUIRED | OK | ERR <KOD> <metin> | ADAPTER FORTI|GP Up|Down | REACH <host> true|false

Set-StrictMode -Off

function Emit-Log([string]$text)  { Write-Output ("LOG {0}" -f $text) }
function Emit-Step([string]$step) { Write-Output ("STEP {0}" -f $step) }
function Emit-Ok()                { Write-Output 'OK' }
function Emit-Err([string]$code, [string]$text) { Write-Output ("ERR {0} {1}" -f $code, $text) }

# ---------------------------------------------------------------------------
# Win32 / UIA
# ---------------------------------------------------------------------------
function Initialize-Automation {
  if (-not ('VpnWin32' -as [type])) {
    Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes
    Add-Type @"
using System;
using System.Text;
using System.Runtime.InteropServices;
using System.Collections.Generic;
public static class VpnWin32 {
  public delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);
  [DllImport("user32.dll")] public static extern bool EnumWindows(EnumWindowsProc cb, IntPtr lParam);
  [DllImport("user32.dll")] public static extern bool EnumChildWindows(IntPtr hWndParent, EnumWindowsProc cb, IntPtr lParam);
  [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint pid);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern int GetWindowText(IntPtr hWnd, StringBuilder sb, int n);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern int GetClassName(IntPtr hWnd, StringBuilder sb, int n);
  [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr hWnd);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr hWnd, int cmd);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hWnd);
  [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint flags, uint dx, uint dy, uint data, UIntPtr extra);
  [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr hWnd, uint Msg, IntPtr wParam, IntPtr lParam);
  [DllImport("user32.dll")] public static extern IntPtr SendMessage(IntPtr hWnd, uint Msg, IntPtr wParam, IntPtr lParam);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern IntPtr SendMessage(IntPtr hWnd, uint Msg, IntPtr wParam, StringBuilder lParam);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern IntPtr SendMessage(IntPtr hWnd, uint Msg, IntPtr wParam, string lParam);
  [DllImport("user32.dll")] public static extern IntPtr GetDlgItem(IntPtr hDlg, int id);
  [DllImport("user32.dll")] public static extern int GetDlgCtrlID(IntPtr hWnd);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr hWnd, out RECT rect);
  [DllImport("user32.dll")] public static extern bool IsWindow(IntPtr hWnd);
  [DllImport("user32.dll")] public static extern bool IsWindowEnabled(IntPtr hWnd);
  [DllImport("user32.dll")] public static extern uint GetDpiForWindow(IntPtr hWnd);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr hWnd, IntPtr hdc, uint flags);
  [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr hWnd, IntPtr after, int x, int y, int cx, int cy, uint flags);
  [DllImport("user32.dll")] public static extern IntPtr GetParent(IntPtr hWnd);
  [DllImport("user32.dll")] public static extern int GetWindowLong(IntPtr hWnd, int nIndex);
  [DllImport("user32.dll", EntryPoint="SendMessage")] public static extern IntPtr SendMessageRect(IntPtr hWnd, uint Msg, IntPtr wParam, ref RECT lParam);
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }

  // Kontrol ID'sine gore (tum alt pencerelerde) ilk eslesen pencere.
  public static IntPtr FindChildById(IntPtr parent, int id) {
    IntPtr found = IntPtr.Zero;
    EnumChildWindows(parent, (h, l) => { if (GetDlgCtrlID(h) == id) { found = h; return false; } return true; }, IntPtr.Zero);
    return found;
  }
  // Sinif onekine ve (istege bagli) metin icerigine gore alt pencereler.
  public static List<IntPtr> FindChildren(IntPtr parent, string classPrefix, string textContains) {
    var r = new List<IntPtr>();
    EnumChildWindows(parent, (h, l) => {
      var c = new StringBuilder(256); GetClassName(h, c, 256);
      if (!string.IsNullOrEmpty(classPrefix) && !c.ToString().StartsWith(classPrefix)) return true;
      if (!string.IsNullOrEmpty(textContains)) {
        var t = new StringBuilder(512); GetWindowText(h, t, 512);
        if (t.ToString().IndexOf(textContains, StringComparison.OrdinalIgnoreCase) < 0) return true;
      }
      r.Add(h);
      return true;
    }, IntPtr.Zero);
    return r;
  }

  public static List<IntPtr> TopWindows(uint pid, string classPrefix, string titleContains) {
    var r = new List<IntPtr>();
    EnumWindows((h, l) => {
      uint p; GetWindowThreadProcessId(h, out p);
      if (pid != 0 && p != pid) return true;
      var c = new StringBuilder(256); GetClassName(h, c, 256);
      var t = new StringBuilder(512); GetWindowText(h, t, 512);
      if (!string.IsNullOrEmpty(classPrefix) && !c.ToString().StartsWith(classPrefix)) return true;
      if (!string.IsNullOrEmpty(titleContains) && t.ToString().IndexOf(titleContains, StringComparison.OrdinalIgnoreCase) < 0) return true;
      r.Add(h);
      return true;
    }, IntPtr.Zero);
    return r;
  }
  public static List<IntPtr> ChildWindows(IntPtr parent, string classPrefix) {
    var r = new List<IntPtr>();
    EnumChildWindows(parent, (h, l) => {
      var c = new StringBuilder(256); GetClassName(h, c, 256);
      if (string.IsNullOrEmpty(classPrefix) || c.ToString().StartsWith(classPrefix)) r.Add(h);
      return true;
    }, IntPtr.Zero);
    return r;
  }
  public static string Text(IntPtr h) { var t = new StringBuilder(1024); GetWindowText(h, t, 1024); return t.ToString(); }
  public static string Class(IntPtr h) { var c = new StringBuilder(256); GetClassName(h, c, 256); return c.ToString(); }
  public static uint Pid(IntPtr h) { uint p; GetWindowThreadProcessId(h, out p); return p; }
}
"@
  }
  Add-Type -AssemblyName System.Windows.Forms | Out-Null
}

# Ust pencereyi one getirir (gerekirse geri yukler). Arka plandan SetForegroundWindow engellenirse ALT hilesi dener.
function Set-Foreground([IntPtr]$hwnd) {
  [void][VpnWin32]::ShowWindow($hwnd, 9)   # SW_RESTORE
  [void][VpnWin32]::ShowWindow($hwnd, 5)   # SW_SHOW
  [void][VpnWin32]::SetForegroundWindow($hwnd)
  Start-Sleep -Milliseconds 250
  if ([VpnWin32]::GetForegroundWindow() -ne $hwnd) {
    [System.Windows.Forms.SendKeys]::SendWait('%')
    [void][VpnWin32]::SetForegroundWindow($hwnd)
    Start-Sleep -Milliseconds 250
  }
}

# Odak bu pencerede ya da ayni surecin bir penceresinde mi (acilir liste gibi Chromium popup'lari ayri pencere olabilir)?
function Test-WindowForeground([IntPtr]$hwnd) {
  $fg = [VpnWin32]::GetForegroundWindow()
  if ($fg -eq [IntPtr]::Zero) { return $false }
  if ($fg -eq $hwnd) { return $true }
  return ([VpnWin32]::Pid($fg) -eq [VpnWin32]::Pid($hwnd))
}

# Pencereyi one alir ve DOGRULAR. Tam ekran bir pencere ustunu kapatsa ya da Windows on plan kilidi SetForegroundWindow'u
# reddetse bile, pencere gecici olarak en uste alinip baslik cubuguna gercek tiklama yapilir. Basarisa $true doner.
function Ensure-Foreground([IntPtr]$hwnd, [int]$attempts = 3) {
  $flags = 0x0013   # NOSIZE|NOMOVE|NOACTIVATE
  for ($i = 1; $i -le $attempts; $i++) {
    [void][VpnWin32]::SetWindowPos($hwnd, [IntPtr](-1), 0, 0, 0, 0, $flags)   # HWND_TOPMOST
    try {
      Set-Foreground $hwnd
      if (Test-WindowForeground $hwnd) { return $true }
      $r = Get-WindowRect $hwnd
      Emit-Log ("pencere one gelmedi, baslik cubuguna tiklaniyor (deneme {0}/{1})" -f $i, $attempts)
      Invoke-MouseClick ([int](($r.Left + $r.Right) / 2)) ($r.Top + 12)
      Start-Sleep -Milliseconds 300
      if (Test-WindowForeground $hwnd) { return $true }
    } finally {
      [void][VpnWin32]::SetWindowPos($hwnd, [IntPtr](-2), 0, 0, 0, 0, $flags) # HWND_NOTOPMOST: normal pencerelerin en ustunde kalir
    }
    Start-Sleep -Milliseconds 300
  }
  return $false
}

# Tiklama/yazmadan once cagrilir: odak hedefte degilse geri alir, alamazsa betigi durdurur.
# Boylece sifre ya da kod hicbir zaman baska bir pencereye yazilmaz.
function Assert-Foreground([IntPtr]$hwnd) {
  if (Test-WindowForeground $hwnd) { return }
  if (Ensure-Foreground $hwnd) { return }
  Emit-Err 'FOCUS_LOST' ("hedef pencere one alinamadi, odak: '{0}'; hicbir sey yazilmadi" -f [VpnWin32]::Text([VpnWin32]::GetForegroundWindow()))
  exit 1
}

# UIA ile, verilen ust pencerenin altinda AutomationId'ye gore kontrol bulur; hwnd (IntPtr) ya da Zero doner.
function Find-UiaHandleById([IntPtr]$root, [string]$automationId) {
  try {
    $el = [System.Windows.Automation.AutomationElement]::FromHandle($root)
    $cond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::AutomationIdProperty, $automationId)
    $found = $el.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $cond)
    if ($found) { return [IntPtr]$found.Current.NativeWindowHandle }
  } catch {}
  return [IntPtr]::Zero
}

# Kontrol ID'sine gore kontrol bulur: once alt pencereler, sonra ayni surecin ust (popup) pencereleri, sonra UIA.
function Find-ControlById([IntPtr]$main, [int]$id, [string]$classPrefix = '') {
  $h = [VpnWin32]::FindChildById($main, $id)
  if ($h -ne [IntPtr]::Zero) { return $h }
  $procId = [VpnWin32]::Pid($main)
  foreach ($w in [VpnWin32]::TopWindows($procId, $classPrefix, '')) {
    if ([VpnWin32]::GetDlgCtrlID($w) -eq $id) { return $w }
  }
  return (Find-UiaHandleById $main ([string]$id))
}

# Ekranda verilen noktaya gercek sol tik.
function Invoke-MouseClick([int]$x, [int]$y) {
  [void][VpnWin32]::SetCursorPos($x, $y)
  Start-Sleep -Milliseconds 80
  [VpnWin32]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)
  [VpnWin32]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)
  Start-Sleep -Milliseconds 150
}

# Bir pencerenin (hwnd) ekran dikdortgeni; merkezine tiklamak icin.
function Get-WindowRect([IntPtr]$hwnd) {
  $r = New-Object VpnWin32+RECT
  [void][VpnWin32]::GetWindowRect($hwnd, [ref]$r)
  return $r
}

# Pencerenin DPI olcegi (1.0 = %100, 1.25 = %125 ...).
# NOT: powershell.exe DPI-farkindaligi olmayan bir surectir; Windows ona GetWindowRect/SetCursorPos koordinatlarini
# zaten %100 olcegine sanallastirir. Bu durumda ek olcekleme YAPILMAZ (29.10.2026: 1.25 uygulaninca tik dugmenin
# altina kaydi). Yalnizca surec DPI-farkinda ise GetDpiForWindow/96 uygulanir.
function Get-WindowScale([IntPtr]$hwnd) {
  try {
    if (-not ('VpnDpi' -as [type])) {
      Add-Type @"
using System; using System.Runtime.InteropServices;
public static class VpnDpi { [DllImport("shcore.dll")] public static extern int GetProcessDpiAwareness(IntPtr h, out int v); }
"@
    }
    $aw = 0
    [void][VpnDpi]::GetProcessDpiAwareness([IntPtr]::Zero, [ref]$aw)
    if ($aw -eq 0) { return 1.0 }   # DPI-unaware: koordinatlar sanallastirilmis, olcekleme yok
    $dpi = [VpnWin32]::GetDpiForWindow($hwnd)
    if ($dpi -gt 0) { return ([double]$dpi / 96.0) }
  } catch {}
  return 1.0
}

# Pencere sol-ust kosesine gore MANTIKSAL (%100 olcek) piksel koordinatina tiklar; fiziksel konum DPI ile hesaplanir.
function Invoke-ClickCss([IntPtr]$hwnd, [double]$cx, [double]$cy) {
  $r = Get-WindowRect $hwnd
  $s = Get-WindowScale $hwnd
  Invoke-MouseClick ([int]($r.Left + $cx * $s)) ([int]($r.Top + $cy * $s))
}

function Invoke-ClickWindowCenter([IntPtr]$hwnd) {
  $r = Get-WindowRect $hwnd
  Invoke-MouseClick ([int](($r.Left + $r.Right) / 2)) ([int](($r.Top + $r.Bottom) / 2))
}

# Klavyeden metin yazar (SendKeys; ozel karakterler kacirilir).
function Send-Text([string]$text) {
  $escaped = ($text -replace '([+^%~(){}\[\]])', '{$1}')
  [System.Windows.Forms.SendKeys]::SendWait($escaped)
  Start-Sleep -Milliseconds 100
}
function Send-Keys([string]$keys) {
  [System.Windows.Forms.SendKeys]::SendWait($keys)
  Start-Sleep -Milliseconds 100
}

# Win32 Edit kontrolune dogrudan metin yazar (WM_SETTEXT), odak gerektirmez.
function Set-EditText([IntPtr]$hwnd, [string]$text) {
  [void][VpnWin32]::SendMessage($hwnd, 0x000C, [IntPtr]::Zero, [string]$text)   # WM_SETTEXT
}

# Win32 Button'a BM_CLICK gonderir.
function Invoke-ButtonClick([IntPtr]$hwnd) {
  [void][VpnWin32]::PostMessage($hwnd, 0x00F5, [IntPtr]::Zero, [IntPtr]::Zero)   # BM_CLICK
  Start-Sleep -Milliseconds 200
}

# Win32 ListBox ogelerini okur.
function Get-ListBoxItems([IntPtr]$hwnd) {
  $items = @()
  $count = [int][VpnWin32]::SendMessage($hwnd, 0x018B, [IntPtr]::Zero, [IntPtr]::Zero)   # LB_GETCOUNT
  for ($k = 0; $k -lt $count; $k++) {
    $len = [int][VpnWin32]::SendMessage($hwnd, 0x018A, [IntPtr]$k, [IntPtr]::Zero)      # LB_GETTEXTLEN
    $sb = New-Object System.Text.StringBuilder ($len + 2)
    [void][VpnWin32]::SendMessage($hwnd, 0x0189, [IntPtr]$k, $sb)                        # LB_GETTEXT
    $items += $sb.ToString()
  }
  return ,$items
}

# Win32 ListBox'ta verilen metne sahip ogeyi secer. Basarili ise $true.
# Once klavye (liste acikken odak listededir: ok tuslari + Enter); GetWindowRect tasinmis pencerede eski konumu
# bildirebildigi icin fare tiki yalnizca yedektir.
function Select-ListBoxItem([IntPtr]$hwnd, [string]$text) {
  $items = Get-ListBoxItems $hwnd
  $idx = -1
  for ($k = 0; $k -lt $items.Count; $k++) {
    if ($items[$k].Trim().ToLower() -eq $text.Trim().ToLower()) { $idx = $k; break }
  }
  if ($idx -lt 0) { return $false }
  $cur = [int][VpnWin32]::SendMessage($hwnd, 0x0188, [IntPtr]::Zero, [IntPtr]::Zero)   # LB_GETCURSEL
  if ($cur -ge 0 -and $cur -lt $items.Count) {
    $delta = $idx - $cur
    if ($delta -gt 0) { Send-Keys ('{DOWN ' + $delta + '}') } elseif ($delta -lt 0) { Send-Keys ('{UP ' + (-$delta) + '}') }
    Start-Sleep -Milliseconds 250
    $after = [int][VpnWin32]::SendMessage($hwnd, 0x0188, [IntPtr]::Zero, [IntPtr]::Zero)
    if ($after -eq $idx) {
      Send-Keys '{ENTER}'
      Start-Sleep -Milliseconds 400
      if (-not [VpnWin32]::IsWindowVisible($hwnd)) { return $true }
    }
  }
  # Yedek: ogenin dikdortgenine gercek fare tiki
  if (-not [VpnWin32]::IsWindowVisible($hwnd)) { return $false }
  $lbRect = Get-WindowRect $hwnd
  $ir = New-Object VpnWin32+RECT
  [void][VpnWin32]::SendMessageRect($hwnd, 0x0198, [IntPtr]$idx, [ref]$ir)   # LB_GETITEMRECT
  $x = $lbRect.Left + [int](($ir.Left + $ir.Right) / 2)
  $y = $lbRect.Top + [int](($ir.Top + $ir.Bottom) / 2)
  Invoke-MouseClick $x $y
  return $true
}

# Edit kontrolu sifre alani mi (ES_PASSWORD stili)?
function Test-PasswordEdit([IntPtr]$hwnd) {
  $style = [VpnWin32]::GetWindowLong($hwnd, -16)   # GWL_STYLE
  return (($style -band 0x0020) -ne 0)              # ES_PASSWORD
}

# Gorunur ve etkin alt pencereler (sinif onekine gore).
function Get-VisibleChildren([IntPtr]$parent, [string]$classPrefix) {
  return @([VpnWin32]::FindChildren($parent, $classPrefix, '') | Where-Object { [VpnWin32]::IsWindowVisible($_) -and [VpnWin32]::IsWindowEnabled($_) })
}

# Bir sureci adiyla bulur (ana surec: --type= icermeyen komut satiri). CIM sorgusu yavastir; sonuc betik boyunca onbellekte tutulur.
$script:MainPidCache = @{}
function Get-MainProcessId([string]$exeName) {
  $cached = $script:MainPidCache[$exeName]
  if ($cached -and (Get-Process -Id $cached -ErrorAction SilentlyContinue)) { return [uint32]$cached }
  $base = [System.IO.Path]::GetFileNameWithoutExtension($exeName)
  $procs = @(Get-Process -Name $base -ErrorAction SilentlyContinue)
  if ($procs.Count -eq 0) { return [uint32]0 }
  if ($procs.Count -eq 1) { $script:MainPidCache[$exeName] = $procs[0].Id; return [uint32]$procs[0].Id }
  $p = Get-CimInstance Win32_Process -Filter ("Name = '{0}'" -f $exeName) | Where-Object { -not ($_.CommandLine -match '--type=') } | Select-Object -First 1
  if ($p) { $script:MainPidCache[$exeName] = $p.ProcessId; return [uint32]$p.ProcessId }
  return [uint32]0
}

# Belirli bir kosul saglanana kadar bekler; sonuc olarak kosulun dondurdugu nesneyi verir.
function Wait-Until([scriptblock]$probe, [int]$timeoutSec, [int]$pollMs = 400) {
  $deadline = (Get-Date).AddSeconds($timeoutSec)
  while ((Get-Date) -lt $deadline) {
    $r = & $probe
    if ($r) { return $r }
    Start-Sleep -Milliseconds $pollMs
  }
  return $null
}

# Baslik/sinif ile ust pencere bekler.
function Wait-Window([uint32]$procId, [string]$classPrefix, [string]$titleContains, [int]$timeoutSec) {
  return Wait-Until {
    $w = [VpnWin32]::TopWindows($procId, $classPrefix, $titleContains) | Where-Object { [VpnWin32]::IsWindowVisible($_) } | Select-Object -First 1
    if ($w) { return $w } else { return $null }
  } $timeoutSec
}

# ---------------------------------------------------------------------------
# Adaptor durumu
# ---------------------------------------------------------------------------
function Get-VpnAdapterStatus {
  $forti = 'Down'
  $gp = 'Down'
  $adapters = Get-NetAdapter -IncludeHidden -ErrorAction SilentlyContinue
  foreach ($a in $adapters) {
    $d = [string]$a.InterfaceDescription
    if ($d -like 'Fortinet SSL VPN*' -and $a.Status -eq 'Up') { $forti = 'Up' }
    if ($d -like 'PANGP Virtual*' -and $a.Status -eq 'Up') { $gp = 'Up' }
  }
  return @{ FORTI = $forti; GP = $gp }
}

# Probe icinde cagrilan fonksiyonlar icin dogrudan stdout'a yazar (Write-Output fonksiyonun donus degerine karisir).
function Write-LogDirect([string]$text) {
  [Console]::Out.WriteLine("LOG $text")
  [Console]::Out.Flush()
}

# FortiClient 'Server Certificate Warning' diyalogu acikse 'Yes' dugmesine basar. Bastiysa $true.
# Yalnizca bu baslikla eslesir: basliginda 'certificate' gecen baska pencerelere (tarayici, KeyStore Explorer) dokunulmaz.
# Yes bulunamazsa korlemesine Enter basilmaz: varsayilan dugme 'No' olabilir.
function Resolve-CertWarning {
  foreach ($w in [VpnWin32]::TopWindows(0, '', 'Server Certificate')) {
    if (-not [VpnWin32]::IsWindowVisible($w)) { continue }
    $title = [VpnWin32]::Text($w)
    if ($title -notmatch '^Server Certificate') { continue }
    $proc = (Get-Process -Id ([VpnWin32]::Pid($w)) -ErrorAction SilentlyContinue).Name
    Write-LogDirect ("sertifika uyarisi gorundu ('{0}', surec={1}, sinif={2}), Yes ile geciliyor" -f $title, $proc, [VpnWin32]::Class($w))
    Set-Foreground $w
    $b = [VpnWin32]::FindChildren($w, 'Button', 'Yes') | Where-Object { [VpnWin32]::IsWindowVisible($_) } | Select-Object -First 1
    if ($b) {
      Invoke-ButtonClick $b
    } else {
      # Win32 dugmesi degilse UI Automation ile dene
      $done = $false
      try {
        $el = [System.Windows.Automation.AutomationElement]::FromHandle($w)
        $cond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::NameProperty, 'Yes')
        $yes = $el.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $cond)
        if ($yes) {
          $yes.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
          $done = $true
        }
      } catch {}
      if (-not $done) { Write-LogDirect 'UYARI: Yes dugmesi bulunamadi, sertifika uyarisini elle onaylayin'; return $false }
    }
    Start-Sleep -Milliseconds 500
    return $true
  }
  return $false
}

# Gorunur FortiClient konsol penceresi. Baslik oneki + surec adi: Chrome/Edge'de 'FortiClient' gecen sekmeler eslesmesin.
function Find-FortiWindow {
  foreach ($w in [VpnWin32]::TopWindows(0, 'Chrome_WidgetWin', 'FortiClient')) {
    if (-not [VpnWin32]::IsWindowVisible($w)) { continue }
    if (-not ([VpnWin32]::Text($w)).StartsWith('FortiClient')) { continue }
    if ((Get-Process -Id ([VpnWin32]::Pid($w)) -ErrorAction SilentlyContinue).Name -ne 'FortiClient') { continue }
    return $w
  }
  return $null
}

# Makro koordinatlari 883x704 pencereye gore olculdu; kullanici boyutlandirdiysa icerik kayar. Konum korunur.
function Set-FortiWindowSize([IntPtr]$hwnd) {
  $r = Get-WindowRect $hwnd
  if (($r.Right - $r.Left) -ne 883 -or ($r.Bottom - $r.Top) -ne 704) {
    [void][VpnWin32]::SetWindowPos($hwnd, [IntPtr]::Zero, 0, 0, 883, 704, 0x0016)   # NOMOVE|NOZORDER|NOACTIVATE
    Start-Sleep -Milliseconds 500
  }
}

# Pencere goruntusunden ekrani siniflar. Koordinatlar mantiksal px; bitmap fiziksel oldugu icin $scale ile carpilir.
function Get-FortiScreenFromBitmap($bmp, [double]$scale) {
  $isBlue = {
    param($cx, $cy)
    $x = [int]($cx * $scale); $y = [int]($cy * $scale)
    if ($x -ge $bmp.Width -or $y -ge $bmp.Height) { return $false }
    $p = $bmp.GetPixel($x, $y)
    return ($p.B -gt 120 -and $p.R -lt 70 -and $p.B -gt $p.G)
  }
  if ((& $isBlue 268 560) -and (& $isBlue 400 560) -and (& $isBlue 515 560)) { return 'TOKEN' }   # Disconnect / OK / Cancel
  if (& $isBlue 382 546) { return 'BUSY' }                                                        # Disconnect (baglaniyor ya da bagli)
  if (& $isBlue 390 533) { return 'FORM' }                                                        # Connect
  return 'UNKNOWN'
}

# FORM | TOKEN | BUSY | UNKNOWN
function Get-FortiScreen([IntPtr]$hwnd) {
  Add-Type -AssemblyName System.Drawing
  $r = Get-WindowRect $hwnd
  $scale = 1.0
  try { $dpi = [VpnWin32]::GetDpiForWindow($hwnd); if ($dpi -gt 0) { $scale = [double]$dpi / 96.0 } } catch {}
  $w = [int](($r.Right - $r.Left) * $scale) + 4
  $h = [int](($r.Bottom - $r.Top) * $scale) + 4
  if ($w -le 4 -or $h -le 4) { return 'UNKNOWN' }
  $bmp = New-Object System.Drawing.Bitmap $w, $h
  try {
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $hdc = $g.GetHdc()
    [void][VpnWin32]::PrintWindow($hwnd, $hdc, 2)
    $g.ReleaseHdc($hdc)
    $g.Dispose()
    return (Get-FortiScreenFromBitmap $bmp $scale)
  } finally {
    $bmp.Dispose()
  }
}

# Token alaninda yazi var mi? Alanin ic bolgesindeki koyu piksel sayisini doner (0 = alan bos).
function Get-FortiTokenInk([IntPtr]$hwnd) {
  Add-Type -AssemblyName System.Drawing
  $r = Get-WindowRect $hwnd
  $scale = 1.0
  try { $dpi = [VpnWin32]::GetDpiForWindow($hwnd); if ($dpi -gt 0) { $scale = [double]$dpi / 96.0 } } catch {}
  $w = [int](($r.Right - $r.Left) * $scale) + 4
  $h = [int](($r.Bottom - $r.Top) * $scale) + 4
  if ($w -le 4 -or $h -le 4) { return 0 }
  $bmp = New-Object System.Drawing.Bitmap $w, $h
  try {
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $hdc = $g.GetHdc()
    [void][VpnWin32]::PrintWindow($hwnd, $hdc, 2)
    $g.ReleaseHdc($hdc)
    $g.Dispose()
    $ink = 0
    for ($y = [int](491 * $scale); $y -le [int](508 * $scale); $y++) {
      for ($x = [int](358 * $scale); $x -le [int](592 * $scale); $x += 2) {
        $p = $bmp.GetPixel($x, $y)
        if ($p.R -lt 110 -and $p.G -lt 110 -and $p.B -lt 110) { $ink++ }
      }
    }
    return $ink
  } finally {
    $bmp.Dispose()
  }
}

# stdin'den bir satir okurken $onTick'i calistirmaya devam eder. [Console]::In async degildir (SyncTextReader bloklar);
# bu yuzden ham akis kullanilir. Sifre gibi onceki satirlar Console.In ile okunmus olabilir, sonraki satirlar buradan gelir.
function Read-StdinLineWhile([scriptblock]$onTick, [int]$pollMs = 700) {
  $reader = New-Object System.IO.StreamReader([Console]::OpenStandardInput())
  $task = $reader.ReadLineAsync()
  while (-not $task.IsCompleted) {
    & $onTick | Out-Null
    [void]$task.Wait($pollMs)
  }
  $line = $task.Result
  if ($null -eq $line) { return $null }
  return $line.Trim()
}

# Istemcilerin aktif (son secili) hedefi: Forti tunel adi, GP portal adresi. Yalnizca adaptor Up iken anlamlidir.
function Get-ActiveTargets {
  $forti = ''
  $gp = ''
  try { $forti = [string](Get-ItemProperty 'HKCU:\Software\Fortinet\FortiClient\FA_VPN' -ErrorAction Stop).connection } catch {}
  if (-not $forti) {
    try {
      $cn = [string](Get-ItemProperty 'HKLM:\SOFTWARE\Fortinet\FortiClient\FA_VPN' -ErrorAction Stop).connection_name
      if ($cn) { $forti = ($cn -split '\\')[-1] }
    } catch {}
  }
  try { $gp = [string](Get-ItemProperty 'HKCU:\Software\Palo Alto Networks\GlobalProtect\Settings' -ErrorAction Stop).LastUrl } catch {}
  return @{ FORTI = $forti; GP = $gp }
}

function Wait-AdapterState([string]$client, [string]$wanted, [int]$timeoutSec) {
  $deadline = (Get-Date).AddSeconds($timeoutSec)
  while ((Get-Date) -lt $deadline) {
    $st = Get-VpnAdapterStatus
    if ($st[$client] -eq $wanted) { return $true }
    Start-Sleep -Milliseconds 700
  }
  return $false
}

# host veya host:port erisilebilir mi (ICMP ya da TCP).
function Test-HostReachable([string]$target, [int]$timeoutMs) {
  try {
    if ($target -match '^(.+):(\d+)$') {
      $h = $Matches[1]; $port = [int]$Matches[2]
      $c = New-Object System.Net.Sockets.TcpClient
      $ar = $c.BeginConnect($h, $port, $null, $null)
      $ok = $ar.AsyncWaitHandle.WaitOne($timeoutMs)
      if ($ok) { try { $c.EndConnect($ar) } catch { $ok = $false } }
      $c.Close()
      return [bool]$ok
    }
    $ping = New-Object System.Net.NetworkInformation.Ping
    $res = $ping.Send($target, $timeoutMs)
    return ($res.Status -eq 'Success')
  } catch {
    return $false
  }
}

# stdin'den bir satir okur (sifre / OTP). Bos donerse null.
function Read-StdinLine {
  $line = [Console]::In.ReadLine()
  if ($null -eq $line) { return $null }
  return $line.Trim()
}
