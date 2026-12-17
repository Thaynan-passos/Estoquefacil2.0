<#
.SYNOPSIS
    Gera um pacote 100% autocontido e portatil do EstoqueFacil 2.0 para Windows
    (zero Docker, zero admin, zero Java/PostgreSQL/Nginx instalados no PC de destino).
.PARAMETER OutDir
    Diretorio de destino do pacote (padrao: .\portable-dist-win).
.PARAMETER PgSqlDir
    Diretorio raiz do PostgreSQL local (opcional; detectado automaticamente em C:\Program Files\PostgreSQL\*).
#>
[CmdletBinding()]
param(
    [string]$OutDir = "",
    [string]$PgSqlDir = ""
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$Root = $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($OutDir)) {
    $OutDir = Join-Path $Root "portable-dist-win"
}

Write-Host "=== Empacotando EstoqueFacil 100% Portatil (Windows) em $OutDir ===" -ForegroundColor Cyan

if (Test-Path $OutDir) {
    Remove-Item -Path $OutDir -Recurse -Force
}
New-Item -ItemType Directory -Path $OutDir, (Join-Path $OutDir "frontend"), (Join-Path $OutDir "runtime"), (Join-Path $OutDir "data"), (Join-Path $OutDir "logs"), (Join-Path $OutDir "backups") -Force | Out-Null

# 1. Localizar JAR executavel ou empacotar classes + libs offline
$jar = Get-ChildItem -Path (Join-Path $Root "target") -Filter "EstoqueFacil-*.jar" -File -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notlike "*.original" } |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1

if ($jar) {
    Write-Host "[APP] Copiando JAR executavel: $($jar.Name)" -ForegroundColor Green
    Copy-Item -Path $jar.FullName -Destination $OutDir -Force
} else {
    Write-Host "[APP] JAR nao encontrado; compilando e empacotando classes + dependencias offline..." -ForegroundColor Yellow
    $classesDir = Join-Path $Root "target\classes"
    $cpFile = Join-Path $Root "target\cp.txt"
    if (-not (Test-Path $classesDir) -or -not (Test-Path $cpFile)) {
        Push-Location $Root
        try {
            & .\mvnw.cmd -o test-compile dependency:build-classpath "-Dmdep.outputFile=target/cp.txt"
            if ($LASTEXITCODE -ne 0) {
                & .\mvnw.cmd test-compile dependency:build-classpath "-Dmdep.outputFile=target/cp.txt"
            }
            if ($LASTEXITCODE -ne 0) { throw "Falha ao compilar classes/classpath com Maven." }
        } finally {
            Pop-Location
        }
    } else {
        Push-Location $Root
        try {
            & .\mvnw.cmd -o compile
            if ($LASTEXITCODE -ne 0) { throw "Falha ao compilar classes com Maven." }
        } finally {
            Pop-Location
        }
    }

    $appClassesOut = Join-Path $OutDir "app\classes"
    $appLibOut = Join-Path $OutDir "app\lib"
    New-Item -ItemType Directory -Path $appClassesOut, $appLibOut -Force | Out-Null
    Copy-Item -Path (Join-Path $classesDir "*") -Destination $appClassesOut -Recurse -Force

    $cpRaw = (Get-Content -Path $cpFile -Raw).Trim()
    $jarPaths = $cpRaw -split ';' | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
    foreach ($jp in $jarPaths) {
        if (Test-Path $jp -PathType Leaf) {
            Copy-Item -Path $jp -Destination $appLibOut -Force
        }
    }
    Write-Host "[APP] Empacotadas classes + $($jarPaths.Count) bibliotecas em app\" -ForegroundColor Green
}

# 2. Copiar Frontend separado e scripts .bat portateis
Copy-Item -Path (Join-Path $Root "frontend\*") -Destination (Join-Path $OutDir "frontend") -Recurse -Force
Copy-Item -Path (Join-Path $Root "portable\*.bat") -Destination $OutDir -Force

# 3. Gerar JRE reduzido via jlink (com jdk.httpserver para o Load Balancer embutido)
$jlinkExe = $null
$jlinkCmd = Get-Command jlink.exe -ErrorAction SilentlyContinue
if ($jlinkCmd) {
    $jlinkExe = $jlinkCmd.Source
} elseif ($env:JAVA_HOME) {
    $candidateJlink = Join-Path $env:JAVA_HOME "bin\jlink.exe"
    if (Test-Path $candidateJlink) { $jlinkExe = $candidateJlink }
}
if ($jlinkExe) {
    $jreOut = Join-Path $OutDir "runtime\jre21"
    Write-Host "[JRE] Gerando runtime Java portatil via jlink..." -ForegroundColor Cyan
    & $jlinkExe `
        --add-modules "java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.net.http,java.rmi,java.scripting,java.security.jgss,java.sql,java.xml,jdk.crypto.ec,jdk.httpserver,jdk.management,jdk.unsupported" `
        --strip-debug --no-man-pages --no-header-files --compress=zip-6 `
        --output $jreOut
    if ($LASTEXITCODE -ne 0) {
        throw "Falha ao gerar runtime Java com jlink."
    }
    Write-Host "[JRE] Runtime gerado em $jreOut" -ForegroundColor Green
} else {
    Write-Warning "jlink.exe nao encontrado; copie um JRE 21+ Windows x64 manualmente para runtime\jre21."
}

# 4. Empacotar binarios portateis do PostgreSQL
if ([string]::IsNullOrWhiteSpace($PgSqlDir)) {
    $pgDirs = Get-ChildItem "C:\Program Files\PostgreSQL\*" -Directory -ErrorAction SilentlyContinue |
        Where-Object { Test-Path (Join-Path $_.FullName "bin\pg_ctl.exe") } |
        Sort-Object Name -Descending
    if ($pgDirs) {
        $PgSqlDir = $pgDirs[0].FullName
    }
}

if (-not [string]::IsNullOrWhiteSpace($PgSqlDir) -and (Test-Path (Join-Path $PgSqlDir "bin\pg_ctl.exe"))) {
    $pgOut = Join-Path $OutDir "runtime\pgsql"
    New-Item -ItemType Directory -Path (Join-Path $pgOut "bin"), (Join-Path $pgOut "lib"), (Join-Path $pgOut "share") -Force | Out-Null
    Write-Host "[PG] Copiando binarios PostgreSQL de $PgSqlDir..." -ForegroundColor Cyan
    Copy-Item -Path (Join-Path $PgSqlDir "bin\*.exe") -Destination (Join-Path $pgOut "bin") -Force
    Copy-Item -Path (Join-Path $PgSqlDir "bin\*.dll") -Destination (Join-Path $pgOut "bin") -Force -ErrorAction SilentlyContinue
    Copy-Item -Path (Join-Path $PgSqlDir "lib\*.dll") -Destination (Join-Path $pgOut "lib") -Force -ErrorAction SilentlyContinue
    if (Test-Path (Join-Path $PgSqlDir "lib\iconv")) {
        Copy-Item -Path (Join-Path $PgSqlDir "lib\iconv") -Destination (Join-Path $pgOut "lib\iconv") -Recurse -Force
    }
    $shareSrc = Join-Path $PgSqlDir "share"
    if (Test-Path $shareSrc) {
        Get-ChildItem -Path $shareSrc | Where-Object { $_.Name -notin @("doc", "man") } | ForEach-Object {
            Copy-Item -Path $_.FullName -Destination (Join-Path $pgOut "share") -Recurse -Force
        }
    }
    Write-Host "[PG] PostgreSQL portatil copiado para $pgOut" -ForegroundColor Green
} else {
    Write-Warning "PostgreSQL local nao encontrado; copie os binarios (bin/lib/share) para runtime\pgsql."
}

Write-Host ""
Write-Host "Pacote portatil Windows criado em: $OutDir" -ForegroundColor Green
Write-Host "Para usar em qualquer PC Windows bloqueado: copie a pasta e execute iniciar-portatil.bat" -ForegroundColor Green
