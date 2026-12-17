@echo off
setlocal EnableExtensions

set "SCRIPT_DIR=%~dp0"
if "%SCRIPT_DIR:~-1%"=="\" set "SCRIPT_DIR=%SCRIPT_DIR:~0,-1%"
set "BASE_DIR=%SCRIPT_DIR%"
if not exist "%BASE_DIR%\frontend\index.html" (
    if exist "%SCRIPT_DIR%\..\frontend\index.html" (
        for %%I in ("%SCRIPT_DIR%\..") do set "BASE_DIR=%%~fI"
    )
)

set "ENV_FILE=%BASE_DIR%\run\portable.env"
if not exist "%ENV_FILE%" (
    if exist "%TEMP%\EstoqueFacilPortatil\run\portable.env" (
        set "ENV_FILE=%TEMP%\EstoqueFacilPortatil\run\portable.env"
    )
)

if exist "%ENV_FILE%" (
    for /f "usebackq tokens=1,* delims==" %%A in ("%ENV_FILE%") do (
        if not "%%A"=="" set "%%A=%%B"
    )
)

echo [PORTATIL] Encerrando Load Balancer e Backends...
taskkill /FI "WINDOWTITLE eq EstoqueFacil-PortableLB*" /T /F >nul 2>&1
taskkill /FI "WINDOWTITLE eq EstoqueFacil-Backend-1*" /T /F >nul 2>&1
taskkill /FI "WINDOWTITLE eq EstoqueFacil-Backend-2*" /T /F >nul 2>&1

if not "%PG_BIN%"=="" if not "%PGDATA%"=="" if exist "%PGDATA%\PG_VERSION" (
    echo [PORTATIL] Parando PostgreSQL portatil em "%PGDATA%"...
    "%PG_BIN%\pg_ctl.exe" -D "%PGDATA%" -m fast stop >nul 2>&1
)

echo Ambiente portatil encerrado com seguranca.
endlocal
