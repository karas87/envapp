# otp-listen.ps1 - Phone Link (Telefon Baglantisi) toast bildirimlerinden SMS kodunu yakalar.
#
# Parametreler:
#   -NotBefore  ISO-8601 (ornek 2026-10-29T00:30:00+03:00); bundan eski bildirimler yok sayilir.
#   -TimeoutSec toplam bekleme suresi.
#   -AppFilter  uygulama adi/AUMID icin regex (varsayilan Phone Link / YourPhone / Telefon).
#   -Any        uygulama filtresi uygulanmaz (test icin).
# Cikti:
#   LOG ...            ilerleme
#   OTP <metin>        kod iceren bildirim metni (Java tarafi kodu yeniden ayiklar)
#   OK / ERR TIMEOUT ...
[CmdletBinding()]
param(
  [string]$NotBefore = "",
  [int]$TimeoutSec = 120,
  [string]$AppFilter = "Phone Link|YourPhone|Telefon|CrossDevice",
  [switch]$Any,
  [int]$PollMs = 1000
)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
. (Join-Path $PSScriptRoot 'common.ps1')

try {
  Add-Type -AssemblyName System.Runtime.WindowsRuntime
  $null = [Windows.UI.Notifications.Management.UserNotificationListener, Windows.UI.Notifications, ContentType = WindowsRuntime]
  $null = [Windows.UI.Notifications.NotificationKinds, Windows.UI.Notifications, ContentType = WindowsRuntime]
  $null = [Windows.UI.Notifications.KnownNotificationBindings, Windows.UI.Notifications, ContentType = WindowsRuntime]
  $null = [Windows.UI.Notifications.UserNotification, Windows.UI.Notifications, ContentType = WindowsRuntime]
} catch {
  Emit-Err 'SCRIPT' ("WinRT yuklenemedi: " + $_.Exception.Message)
  exit 1
}

$asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
  })[0]
function Await-Op($op, $resultType) {
  $asTask = $asTaskGeneric.MakeGenericMethod($resultType)
  $task = $asTask.Invoke($null, @($op))
  $null = $task.Wait(-1)
  return $task.Result
}

$listener = [Windows.UI.Notifications.Management.UserNotificationListener]::Current
$access = "$($listener.GetAccessStatus())"
if ($access -ne 'Allowed') {
  try {
    $access = "$(Await-Op ($listener.RequestAccessAsync()) ([Windows.UI.Notifications.Management.UserNotificationListenerAccessStatus]))"
  } catch {}
  if ($access -ne 'Allowed') {
    Emit-Err 'NO_ACCESS' "Bildirim erisimi yok ($access). Ayarlar > Gizlilik > Bildirimler > uygulamalarin bildirimlere erismesine izin verin."
    exit 1
  }
}

$listType = [System.Collections.Generic.IReadOnlyList[Windows.UI.Notifications.UserNotification]]
function Get-Toasts {
  $op = $listener.GetNotificationsAsync([Windows.UI.Notifications.NotificationKinds]::Toast)
  return (Await-Op $op $listType)
}
function Get-ToastText($n) {
  $texts = @()
  try {
    $binding = $n.Notification.Visual.GetBinding([Windows.UI.Notifications.KnownNotificationBindings]::ToastGeneric)
    if ($binding) { foreach ($t in $binding.GetTextElements()) { $texts += $t.Text } }
  } catch {}
  return ($texts -join ' ')
}
function Get-ToastApp($n) {
  $app = ''; $aumid = ''
  try { $app = [string]$n.AppInfo.DisplayInfo.DisplayName } catch {}
  try { $aumid = [string]$n.AppInfo.AppUserModelId } catch {}
  return ($app + '|' + $aumid)
}

$nb = [DateTimeOffset]::MinValue
if ($NotBefore) {
  try { $nb = [DateTimeOffset]::Parse($NotBefore) } catch { Emit-Log "NotBefore okunamadi, tum bildirimler dikkate alinacak: $NotBefore" }
}

$seen = @{}
# Baslangicta mevcut (eski) bildirimleri isaretle; NotBefore'dan yeni olanlar yine de degerlendirilir.
try {
  foreach ($n in (Get-Toasts)) {
    if ($n.CreationTime -lt $nb) { $seen[$n.Id] = $true }
  }
} catch {}

Emit-Log ("Phone Link bildirimleri dinleniyor ({0} sn, filtre: {1})" -f $TimeoutSec, $(if ($Any) { 'yok' } else { $AppFilter }))
$deadline = (Get-Date).AddSeconds($TimeoutSec)
while ((Get-Date) -lt $deadline) {
  try {
    foreach ($n in (Get-Toasts)) {
      if ($seen.ContainsKey($n.Id)) { continue }
      $seen[$n.Id] = $true
      if ($n.CreationTime -lt $nb) { continue }
      $app = Get-ToastApp $n
      if (-not $Any -and ($app -notmatch $AppFilter)) {
        Emit-Log ("bildirim atlandi (app={0})" -f $app)
        continue
      }
      $text = Get-ToastText $n
      if ($text -match '(?<!\d)\d{4,8}(?!\d)') {
        Write-Output ("OTP {0}" -f ($text -replace '[\r\n]+', ' '))
        Emit-Ok
        exit 0
      } else {
        Emit-Log ("bildirimde kod yok (app={0}): {1}" -f $app, ($text -replace '[\r\n]+', ' '))
      }
    }
  } catch {
    Emit-Log ("sorgu hatasi: " + $_.Exception.Message)
  }
  Start-Sleep -Milliseconds $PollMs
}
Emit-Err 'TIMEOUT' 'SMS bildirimi gelmedi'
exit 2
