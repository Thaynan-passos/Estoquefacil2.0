@echo off
setlocal EnableExtensions EnableDelayedExpansion

REM ============================================================================
REM EstoqueFacil 2.0 - Inicializador 100% Portatil (Windows)
REM Zero Docker, Zero Admin, Zero PowerShell, Zero dependencias instaladas.
REM Sobe: PostgreSQL portatil (:5433) + 2 Backends (:8081/:8082) + Load Balancer (:8080)
REM ============================================================================

set "SCRIPT_DIR=%~dp0"
if "%SCRIPT_DIR:~-1%"=="\" set "SCRIPT_DIR=%SCRIPT_DIR:~0,-1%"
set "BASE_DIR=%SCRIPT_DIR%"
if not exist "%BASE_DIR%\frontend\index.html" (
    if exist "%SCRIPT_DIR%\..\frontend\index.html" (
        for %%I in ("%SCRIPT_DIR%\..") do set "BASE_DIR=%%~fI"
    )
)

set "LB_PORT=8080"
set "DB_PORT=5433"
set "DB_NAME=estoquefacil"
set "DB_USER=estoquefacil"
set "DB_PASS=estoquefacil123"
if not "%PORTABLE_LB_PORT%"=="" set "LB_PORT=%PORTABLE_LB_PORT%"
if not "%PORTABLE_DB_PORT%"=="" set "DB_PORT=%PORTABLE_DB_PORT%"

REM 1. Verificar permissao de escrita; usar %TEMP% como fallback se pasta estiver bloqueada
set "STATE_BASE=%BASE_DIR%"
mkdir "%STATE_BASE%\logs" >nul 2>&1
type nul > "%STATE_BASE%\logs\.wtest" 2>nul
if errorlevel 1 (
    set "STATE_BASE=%TEMP%\EstoqueFacilPortatil"
    echo [AVISO] Pasta %BASE_DIR% somente leitura. Usando dados em !STATE_BASE!
) else (
    del /q "%STATE_BASE%\logs\.wtest" >nul 2>&1
)

set "DATA_DIR=%STATE_BASE%\data"
set "PGDATA=%DATA_DIR%\pgdata"
set "LOG_DIR=%STATE_BASE%\logs"
set "RUN_DIR=%STATE_BASE%\run"
if not exist "%DATA_DIR%" mkdir "%DATA_DIR%"
if not exist "%LOG_DIR%" mkdir "%LOG_DIR%"
if not exist "%RUN_DIR%" mkdir "%RUN_DIR%"

REM 2. Localizar Java portatil (runtime\jre21) ou PATH
set "JAVA_BIN="
if exist "%BASE_DIR%\runtime\jre21\bin\java.exe" (
    set "JAVA_BIN=%BASE_DIR%\runtime\jre21\bin\java.exe"
) else (
    for %%J in (java.exe) do set "JAVA_BIN=%%~$PATH:J"
)
if "%JAVA_BIN%"=="" (
    echo [ERRO] Java 21+ nao encontrado em "%BASE_DIR%\runtime\jre21\bin\java.exe" nem no PATH.
    exit /b 1
)

REM 3. Localizar PostgreSQL portatil (runtime\pgsql) ou instalacao local
set "PG_BIN="
if exist "%BASE_DIR%\runtime\pgsql\bin\pg_ctl.exe" (
    set "PG_BIN=%BASE_DIR%\runtime\pgsql\bin"
) else (
    for %%P in (pg_ctl.exe) do (
        if not "%%~$PATH:P"=="" set "PG_BIN=%%~dpP"
    )
    if "!PG_BIN!"=="" (
        for /d %%D in ("C:\Program Files\PostgreSQL\*") do (
            if exist "%%D\bin\pg_ctl.exe" set "PG_BIN=%%D\bin"
        )
    )
)
if "%PG_BIN%"=="" (
    echo [ERRO] PostgreSQL nao encontrado em "%BASE_DIR%\runtime\pgsql\bin".
    exit /b 1
)
if "%PG_BIN:~-1%"=="\" set "PG_BIN=%PG_BIN:~0,-1%"
set "PATH=%PG_BIN%;%BASE_DIR%\runtime\pgsql\lib;%PATH%"

REM 4. Localizar aplicacao (JAR executavel ou classes+libs offline)
set "APP_MODE="
set "APP_JAR="
for %%F in ("%BASE_DIR%\EstoqueFacil-*.jar") do (
    echo %%~nxF | findstr /i ".original" >nul || set "APP_JAR=%%~fF"
)
if "%APP_JAR%"=="" (
    for %%F in ("%BASE_DIR%\target\EstoqueFacil-*.jar") do (
        echo %%~nxF | findstr /i ".original" >nul || set "APP_JAR=%%~fF"
    )
)

set "APP_CP="
if not "%APP_JAR%"=="" (
    set "APP_MODE=jar"
) else if exist "%BASE_DIR%\app\classes" if exist "%BASE_DIR%\app\lib" (
    set "APP_MODE=cp"
    set "APP_CP=%BASE_DIR%\app\classes;%BASE_DIR%\app\lib\*"
) else (
    echo [ERRO] Nao foi encontrado EstoqueFacil-*.jar nem app\classes + app\lib\.
    exit /b 1
)

echo [INFO] Java      : %JAVA_BIN%
echo [INFO] PostgreSQL: %PG_BIN%
echo [INFO] Modo App  : %APP_MODE%
echo [INFO] Dados PG  : %PGDATA%

REM 5. Inicializar e subir PostgreSQL portatil
if not exist "%PGDATA%\PG_VERSION" (
    echo [PG] Inicializando banco portatil em %PGDATA%...
    set "PWFILE=%RUN_DIR%\.pgpass_init"
    > "!PWFILE!" echo %DB_PASS%
    "%PG_BIN%\initdb.exe" -D "%PGDATA%" -U postgres --auth=scram-sha-256 --pwfile="!PWFILE!" --encoding=UTF8 --locale=C > "%LOG_DIR%\pg_init.log" 2>&1
    set "RC=!ERRORLEVEL!"
    del /q "!PWFILE!" >nul 2>&1
    if not "!RC!"=="0" (
        echo [ERRO] initdb falhou. Veja "%LOG_DIR%\pg_init.log".
        exit /b 1
    )
    >> "%PGDATA%\postgresql.conf" echo listen_addresses = '127.0.0.1'
    >> "%PGDATA%\postgresql.conf" echo port = %DB_PORT%
    >> "%PGDATA%\postgresql.conf" echo shared_buffers = 32MB
    >> "%PGDATA%\postgresql.conf" echo max_connections = 50
)

"%PG_BIN%\pg_isready.exe" -h 127.0.0.1 -p %DB_PORT% -U postgres >nul 2>&1
if errorlevel 1 (
    echo [PG] Subindo PostgreSQL portatil na porta %DB_PORT%...
    "%PG_BIN%\pg_ctl.exe" -D "%PGDATA%" -l "%LOG_DIR%\postgres.log" -w -o "-p %DB_PORT% -h 127.0.0.1" start
    if errorlevel 1 (
        echo [ERRO] Falha ao iniciar PostgreSQL. Veja "%LOG_DIR%\postgres.log".
        exit /b 1
    )
)

set "PGPASSWORD=%DB_PASS%"
"%PG_BIN%\psql.exe" -h 127.0.0.1 -p %DB_PORT% -U postgres -d postgres -c "DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '%DB_USER%') THEN CREATE ROLE %DB_USER% WITH LOGIN PASSWORD '%DB_PASS%'; END IF; END $$;" >nul 2>&1
set "DB_EXISTS="
"%PG_BIN%\psql.exe" -h 127.0.0.1 -p %DB_PORT% -U postgres -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='%DB_NAME%'" > "%RUN_DIR%\.db_exists" 2>nul
if exist "%RUN_DIR%\.db_exists" (
    set /p DB_EXISTS=<"%RUN_DIR%\.db_exists"
    del /q "%RUN_DIR%\.db_exists" >nul 2>&1
)
if not "%DB_EXISTS%"=="1" (
    echo [PG] Criando banco %DB_NAME%...
    "%PG_BIN%\createdb.exe" -h 127.0.0.1 -p %DB_PORT% -U postgres -O %DB_USER% %DB_NAME%
    if errorlevel 1 (
        echo [ERRO] Falha ao criar banco %DB_NAME%.
        exit /b 1
    )
)
set "PGPASSWORD="

REM Gravar estado para parar-portatil.bat e criar-gerente-portatil.bat
(
    echo STATE_BASE=%STATE_BASE%
    echo PG_BIN=%PG_BIN%
    echo PGDATA=%PGDATA%
    echo DB_PORT=%DB_PORT%
    echo DB_NAME=%DB_NAME%
    echo DB_USER=%DB_USER%
    echo DB_PASS=%DB_PASS%
    echo LB_PORT=%LB_PORT%
    echo JAVA_BIN=%JAVA_BIN%
    echo APP_MODE=%APP_MODE%
    echo APP_JAR=%APP_JAR%
    echo APP_CP=%APP_CP%
) > "%RUN_DIR%\portable.env"

if "%APP_MODE%"=="jar" (
    set "APP_EXEC=-jar "%APP_JAR%""
) else (
    set "APP_EXEC=-cp "%APP_CP%" com.EstoqueFacil.EstoqueFacil.EstoqueFacilApplication"
)

set "COMMON_PROPS=--spring.docker.compose.enabled=false --DB_HOST=127.0.0.1 --DB_PORT=%DB_PORT% --DB_NAME=%DB_NAME% --DB_USER=%DB_USER% --DB_PASSWORD=%DB_PASS% --DB_SSL_MODE=disable --CLUSTER_ENABLED=false --CLUSTER_QUORUM_ENABLED=false --JWT_SECRET=estoquefacil-portable-jwt-secret-change-me --CORS_ALLOWED_ORIGINS=* --BACKUP_DIR=%STATE_BASE%\backups"

echo [APP] Iniciando Backend 1 (127.0.0.1:8081)...
start "EstoqueFacil-Backend-1" /min cmd /c ""%JAVA_BIN%" -Xms128m -Xmx384m -XX:+UseSerialGC %APP_EXEC% --server.port=8081 --CLUSTER_NODE_NAME=NODE-01 --CLUSTER_SELF_URL=http://127.0.0.1:8081 %COMMON_PROPS% > "%LOG_DIR%\backend-1.log" 2>&1"

"%JAVA_BIN%" %APP_EXEC% --portable-wait=http://127.0.0.1:8081/actuator/health --timeout=90
if errorlevel 1 (
    echo [ERRO] Timeout aguardando Backend 1. Veja "%LOG_DIR%\backend-1.log".
    exit /b 1
)

echo [APP] Iniciando Backend 2 (127.0.0.1:8082)...
start "EstoqueFacil-Backend-2" /min cmd /c ""%JAVA_BIN%" -Xms128m -Xmx384m -XX:+UseSerialGC %APP_EXEC% --server.port=8082 --CLUSTER_NODE_NAME=NODE-02 --CLUSTER_SELF_URL=http://127.0.0.1:8082 %COMMON_PROPS% > "%LOG_DIR%\backend-2.log" 2>&1"

"%JAVA_BIN%" %APP_EXEC% --portable-wait=http://127.0.0.1:8082/actuator/health --timeout=90
if errorlevel 1 (
    echo [ERRO] Timeout aguardando Backend 2. Veja "%LOG_DIR%\backend-2.log".
    exit /b 1
)

echo [LB] Iniciando Load Balancer + Frontend na porta %LB_PORT%...
start "EstoqueFacil-PortableLB" /min cmd /c ""%JAVA_BIN%" -Xms32m -Xmx96m -XX:+UseSerialGC %APP_EXEC% --portable-lb --bind=0.0.0.0 --port=%LB_PORT% --frontend="%BASE_DIR%\frontend" --backends=http://127.0.0.1:8081,http://127.0.0.1:8082 > "%LOG_DIR%\portable-lb.log" 2>&1"

"%JAVA_BIN%" %APP_EXEC% --portable-wait=http://127.0.0.1:%LB_PORT%/lb-health --timeout=30
if errorlevel 1 (
    echo [ERRO] Timeout aguardando Load Balancer. Veja "%LOG_DIR%\portable-lb.log".
    exit /b 1
)

echo.
echo ============================================================
echo   ESTOQUEFACIL 2.0 PORTATIL INICIADO (ZERO DEPENDENCIAS)
echo ============================================================
echo   Acesse no navegador : http://127.0.0.1:%LB_PORT%
echo   Saude LB            : http://127.0.0.1:%LB_PORT%/lb-health
echo   Backends internos   : 127.0.0.1:8081 e 127.0.0.1:8082
echo   PostgreSQL portatil : 127.0.0.1:%DB_PORT%
echo   Criar Gerente       : "%SCRIPT_DIR%\criar-gerente-portatil.bat"
echo   Parar Tudo          : "%SCRIPT_DIR%\parar-portatil.bat"
echo ============================================================
endlocal
