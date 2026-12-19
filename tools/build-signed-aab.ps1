# Builds a signed release .aab of 8-Bit Den (paid edition). On the first run it also creates the
# upload key D:\Keys\eightbitden.jks. Passwords are typed into a small window and passed only to
# keytool / Gradle through process-only environment variables: never written to disk or the log.
$ErrorActionPreference = 'Continue'
$proj = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$log  = Join-Path $proj 'tools\build-signed-aab.log'
"=== $(Get-Date) ===" | Out-File $log -Encoding utf8
function L($s) { "$s" | Out-File $log -Append -Encoding utf8 }
$jks = 'D:\Keys\eightbitden.jks'; $alias = 'eightbitden'
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
$newKey = -not (Test-Path $jks)
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
$f = New-Object Windows.Forms.Form
$f.Text = '8-Bit Den - sign release'; $f.Size = New-Object Drawing.Size(460, 260); $f.StartPosition = 'CenterScreen'; $f.TopMost = $true
$f.Font = New-Object Drawing.Font('Segoe UI', 10)
$l1 = New-Object Windows.Forms.Label; $l1.SetBounds(16, 16, 420, 22)
$p1 = New-Object Windows.Forms.TextBox; $p1.UseSystemPasswordChar = $true; $p1.SetBounds(16, 40, 410, 26)
$l2 = New-Object Windows.Forms.Label; $l2.SetBounds(16, 76, 420, 22)
$p2 = New-Object Windows.Forms.TextBox; $p2.UseSystemPasswordChar = $true; $p2.SetBounds(16, 100, 410, 26)
if ($newKey) {
  $l1.Text = "NEW upload key $jks - choose a password (6+ characters):"
  $l2.Text = 'Type the same password again:'
} else {
  $l1.Text = "Password for $jks :"
  $l2.Text = '(leave this box empty)'; $p2.Enabled = $false
}
$ok = New-Object Windows.Forms.Button; $ok.Text = 'Build'; $ok.SetBounds(246, 160, 85, 32); $ok.DialogResult = 'OK'
$cn = New-Object Windows.Forms.Button; $cn.Text = 'Cancel'; $cn.SetBounds(341, 160, 85, 32); $cn.DialogResult = 'Cancel'
$f.Controls.AddRange(@($l1, $p1, $l2, $p2, $ok, $cn)); $f.AcceptButton = $ok; $f.CancelButton = $cn
if ($f.ShowDialog() -ne 'OK' -or $p1.Text -eq '') { L 'Cancelled.'; exit 1 }
$pw = $p1.Text
if ($newKey) {
  if ($pw.Length -lt 6 -or $pw -ne $p2.Text) {
    L 'Passwords were too short or did not match.'
    [Windows.Forms.MessageBox]::Show('The passwords were shorter than 6 characters or did not match. Run it again.', '8-Bit Den') | Out-Null
    exit 1
  }
  New-Item -ItemType Directory -Force 'D:\Keys' | Out-Null
  [Environment]::SetEnvironmentVariable('EBD_PW', $pw, 'Process')
  L 'Creating upload key...'
  & $keytool -genkeypair -v -keystore $jks -alias $alias -keyalg RSA -keysize 2048 -validity 10000 `
    -storepass:env EBD_PW -keypass:env EBD_PW `
    -dname 'CN=Quill and Cell LLC, O=Quill and Cell LLC, L=Fishers, ST=Indiana, C=US' 2>&1 | ForEach-Object { L $_ }
  [Environment]::SetEnvironmentVariable('EBD_PW', $null, 'Process')
  if (-not (Test-Path $jks)) {
    L 'FAILED to create the key.'; [Windows.Forms.MessageBox]::Show('Could not create the key. Claude can read tools\build-signed-aab.log', '8-Bit Den') | Out-Null; exit 1
  }
  L "Key created: $jks"
}
Set-Location $proj
L 'Building signed bundle (bundlePaidRelease)...'
$props = @{
  'android.injected.signing.store.file'     = $jks
  'android.injected.signing.store.password' = $pw
  'android.injected.signing.key.alias'      = $alias
  'android.injected.signing.key.password'   = $pw
}
foreach ($k in $props.Keys) { [Environment]::SetEnvironmentVariable("ORG_GRADLE_PROJECT_$k", $props[$k], 'Process') }
$out = Join-Path $proj 'tools\gradle-output.txt'
& cmd.exe /c "gradlew.bat bundlePaidRelease --console=plain > `"$out`" 2>&1"
$code = $LASTEXITCODE
(Get-Content $out) | ForEach-Object { "$_".Replace($pw, '***') } | Set-Content $out
Get-Content $out | Select-Object -Last 40 | ForEach-Object { L $_ }
foreach ($k in $props.Keys) { [Environment]::SetEnvironmentVariable("ORG_GRADLE_PROJECT_$k", $null, 'Process') }
$pw = $null; $p1.Text = ''; $p2.Text = ''
$aab = Join-Path $proj 'app\build\outputs\bundle\paidRelease\app-paid-release.aab'
if ($code -eq 0 -and (Test-Path $aab)) {
  $ver = (Select-String -Path (Join-Path $proj 'app\build.gradle.kts') -Pattern 'versionName = "(.+)"').Matches[0].Groups[1].Value
  $dst = Join-Path $proj "app\release\8BitDen-$ver.aab"
  New-Item -ItemType Directory -Force (Split-Path $dst) | Out-Null
  Copy-Item $aab $dst -Force
  & (Join-Path $env:JAVA_HOME 'bin\jarsigner.exe') -verify $dst 2>&1 | Select-Object -Last 3 | ForEach-Object { L "verify: $_" }
  L "SUCCESS: $dst ($((Get-Item $dst).Length) bytes)"
  $msg = "Signed bundle ready:`n$dst"
  if ($newKey) { $msg += "`n`nBACK UP D:\Keys\eightbitden.jks and its password now (password manager + USB drive)." }
  [Windows.Forms.MessageBox]::Show($msg, '8-Bit Den') | Out-Null
} else {
  L "FAILED (exit $code)"
  [Windows.Forms.MessageBox]::Show('Build failed. Claude can read tools\build-signed-aab.log', '8-Bit Den') | Out-Null
}
