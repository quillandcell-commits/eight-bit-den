# Build watcher (dev convenience, not part of the app): runs run.bat whenever the file
# "build.request" appears in the project folder, so builds can be started remotely.
# Start once:  powershell -ExecutionPolicy Bypass -File tools\watch.ps1   (Ctrl+C or close to stop)
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
Write-Host "Watching $root for build.request ..."
while ($true) {
    if (Test-Path "$root\build.request") {
        Remove-Item "$root\build.request" -Force
        Write-Host "$(Get-Date -Format T) build started"
        & cmd /c "`"$root\run.bat`""
        Write-Host "$(Get-Date -Format T) build finished: $(Get-Content "$root\run.status")"
    }
    Start-Sleep -Seconds 3
}
