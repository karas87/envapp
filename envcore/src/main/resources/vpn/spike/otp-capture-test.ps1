# otp-capture-test.ps1 - Faz 0 kesif betigi.
# Windows bildirim dinleyicisi (UserNotificationListener) uzerinden mevcut toast bildirimlerini listeler.
# Phone Link (Telefon Baglantisi) SMS bildiriminin hangi alanlarla geldigini gormek icin kullanilir.
#
# Kullanim:
#   powershell -NoProfile -ExecutionPolicy Bypass -File otp-capture-test.ps1            # su anki bildirimleri listele
#   powershell -NoProfile -ExecutionPolicy Bypass -File otp-capture-test.ps1 -Watch 120 # 120 sn boyunca yeni gelenleri yazdir
#
# Beklenen: Telefona bir SMS gelince asagidaki gibi bir satir gorulmeli:
#   NEW id=.. app='Phone Link' aumid='Microsoft.YourPhone_8wekyb3d8bbwe!App' time=.. text='...'

[CmdletBinding()]
param(
  [int]$Watch = 0,
  [int]$PollMs = 1000
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

# WinRT tiplerini yukle (AsTask icin System.Runtime.WindowsRuntime gerekir)
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.UI.Notifications.Management.UserNotificationListener, Windows.UI.Notifications, ContentType = WindowsRuntime]
$null = [Windows.UI.Notifications.NotificationKinds, Windows.UI.Notifications, ContentType = WindowsRuntime]
$null = [Windows.UI.Notifications.KnownNotificationBindings, Windows.UI.Notifications, ContentType = WindowsRuntime]
$null = [Windows.UI.Notifications.UserNotification, Windows.UI.Notifications, ContentType = WindowsRuntime]

# IAsyncOperation<T> -> Task<T> koprusu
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
$access = $listener.GetAccessStatus()
Write-Output "AccessStatus=$access"
if ("$access" -ne 'Allowed') {
  $req = Await-Op ($listener.RequestAccessAsync()) ([Windows.UI.Notifications.Management.UserNotificationListenerAccessStatus])
  Write-Output "RequestAccessAsync=$req"
  if ("$req" -ne 'Allowed') {
    Write-Output "Bildirim erisimi yok. Ayarlar > Gizlilik ve guvenlik > Bildirimler > 'Uygulamalarin bildirimlere erismesine izin ver' acin."
    exit 1
  }
}

$listType = [System.Collections.Generic.IReadOnlyList[Windows.UI.Notifications.UserNotification]]

function Get-Toasts {
  $op = $listener.GetNotificationsAsync([Windows.UI.Notifications.NotificationKinds]::Toast)
  return (Await-Op $op $listType)
}

function Describe-Toast($n, [string]$prefix) {
  $app = ''
  $aumid = ''
  try { $app = $n.AppInfo.DisplayInfo.DisplayName } catch {}
  try { $aumid = $n.AppInfo.AppUserModelId } catch {}
  $texts = @()
  try {
    $binding = $n.Notification.Visual.GetBinding([Windows.UI.Notifications.KnownNotificationBindings]::ToastGeneric)
    if ($binding) {
      $i = 0
      foreach ($t in $binding.GetTextElements()) { $texts += ("[{0}]{1}" -f $i, $t.Text); $i++ }
    }
  } catch { $texts += "<text okunamadi: $($_.Exception.Message)>" }
  $digits = ''
  $m = [regex]::Matches(($texts -join ' '), '(?<!\d)\d{4,8}(?!\d)')
  if ($m.Count -gt 0) { $digits = ($m | ForEach-Object { $_.Value }) -join ',' }
  Write-Output ("{0} id={1} app='{2}' aumid='{3}' time={4:yyyy-MM-dd HH:mm:ss zzz} candidates=[{5}] text='{6}'" -f `
    $prefix, $n.Id, $app, $aumid, $n.CreationTime.LocalDateTime, $digits, ($texts -join ' | '))
}

Write-Output ("# otp-capture-test {0} | simdi={1:yyyy-MM-dd HH:mm:ss zzz}" -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), [DateTimeOffset]::Now)
$seen = @{}
$current = Get-Toasts
Write-Output ("# mevcut toast sayisi: {0}" -f $current.Count)
foreach ($n in $current) {
  $seen[$n.Id] = $true
  Describe-Toast $n 'CUR'
}

if ($Watch -gt 0) {
  Write-Output "# $Watch sn boyunca yeni bildirimler izleniyor... (simdi telefona SMS gonderin)"
  $deadline = (Get-Date).AddSeconds($Watch)
  while ((Get-Date) -lt $deadline) {
    Start-Sleep -Milliseconds $PollMs
    try {
      $now = Get-Toasts
      foreach ($n in $now) {
        if (-not $seen.ContainsKey($n.Id)) {
          $seen[$n.Id] = $true
          Describe-Toast $n 'NEW'
        }
      }
    } catch {
      Write-Output ("ERR poll: {0}" -f $_.Exception.Message)
    }
  }
  Write-Output "# izleme bitti"
}
