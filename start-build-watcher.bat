@echo off
rem Starts the remote build watcher (tools\watch.ps1). Close this window to stop it.
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File tools\watch.ps1
