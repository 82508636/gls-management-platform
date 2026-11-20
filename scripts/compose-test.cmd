@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0compose-test.ps1" %*
exit /b %ERRORLEVEL%

