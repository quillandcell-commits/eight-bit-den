@echo off
rem 8-Bit Den build job: unit tests (both store flavors), debug + release APKs, release bundle.
set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
set "PATH=%JAVA_HOME%\bin;%LOCALAPPDATA%\Android\Sdk\platform-tools;%PATH%"
if exist tools\job-args.txt (set /p ARGS=<tools\job-args.txt) else (set "ARGS=:app:testFreemiumDebugUnitTest :app:testPaidDebugUnitTest :app:assembleFreemiumDebug :app:assemblePaidDebug :app:assembleFreemiumRelease :app:assemblePaidRelease :app:bundlePaidRelease")
echo ARGS=%ARGS%
call gradlew.bat %ARGS% --console=plain --continue
