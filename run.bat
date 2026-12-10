@echo off
cd /d "%~dp0"
echo RUNNING > run.status
call tools\job.bat > run.log 2>&1
echo DONE %ERRORLEVEL% > run.status
