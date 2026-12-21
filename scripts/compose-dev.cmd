@echo off
setlocal
findstr /r /x /c:"LTFT_SUPPLIER_CUTOVER_ACTIVE=true" "%~dp0..\.env" >nul 2>&1
if not errorlevel 1 goto supplier_cutover
findstr /r /b /c:"LTFT_SUPPLIER_CUTOVER_ACTIVE=" "%~dp0..\.env" >nul 2>&1
if not errorlevel 1 (
  echo Estado de corte de fornecedores invalido; arranque bloqueado. 1>&2
  exit /b 2
)
set "LTFT_STARTING=0"
for %%a in (%*) do (
  if /i "%%~a"=="up" set "LTFT_STARTING=1"
  if /i "%%~a"=="start" set "LTFT_STARTING=1"
  if /i "%%~a"=="run" set "LTFT_STARTING=1"
  if /i "%%~a"=="restart" set "LTFT_STARTING=1"
)
if "%LTFT_STARTING%"=="1" (
  docker volume inspect gls-management-platform_supplier-postgres-data >nul 2>&1
  if not errorlevel 1 (
    echo Existe uma base de fornecedores; o arranque legado foi bloqueado. Verifique a configuracao de corte. 1>&2
    exit /b 2
  )
)
docker compose -f "%~dp0..\compose.yaml" -f "%~dp0..\compose.dev.yaml" %*
exit /b %errorlevel%
:supplier_cutover
docker compose -f "%~dp0..\compose.yaml" -f "%~dp0..\compose.dev.yaml" -f "%~dp0..\compose.supplier.dev.yaml" -f "%~dp0..\compose.supplier-empty-cutover.dev.yaml" --profile supplier-preparation %*
exit /b %errorlevel%

