# 8-Bit Den screenshot runner: reads steps.txt, logs to store-assets\screenshots\raw\log.txt
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$proj = (Resolve-Path (Join-Path $here '..\..')).Path
$raw = Join-Path $proj 'store-assets\screenshots\raw'
New-Item -ItemType Directory -Force $raw | Out-Null
New-Item -ItemType Directory -Force (Join-Path $here 'backup') | Out-Null
$log = Join-Path $raw 'log.txt'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
"=== run $(Get-Date) ===" | Out-File $log -Encoding utf8
function L($s) { "$s" | Out-File $log -Append -Encoding utf8 }
function A { & $adb @args 2>&1 | ForEach-Object { L $_ } }
A devices
A shell mkdir -p /sdcard/edshoot
# Watcher: each time go.txt appears, run steps.txt once (go.txt is deleted first). Close the window to stop.
Write-Host "8-Bit Den shoot runner: waiting for go.txt ... (close this window to stop)"
while ($true) {
 if (-not (Test-Path (Join-Path $here 'go.txt'))) { Start-Sleep -Milliseconds 700; continue }
 Remove-Item (Join-Path $here 'go.txt') -Force
 "=== run $(Get-Date) ===" | Out-File $log -Encoding utf8
 $abort = $false
foreach ($line in Get-Content (Join-Path $here 'steps.txt')) {
  $t = $line.Trim()
  if ($t -eq '' -or $t.StartsWith('#')) { continue }
  $sp = $t.IndexOf(' ')
  if ($sp -lt 0) { $cmd = $t; $rest = '' } else { $cmd = $t.Substring(0, $sp); $rest = $t.Substring($sp + 1) }
  L "> $t"
  switch ($cmd) {
    'sh'   { A shell $rest }
    'wait' { Start-Sleep -Milliseconds ([int]([double]$rest * 1000)) }
    'shot' { A shell screencap -p "/sdcard/edshoot/$rest.png"; A pull "/sdcard/edshoot/$rest.png" (Join-Path $raw "$rest.png") }
    'dump' { A shell uiautomator dump "/sdcard/edshoot/$rest.xml"; A pull "/sdcard/edshoot/$rest.xml" (Join-Path $raw "$rest.xml") }
    'pull' { $p = $rest.Split('|'); A pull $p[0].Trim() (Join-Path $proj $p[1].Trim()) }
    'push' { $p = $rest.Split('|'); A push (Join-Path $proj $p[0].Trim()) $p[1].Trim() }
    'tapt' {
      A shell uiautomator dump /sdcard/edshoot/_t.xml
      $tx = Join-Path $raw '_t.xml'
      A pull /sdcard/edshoot/_t.xml $tx
      [xml]$doc = Get-Content $tx -Encoding UTF8
      $n = $doc.SelectNodes('//node') | Where-Object { $_.text -eq $rest } | Select-Object -First 1
      if ($n -eq $null) { $n = $doc.SelectNodes('//node') | Where-Object { $_.text -like "*$rest*" } | Select-Object -First 1 }
      if ($n -eq $null) { $n = $doc.SelectNodes('//node') | Where-Object { $_.'content-desc' -like "*$rest*" } | Select-Object -First 1 }
      if ($n -eq $null) { L "ABORT: text not found: $rest"; $abort = $true }
      else {
        $m = [regex]::Match($n.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
        $x = [int](([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2); $y = [int](([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2)
        L "tap '$rest' at $x $y"; A shell input tap $x $y
      }
    }
    'win'    { cmd /c $rest 2>&1 | ForEach-Object { L $_ } }
    'launch' { Start-Process -FilePath (Join-Path $proj $rest.Trim()) -WindowStyle Minimized; L 'launched' }
    'start'  { Start-Process -FilePath 'cmd.exe' -ArgumentList "/c $rest" -WindowStyle Minimized; L 'started' }
    'serial' { $env:ANDROID_SERIAL = $rest; L "serial = $rest" }
    'need' {
      $p = $rest.Split('|'); $f = Join-Path $proj $p[0].Trim(); $min = [long]$p[1]
      if ((Test-Path $f) -and ((Get-Item $f).Length -ge $min)) { L "ok: $((Get-Item $f).Length) bytes" }
      else { L "ABORT: $f missing or smaller than $min bytes"; $abort = $true }
    }
  }
  if ($abort) { break }
}
 L "=== done $(Get-Date) ==="
}
