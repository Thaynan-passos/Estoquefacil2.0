<#
.SYNOPSIS
    Cria o gerente inicial do EstoqueFacil de forma interativa e segura,
    sem precisar armazenar credenciais do gerente no arquivo .env.

.DESCRIPTION
    Coleta os dados do gerente no terminal (com máscara para a senha),
    detecta automaticamente se a aplicação está rodando em Docker ou localmente
    e executa o runner CLI da própria aplicação Spring Boot para aplicar todas as
    validações oficiais (CPF, e-mail, senha forte, telefone, endereço e BCrypt).

.PARAMETER PermitirOutroGerente
    Permite cadastrar um novo gerente mesmo que já exista um gerente no banco.

.PARAMETER Modo
    Força o modo de execução: "Auto" (padrão), "Docker" ou "Local".

.PARAMETER ContainerApp
    Nome do serviço/container Docker da aplicação (padrão: detecção automática entre backend-1, app-1 e app).
#>
[CmdletBinding()]
param(
    [switch]$PermitirOutroGerente,
    [ValidateSet("Auto", "Docker", "Local")]
    [string]$Modo = "Auto",
    [string]$ContainerApp = ""
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

function Read-RequiredInput {
    param(
        [Parameter(Mandatory = $true)][string]$Prompt
    )
    while ($true) {
        $valor = Read-Host -Prompt $Prompt
        if (-not [string]::IsNullOrWhiteSpace($valor)) {
            return $valor.Trim()
        }
        Write-Warning "Este campo é obrigatório. Tente novamente."
    }
}

function Read-ConfirmedPassword {
    while ($true) {
        Write-Host "Regras da senha: 8 a 14 caracteres, com letra maiúscula, minúscula, número e símbolo (#?!@`$%^&*-)." -ForegroundColor DarkGray
        $sec1 = Read-Host -Prompt "Senha do gerente" -AsSecureString
        $sec2 = Read-Host -Prompt "Confirme a senha" -AsSecureString

        $bstr1 = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec1)
        $bstr2 = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec2)
        try {
            $plain1 = [Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr1)
            $plain2 = [Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr2)
        } finally {
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr1)
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr2)
        }

        if ([string]::IsNullOrWhiteSpace($plain1)) {
            Write-Warning "A senha não pode ficar vazia."
            continue
        }
        if ($plain1 -cne $plain2) {
            Write-Warning "As senhas não conferem. Tente novamente."
            continue
        }
        return $plain1
    }
}

function Resolve-DockerBackendService {
    param([string]$RequestedService)
    $dockerCmd = Get-Command docker -ErrorAction SilentlyContinue
    if (-not $dockerCmd) {
        return $null
    }
    try {
        $running = & docker compose ps --status running --services 2>$null
        if ($LASTEXITCODE -ne 0 -or -not $running) {
            return $null
        }
        if (-not [string]::IsNullOrWhiteSpace($RequestedService)) {
            if ($running -contains $RequestedService) { return $RequestedService }
            return $null
        }
        foreach ($candidate in @("backend-1", "app-1", "app")) {
            if ($running -contains $candidate) { return $candidate }
        }
        return $null
    } catch {
        return $null
    }
}

Write-Host ""
Write-Host "=====================================================" -ForegroundColor Cyan
Write-Host "   Estoque Fácil - Criação do Gerente Inicial        " -ForegroundColor Cyan
Write-Host "=====================================================" -ForegroundColor Cyan
Write-Host ""

$nome = Read-RequiredInput "Nome completo do gerente"
$cpf = Read-RequiredInput "CPF (somente números ou 000.000.000-00)"
$email = Read-RequiredInput "E-mail corporativo"
$senha = Read-ConfirmedPassword
$telefone = Read-RequiredInput "Telefone / Celular (11 dígitos com DDD)"
$tipoTelefone = Read-Host -Prompt "Tipo de telefone [Enter para CELULAR]"
if ([string]::IsNullOrWhiteSpace($tipoTelefone)) { $tipoTelefone = "CELULAR" }

Write-Host ""
Write-Host "--- Endereço do Gerente ---" -ForegroundColor Yellow
$cep = Read-RequiredInput "CEP (8 dígitos ou 00000-000)"
$rua = Read-RequiredInput "Rua"
$numero = Read-Host -Prompt "Número (opcional)"
$bairro = Read-RequiredInput "Bairro"
$cidade = Read-RequiredInput "Cidade"
$estado = (Read-RequiredInput "Estado (UF, ex.: PE)").ToUpper()

$allowMultiple = if ($PermitirOutroGerente) { "true" } else { "false" }

$usarDocker = $false
$resolvedService = Resolve-DockerBackendService -RequestedService $ContainerApp
if ($Modo -eq "Docker") {
    $usarDocker = $true
    if ([string]::IsNullOrWhiteSpace($resolvedService)) {
        $resolvedService = if ([string]::IsNullOrWhiteSpace($ContainerApp)) { "backend-1" } else { $ContainerApp }
    }
} elseif ($Modo -eq "Auto" -and -not [string]::IsNullOrWhiteSpace($resolvedService)) {
    $usarDocker = $true
}

Write-Host ""
if ($usarDocker) {
    Write-Host "Executando criação do gerente dentro do container Docker ('$resolvedService')..." -ForegroundColor Cyan

    & docker compose exec -T `
        -e "MANAGER_NAME=$nome" `
        -e "MANAGER_CPF=$cpf" `
        -e "MANAGER_EMAIL=$email" `
        -e "MANAGER_PASSWORD=$senha" `
        -e "MANAGER_PHONE=$telefone" `
        -e "MANAGER_PHONE_TYPE=$tipoTelefone" `
        -e "MANAGER_CEP=$cep" `
        -e "MANAGER_STREET=$rua" `
        -e "MANAGER_NUMBER=$numero" `
        -e "MANAGER_NEIGHBORHOOD=$bairro" `
        -e "MANAGER_CITY=$cidade" `
        -e "MANAGER_STATE=$estado" `
        -e "MANAGER_ALLOW_MULTIPLE=$allowMultiple" `
        $resolvedService `
        java -jar /app/app.jar `
        --spring.main.web-application-type=none `
        --spring.docker.compose.enabled=false `
        --cluster.enabled=false `
        --app.cli.create-manager=true

    if ($LASTEXITCODE -ne 0) {
        Write-Error "Não foi possível criar o gerente inicial. Verifique as mensagens acima."
        exit $LASTEXITCODE
    }
} else {
    Write-Host "Executando criação do gerente em modo local..." -ForegroundColor Cyan

    $envKeys = @(
        "MANAGER_NAME", "MANAGER_CPF", "MANAGER_EMAIL", "MANAGER_PASSWORD",
        "MANAGER_PHONE", "MANAGER_PHONE_TYPE", "MANAGER_CEP", "MANAGER_STREET",
        "MANAGER_NUMBER", "MANAGER_NEIGHBORHOOD", "MANAGER_CITY", "MANAGER_STATE",
        "MANAGER_ALLOW_MULTIPLE"
    )

    $env:MANAGER_NAME = $nome
    $env:MANAGER_CPF = $cpf
    $env:MANAGER_EMAIL = $email
    $env:MANAGER_PASSWORD = $senha
    $env:MANAGER_PHONE = $telefone
    $env:MANAGER_PHONE_TYPE = $tipoTelefone
    $env:MANAGER_CEP = $cep
    $env:MANAGER_STREET = $rua
    $env:MANAGER_NUMBER = $numero
    $env:MANAGER_NEIGHBORHOOD = $bairro
    $env:MANAGER_CITY = $cidade
    $env:MANAGER_STATE = $estado
    $env:MANAGER_ALLOW_MULTIPLE = $allowMultiple

    try {
        $springArgs = @(
            "--spring.main.web-application-type=none",
            "--spring.docker.compose.enabled=false",
            "--cluster.enabled=false",
            "--app.cli.create-manager=true"
        )

        $targetDir = Join-Path $PSScriptRoot "target"
        $jar = Get-ChildItem -Path $targetDir -Filter "*.jar" -File -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -notlike "*.original" } |
            Sort-Object LastWriteTime -Descending |
            Select-Object -First 1

        if ($jar) {
            Write-Host "Usando JAR encontrado: $($jar.Name)" -ForegroundColor DarkGray
            & java -jar $jar.FullName @springArgs
        } elseif (Test-Path (Join-Path $PSScriptRoot "mvnw.cmd")) {
            Write-Host "Nenhum JAR encontrado em target/. Executando via Maven Wrapper..." -ForegroundColor DarkGray
            $joinedArgs = $springArgs -join " "
            & (Join-Path $PSScriptRoot "mvnw.cmd") spring-boot:run "-Dspring-boot.run.arguments=$joinedArgs"
        } else {
            Write-Error "Nenhum JAR ou mvnw.cmd encontrado. Compile o projeto com '.\mvnw.cmd clean package -DskipTests' primeiro."
            exit 1
        }

        if ($LASTEXITCODE -ne 0) {
            Write-Error "Não foi possível criar o gerente inicial. Verifique as mensagens acima."
            exit $LASTEXITCODE
        }
    } finally {
        foreach ($key in $envKeys) {
            Remove-Item "Env:$key" -ErrorAction SilentlyContinue
        }
    }
}

Write-Host ""
Write-Host "Pronto! Agora você já pode acessar http://localhost:8080/login com o CPF e a senha cadastrados." -ForegroundColor Green
Write-Host "Após o login, acesse 'Gerenciar Setores' no menu lateral para criar os setores do sistema." -ForegroundColor Green
