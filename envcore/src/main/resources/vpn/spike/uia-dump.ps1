# uia-dump.ps1 - Faz 0 kesif betigi.
# Bir surecin (veya tum sureclerin) ust pencerelerinin UI Automation agacini doker.
#
# Kullanim:
#   powershell -NoProfile -ExecutionPolicy Bypass -File uia-dump.ps1 -ProcessName PanGPA
#   powershell -NoProfile -ExecutionPolicy Bypass -File uia-dump.ps1 -ProcessName FortiClient -Depth 20 -OutFile forti.txt
#   powershell -NoProfile -ExecutionPolicy Bypass -File uia-dump.ps1 -All -TitleLike "Token"
#
# Cikti satir bicimi:
#   <girinti><ControlType> name='...' id='...' class='...' rect=[x,y,w,h] patterns=[...] enabled=.. offscreen=.. value='...'
#
# Not: Dosya ASCII tutulmustur; Turkce etiketler regex ile yakalanir.

[CmdletBinding()]
param(
  [string]$ProcessName = "",
  [switch]$All,
  [string]$TitleLike = "",
  [int]$Depth = 15,
  [int]$MaxNodes = 6000,
  [string]$OutFile = ""
)

$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes

$script:lines = New-Object System.Collections.Generic.List[string]
$script:nodeCount = 0

function Out-Line([string]$text) {
  $script:lines.Add($text)
  Write-Output $text
}

function Get-PatternNames($el) {
  try {
    $names = @()
    foreach ($p in $el.GetSupportedPatterns()) {
      $names += ($p.ProgrammaticName -replace 'PatternIdentifiers\.Pattern$', '')
    }
    return ($names -join ',')
  } catch { return '?' }
}

function Get-ValueText($el) {
  try {
    $vp = $el.GetCurrentPattern([System.Windows.Automation.ValuePattern]::Pattern)
    if ($vp) {
      $v = [string]$vp.Current.Value
      if ($el.Current.IsPassword) { return '<password>' }
      if ($v.Length -gt 60) { $v = $v.Substring(0, 60) + '...' }
      return $v
    }
  } catch {}
  return $null
}

function Dump-Element($el, [int]$level) {
  if ($null -eq $el) { return }
  if ($script:nodeCount -ge $MaxNodes) { return }
  $script:nodeCount++
  $c = $el.Current
  $rect = $c.BoundingRectangle
  $rectText = if ($rect.IsEmpty) { 'empty' } else { "[{0},{1},{2},{3}]" -f [int]$rect.X, [int]$rect.Y, [int]$rect.Width, [int]$rect.Height }
  $ctype = $c.ControlType.ProgrammaticName -replace '^ControlType\.', ''
  $value = Get-ValueText $el
  $valueText = if ($null -ne $value) { " value='$value'" } else { '' }
  $indent = '  ' * $level
  Out-Line ("{0}{1} name='{2}' id='{3}' class='{4}' rect={5} patterns=[{6}] enabled={7} offscreen={8}{9}" -f `
    $indent, $ctype, $c.Name, $c.AutomationId, $c.ClassName, $rectText, (Get-PatternNames $el), $c.IsEnabled, $c.IsOffscreen, $valueText)

  if ($level -ge $Depth) { return }
  $walker = [System.Windows.Automation.TreeWalker]::RawViewWalker
  try {
    $child = $walker.GetFirstChild($el)
    while ($null -ne $child) {
      Dump-Element $child ($level + 1)
      $child = $walker.GetNextSibling($child)
    }
  } catch {
    Out-Line ("{0}  !! cocuklar okunamadi: {1}" -f $indent, $_.Exception.Message)
  }
}

# --- Hedef surecler ---
$pidMap = @{}
if (-not $All) {
  if ([string]::IsNullOrWhiteSpace($ProcessName)) {
    Write-Error "-ProcessName verin ya da -All kullanin."
    exit 2
  }
  Get-Process | Where-Object { $_.Name -like "*$ProcessName*" } | ForEach-Object { $pidMap[$_.Id] = $_.Name }
  if ($pidMap.Count -eq 0) {
    Out-Line "Sureç bulunamadi: $ProcessName (calisiyor mu? pencere acik mi?)"
    exit 1
  }
} else {
  Get-Process | ForEach-Object { $pidMap[$_.Id] = $_.Name }
}

Out-Line ("# uia-dump {0} | process={1} | all={2} | titleLike='{3}' | depth={4}" -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), $ProcessName, $All, $TitleLike, $Depth)
Out-Line ("# OS: {0}" -f [Environment]::OSVersion.VersionString)

$root = [System.Windows.Automation.AutomationElement]::RootElement
$windows = $root.FindAll([System.Windows.Automation.TreeScope]::Children, [System.Windows.Automation.Condition]::TrueCondition)
$dumped = 0
foreach ($w in $windows) {
  $wpid = $w.Current.ProcessId
  if (-not $pidMap.ContainsKey($wpid)) { continue }
  $title = [string]$w.Current.Name
  if ($TitleLike -and ($title -notlike "*$TitleLike*")) { continue }
  Out-Line ""
  Out-Line ("==== WINDOW proc={0} pid={1} title='{2}' class='{3}' fw={4} hwnd={5}" -f $pidMap[$wpid], $wpid, $title, $w.Current.ClassName, $w.Current.FrameworkId, $w.Current.NativeWindowHandle)
  Dump-Element $w 0
  $dumped++
}

if ($dumped -eq 0) {
  Out-Line ""
  Out-Line "Hic ust pencere bulunamadi. Istemcinin penceresi ACIK ve gorunur olmali (tepsiden acin), sonra tekrar calistirin."
}
Out-Line ""
Out-Line ("# toplam dugum: {0}" -f $script:nodeCount)

if ($OutFile) {
  [System.IO.File]::WriteAllLines($OutFile, $script:lines, (New-Object System.Text.UTF8Encoding $true))
  Write-Output "# yazildi: $OutFile"
}
