<#
.SYNOPSIS
    Inicia localmente um cluster completo de 3 nós do EstoqueFácil + Frontend independente, sem Docker.
.DESCRIPTION
    Sobe 3 instâncias PostgreSQL isoladas (portas 5433, 5434, 5435), 3 backends Spring Boot com
    consenso Raft + quórum 2/3 (portas 8081, 8082, 8083) e o frontend SPA na porta 3000.
#>
[CmdletBinding()]
param(
    [int]$FrontendPort = 3000,
    [string]$ManagerCpf = "44552366190",
    [string]$ManagerPassword = "Teste@123"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$Root = $PSScriptRoot
$StateDir = Join-Path $Root ".local-cluster"
$LogDir = Join-Path $StateDir "logs"
New-Item -ItemType Directory -Path $StateDir, $LogDir -Force | Out-Null

function New-SecretHex {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $rng.GetBytes($bytes)
    } finally {
        $rng.Dispose()
    }
    return [BitConverter]::ToString($bytes).Replace("-", "").ToLowerInvariant()
}

$ClusterSyncSecret = if ($env:CLUSTER_SYNC_SECRET) { $env:CLUSTER_SYNC_SECRET } else { New-SecretHex }
$JwtSecret = if ($env:JWT_SECRET) { $env:JWT_SECRET } else { New-SecretHex }

# 1. Localizar binários do PostgreSQL
$PgBin = $null
$pgCtlCmd = Get-Command pg_ctl.exe -ErrorAction SilentlyContinue
if ($pgCtlCmd) {
    $PgBin = Split-Path -Parent $pgCtlCmd.Source
} else {
    $pgDirs = Get-ChildItem "C:\Program Files\PostgreSQL\*\bin" -Directory -ErrorAction SilentlyContinue |
        Sort-Object { $_.Parent.Name } -Descending
    if ($pgDirs) {
        $PgBin = $pgDirs[0].FullName
    }
}
if (-not $PgBin -or -not (Test-Path (Join-Path $PgBin "pg_ctl.exe"))) {
    throw "PostgreSQL não encontrado em PATH nem em C:\Program Files\PostgreSQL\*\bin."
}
Write-Host "[OK] PostgreSQL detectado em: $PgBin" -ForegroundColor Cyan

# 2. Garantir compilação e classpath
$ClassesDir = Join-Path $Root "target\classes"
$CpFile = Join-Path $Root "target\cp.txt"
if (-not (Test-Path $ClassesDir) -or -not (Test-Path $CpFile)) {
    Write-Host "[BUILD] Compilando projeto e gerando classpath..." -ForegroundColor Cyan
    Push-Location $Root
    try {
        & .\mvnw.cmd -o test-compile dependency:build-classpath "-Dmdep.outputFile=target/cp.txt"
        if ($LASTEXITCODE -ne 0) {
            & .\mvnw.cmd test-compile dependency:build-classpath "-Dmdep.outputFile=target/cp.txt"
        }
        if ($LASTEXITCODE -ne 0) { throw "Falha ao compilar o projeto com Maven." }
    } finally {
        Pop-Location
    }
}

$Cp = (Get-Content $CpFile -Raw).Trim()
$FullCp = "$ClassesDir;$Cp"
$CpArgFile = Join-Path $StateDir "cp.argfile"
[System.IO.File]::WriteAllText($CpArgFile, "-cp `"$($FullCp.Replace('\','\\'))`"`n", [System.Text.Encoding]::ASCII)

function Start-LocalPg([int]$idx, [int]$port) {
    $dir = Join-Path $StateDir "pg$idx"
    $log = Join-Path $LogDir "pg$idx.log"
    if (-not (Test-Path $dir)) {
        Write-Host "[PG-$idx] Inicializando banco em $dir..." -ForegroundColor Yellow
        & "$PgBin\initdb.exe" -D $dir -U postgres --auth=trust --encoding=UTF8 --locale=C > (Join-Path $LogDir "pg${idx}_init.log") 2>&1
        if ($LASTEXITCODE -ne 0) { throw "initdb falhou para pg$idx." }
        Add-Content -Path (Join-Path $dir "postgresql.conf") -Value "listen_addresses = '127.0.0.1'`nport = $port`nshared_buffers = 32MB`nmax_connections = 40"
    }

    & "$PgBin\pg_isready.exe" -h 127.0.0.1 -p $port -U postgres >$null 2>&1
    if ($LASTEXITCODE -ne 0) {
        Write-Host "[PG-$idx] Iniciando PostgreSQL na porta $port..." -ForegroundColor Yellow
        & "$PgBin\pg_ctl.exe" -D $dir -l $log -W -o "-p $port -h 127.0.0.1" start
        if ($LASTEXITCODE -ne 0) { throw "pg_ctl start falhou para pg$idx." }
        for ($w = 0; $w -lt 30; $w++) {
            & "$PgBin\pg_isready.exe" -h 127.0.0.1 -p $port -U postgres >$null 2>&1
            if ($LASTEXITCODE -eq 0) { break }
            Start-Sleep -Milliseconds 300
        }
    } else {
        Write-Host "[PG-$idx] Já está em execução na porta $port." -ForegroundColor DarkGray
    }

    $exists = & "$PgBin\psql.exe" -h 127.0.0.1 -p $port -U postgres -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='estoquefacil'"
    if ($null -eq $exists -or "$exists".Trim() -ne "1") {
        & "$PgBin\createdb.exe" -h 127.0.0.1 -p $port -U postgres estoquefacil
        if ($LASTEXITCODE -ne 0) { throw "createdb falhou para pg$idx." }
    }
}

function Start-LocalJavaNode([int]$nodeId, [int]$httpPort, [int]$dbPort, [string]$peers) {
    $outLog = Join-Path $LogDir "node0${nodeId}_out.log"
    $errLog = Join-Path $LogDir "node0${nodeId}_err.log"
    $seed = if ($nodeId -eq 1) { "true" } else { "false" }

    $argsList = @(
        "-Xms128m", "-Xmx384m",
        "-Dserver.port=$httpPort",
        "-DDB_HOST=127.0.0.1",
        "-DDB_PORT=$dbPort",
        "-DDB_NAME=estoquefacil",
        "-DDB_USER=postgres",
        "-DDB_PASSWORD=postgres",
        "-DDB_SSL_MODE=disable",
        "-DSPRING_DOCKER_COMPOSE_ENABLED=false",
        "-DCLUSTER_ENABLED=true",
        "-DCLUSTER_NODE_ID=$nodeId",
        "-DCLUSTER_NODE_NAME=NODE-0$nodeId",
        "-DCLUSTER_SELF_URL=http://127.0.0.1:$httpPort",
        "-DCLUSTER_TOTAL_NODES=3",
        "-DCLUSTER_PEERS=$peers",
        "-DCLUSTER_SYNC_SECRET=$ClusterSyncSecret",
        "-DJWT_SECRET=$JwtSecret",
        "-DCLUSTER_QUORUM_ENABLED=true",
        "-DCLUSTER_SEED_ENABLED=$seed",
        "-DCLUSTER_HEARTBEAT_INTERVAL_MS=1000",
        "-DCLUSTER_ELECTION_TIMEOUT_MIN_MS=2500",
        "-DCLUSTER_ELECTION_TIMEOUT_MAX_MS=4500",
        "-DCLUSTER_REPLICATION_TIMEOUT_MS=3000",
        "-DCLUSTER_SYNC_INTERVAL_MS=3000",
        "-DBACKUP_DIR=$($StateDir.Replace('\','/'))/backups",
        "@$CpArgFile",
        "com.EstoqueFacil.EstoqueFacil.EstoqueFacilApplication"
    )

    Write-Host "[NODE-0$nodeId] Iniciando Backend na porta $httpPort..." -ForegroundColor Cyan
    return Start-Process -FilePath "java" -ArgumentList $argsList -RedirectStandardOutput $outLog -RedirectStandardError $errLog -PassThru -WindowStyle Hidden
}

function Wait-NodeHealthy([string]$url, $proc) {
    $deadline = (Get-Date).AddSeconds(60)
    while ((Get-Date) -lt $deadline) {
        if ($proc.HasExited) {
            throw "Processo de $url encerrou prematuramente (código $($proc.ExitCode)). Veja os logs em $LogDir."
        }
        try {
            $resp = Invoke-RestMethod -Uri "$url/api/cluster/health" -TimeoutSec 2
            if ($resp.dbHealthy -eq $true) { return $resp }
        } catch {}
        Start-Sleep -Milliseconds 500
    }
    throw "Timeout aguardando $url responder em /api/cluster/health."
}

# 3. Subir os 3 PostgreSQL locais
Start-LocalPg 1 5433
Start-LocalPg 2 5434
Start-LocalPg 3 5435

# 4. Subir os 3 nós Java
$p1 = Start-LocalJavaNode 1 8081 5433 "http://127.0.0.1:8082,http://127.0.0.1:8083"
$p2 = Start-LocalJavaNode 2 8082 5434 "http://127.0.0.1:8081,http://127.0.0.1:8083"
$p3 = Start-LocalJavaNode 3 8083 5435 "http://127.0.0.1:8081,http://127.0.0.1:8082"

$null = Wait-NodeHealthy "http://127.0.0.1:8081" $p1
$null = Wait-NodeHealthy "http://127.0.0.1:8082" $p2
$null = Wait-NodeHealthy "http://127.0.0.1:8083" $p3

# 5. Criar gerente inicial apenas se o banco estiver vazio
$funcCount = (& "$PgBin\psql.exe" -h 127.0.0.1 -p 5433 -U postgres -d estoquefacil -tAc "SELECT COUNT(*) FROM public.funcionario").Trim()
if ([int]$funcCount -eq 0) {
    Write-Host "[SEED] Criando gerente inicial (CPF: $ManagerCpf)..." -ForegroundColor Yellow
    $cliOut = Join-Path $LogDir "cli_out.log"
    $cliErr = Join-Path $LogDir "cli_err.log"
    $cliArgs = @(
        "-Xms64m", "-Xmx192m",
        "-Dspring.main.web-application-type=none",
        "-Dapp.cli.create-manager=true",
        "-DDB_HOST=127.0.0.1", "-DDB_PORT=5433", "-DDB_NAME=estoquefacil", "-DDB_USER=postgres", "-DDB_PASSWORD=postgres", "-DDB_SSL_MODE=disable",
        "-DSPRING_DOCKER_COMPOSE_ENABLED=false", "-DCLUSTER_ENABLED=false",
        "-DMANAGER_NAME=GerenteLocal", "-DMANAGER_CPF=$ManagerCpf", "-DMANAGER_EMAIL=gerente@local.cluster",
        "-DMANAGER_PASSWORD=$ManagerPassword", "-DMANAGER_PHONE=81999999999", "-DMANAGER_CEP=50000000",
        "-DMANAGER_STREET=RuaPrincipal", "-DMANAGER_NUMBER=100", "-DMANAGER_NEIGHBORHOOD=Centro",
        "-DMANAGER_CITY=Recife", "-DMANAGER_STATE=PE",
        "@$CpArgFile", "com.EstoqueFacil.EstoqueFacil.EstoqueFacilApplication"
    )
    $cliProc = Start-Process -FilePath "java" -ArgumentList $cliArgs -RedirectStandardOutput $cliOut -RedirectStandardError $cliErr -PassThru -WindowStyle Hidden
    $cliDeadline = (Get-Date).AddSeconds(35)
    $cliOk = $false
    while ((Get-Date) -lt $cliDeadline) {
        if ((Test-Path $cliOut) -and ((Get-Content $cliOut -Raw) -match "Gerente inicial criado com sucesso!")) {
            $cliOk = $true
            break
        }
        if ($cliProc.HasExited) { break }
        Start-Sleep -Milliseconds 300
    }
    if (-not $cliProc.HasExited) { Stop-Process -Id $cliProc.Id -Force -ErrorAction SilentlyContinue }
    if (-not $cliOk) { throw "Falha ao criar gerente inicial. Verifique $cliOut e $cliErr." }
    Start-Sleep -Seconds 3
}

# 6. Subir servidor HTTP estático do Frontend independente (Python ou HttpListener nativo PowerShell)
$feDir = Join-Path $Root "frontend"
$feOut = Join-Path $LogDir "frontend_out.log"
$feErr = Join-Path $LogDir "frontend_err.log"
$feProc = $null

$pythonCmd = Get-Command python -ErrorAction SilentlyContinue
if ($pythonCmd) {
    Write-Host "[WEB] Iniciando Frontend independente em http://127.0.0.1:$FrontendPort (via python)..." -ForegroundColor Cyan
    $feProc = Start-Process -FilePath $pythonCmd.Source -ArgumentList @("-m", "http.server", "$FrontendPort", "--bind", "127.0.0.1", "--directory", $feDir) -RedirectStandardOutput $feOut -RedirectStandardError $feErr -PassThru -WindowStyle Hidden
} else {
    Write-Host "[WEB] Iniciando Frontend independente em http://127.0.0.1:$FrontendPort (via PowerShell HttpListener)..." -ForegroundColor Cyan
    $srvScript = Join-Path $StateDir "serve-frontend.ps1"
    $srvContent = @"
`$ErrorActionPreference = 'Stop'
`$listener = [System.Net.HttpListener]::new()
`$listener.Prefixes.Add('http://127.0.0.1:$FrontendPort/')
`$listener.Start()
`$mime = @{ '.html'='text/html; charset=utf-8'; '.css'='text/css; charset=utf-8'; '.js'='application/javascript; charset=utf-8'; '.json'='application/json; charset=utf-8' }
while (`$listener.IsListening) {
    `$ctx = `$listener.GetContext()
    `$rel = `$ctx.Request.Url.AbsolutePath.TrimStart('/')
    if ([string]::IsNullOrWhiteSpace(`$rel)) { `$rel = 'index.html' }
    `$file = Join-Path '$feDir' `$rel
    if (Test-Path `$file -PathType Leaf) {
        `$ext = [System.IO.Path]::GetExtension(`$file).ToLowerInvariant()
        `$ctx.Response.ContentType = if (`$mime.ContainsKey(`$ext)) { `$mime[`$ext] } else { 'application/octet-stream' }
        `$bytes = [System.IO.File]::ReadAllBytes(`$file)
        `$ctx.Response.ContentLength64 = `$bytes.Length
        `$ctx.Response.OutputStream.Write(`$bytes, 0, `$bytes.Length)
    } else {
        `$ctx.Response.StatusCode = 404
    }
    `$ctx.Response.Close()
}
"@
    Set-Content -Path $srvScript -Value $srvContent -Encoding UTF8
    $feProc = Start-Process -FilePath "powershell.exe" -ArgumentList @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", $srvScript) -RedirectStandardOutput $feOut -RedirectStandardError $feErr -PassThru -WindowStyle Hidden
}

# 7. Salvar PIDs para encerramento fácil
$pidsObj = @{
    node1 = $p1.Id
    node2 = $p2.Id
    node3 = $p3.Id
    frontend = if ($feProc) { $feProc.Id } else { $null }
}
$pidsObj | ConvertTo-Json | Set-Content -Path (Join-Path $StateDir "pids.json") -Encoding UTF8

# Aguardar eleição inicial
$leaderName = "Em eleição..."
for ($i = 0; $i -lt 15; $i++) {
    foreach ($u in @("http://127.0.0.1:8081", "http://127.0.0.1:8082", "http://127.0.0.1:8083")) {
        try {
            $h = Invoke-RestMethod -Uri "$u/api/cluster/health" -TimeoutSec 1
            if ($h.role -eq "LEADER" -and $h.quorumActive) {
                $leaderName = "$($h.nodeName) (Termo $($h.currentTerm))"
                break
            }
        } catch {}
    }
    if ($leaderName -ne "Em eleição...") { break }
    Start-Sleep -Milliseconds 400
}

Write-Host ""
Write-Host "==========================================================" -ForegroundColor Green
Write-Host "  CLUSTER LOCAL DE 3 NÓS INICIADO (SEM DOCKER)            " -ForegroundColor Green
Write-Host "==========================================================" -ForegroundColor Green
Write-Host "  Frontend SPA : http://127.0.0.1:$FrontendPort"
Write-Host "  NODE-01      : http://127.0.0.1:8081 (PG porta 5433)"
Write-Host "  NODE-02      : http://127.0.0.1:8082 (PG porta 5434)"
Write-Host "  NODE-03      : http://127.0.0.1:8083 (PG porta 5435)"
Write-Host "  Líder atual  : $leaderName"
Write-Host "  Login Gerente: CPF $ManagerCpf | Senha $ManagerPassword"
Write-Host "  Logs         : $LogDir"
Write-Host "  Parar tudo   : .\stop-cluster-local.ps1"
Write-Host "==========================================================" -ForegroundColor Green
