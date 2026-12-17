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

if not exist "%ENV_FILE%" (
    echo [ERRO] Ambiente portatil nao iniciado. Execute iniciar-portatil.bat primeiro.
    exit /b 1
)

for /f "usebackq tokens=1,* delims==" %%A in ("%ENV_FILE%") do (
    if not "%%A"=="" set "%%A=%%B"
)

echo.
echo =====================================================
echo    EstoqueFacil - Criacao do Gerente (Modo Portatil)
echo =====================================================
echo.

set /p "MANAGER_NAME=Nome completo do gerente: "
set /p "MANAGER_CPF=CPF (somente numeros ou 000.000.000-00): "
set /p "MANAGER_EMAIL=E-mail corporativo: "
echo Regras da senha: 8 a 14 caracteres, com maiuscula, minuscula, numero e simbolo (#?!@$%%^&*-).
set /p "MANAGER_PASSWORD=Senha do gerente: "
set /p "MANAGER_PHONE=Telefone / Celular (11 digitos com DDD): "
set /p "MANAGER_PHONE_TYPE=Tipo de telefone [Enter para CELULAR]: "
if "%MANAGER_PHONE_TYPE%"=="" set "MANAGER_PHONE_TYPE=CELULAR"

echo.
echo --- Endereco do Gerente ---
set /p "MANAGER_CEP=CEP (8 digitos ou 00000-000): "
set /p "MANAGER_STREET=Rua: "
set /p "MANAGER_NUMBER=Numero (opcional): "
set /p "MANAGER_NEIGHBORHOOD=Bairro: "
set /p "MANAGER_CITY=Cidade: "
set /p "MANAGER_STATE=Estado (UF, ex.: PE): "
set "MANAGER_ALLOW_MULTIPLE=false"

if "%APP_MODE%"=="jar" (
    set "APP_EXEC=-jar "%APP_JAR%""
) else (
    set "APP_EXEC=-cp "%APP_CP%" com.EstoqueFacil.EstoqueFacil.EstoqueFacilApplication"
)

"%JAVA_BIN%" -Xms64m -Xmx192m %APP_EXEC% ^
  --spring.main.web-application-type=none ^
  --spring.docker.compose.enabled=false ^
  --cluster.enabled=false ^
  --app.cli.create-manager=true ^
  --DB_HOST=127.0.0.1 ^
  --DB_PORT=%DB_PORT% ^
  --DB_NAME=%DB_NAME% ^
  --DB_USER=%DB_USER% ^
  --DB_PASSWORD=%DB_PASS% ^
  --DB_SSL_MODE=disable

if errorlevel 1 (
    echo [ERRO] Nao foi possivel criar o gerente. Verifique os dados informados.
    exit /b 1
)

echo.
echo Pronto! Acesse http://127.0.0.1:%LB_PORT% e faca login com o CPF e a senha cadastrados.
endlocal
