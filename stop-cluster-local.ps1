<#
.SYNOPSIS
    Encerra o cluster local de 3 nós (Frontend, 3 Backends Java e 3 PostgreSQL locais).
.PARAMETER ResetData
    Quando informado, apaga também a pasta .local-cluster com bancos e logs locais.
#>
[CmdletBinding()]
param(
    [switch]$ResetData
)

$ErrorActionPreference = "Continue"
$Root = $PSScriptRoot
$StateDir = Join-Path $Root ".local-cluster"
$PidsFile = Join-Path $StateDir "pids.json"

if (Test-Path $PidsFile) {
    $pids = Get-Content $PidsFile -Raw | ConvertFrom-Json
    foreach ($key in @("frontend", "node1", "node2", "node3")) {
        $pidVal = $pids.$key
        if ($pidVal) {
            $proc = Get-Process -Id $pidVal -ErrorAction SilentlyContinue
            if ($proc) {
                Write-Host "Parando $key (PID $pidVal)..." -ForegroundColor Yellow
                Stop-Process -Id $pidVal -Force -ErrorAction SilentlyContinue
            }
        }
    }
    Remove-Item $PidsFile -Force -ErrorAction SilentlyContinue
}

# Localizar pg_ctl.exe
$PgBin = $null
$pgCtlCmd = Get-Command pg_ctl.exe -ErrorAction SilentlyContinue
if ($pgCtlCmd) {
    $PgBin = Split-Path -Parent $pgCtlCmd.Source
} else {
    $pgDirs = Get-ChildItem "C:\Program Files\PostgreSQL\*\bin" -Directory -ErrorAction SilentlyContinue |
        Sort-Object { $_.Parent.Name } -Descending
    if ($pgDirs) { $PgBin = $pgDirs[0].FullName }
}

if ($PgBin -and (Test-Path (Join-Path $PgBin "pg_ctl.exe"))) {
    foreach ($idx in 1..3) {
        $pgDir = Join-Path $StateDir "pg$idx"
        if ((Test-Path $pgDir) -and (Test-Path (Join-Path $pgDir "postmaster.pid"))) {
            Write-Host "Parando PostgreSQL local pg$idx..." -ForegroundColor Yellow
            & "$PgBin\pg_ctl.exe" -D $pgDir -W -m fast stop
        }
    }
}

if ($ResetData -and (Test-Path $StateDir)) {
    Start-Sleep -Seconds 1
    Write-Host "Removendo dados locais em $StateDir..." -ForegroundColor Red
    Remove-Item -Recurse -Force $StateDir -ErrorAction SilentlyContinue
}

Write-Host "Cluster local encerrado." -ForegroundColor Green
