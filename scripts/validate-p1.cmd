@echo off
setlocal
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0validate-p1.ps1" %*
exit /b %ERRORLEVEL%
