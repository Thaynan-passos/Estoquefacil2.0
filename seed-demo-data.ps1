param(
    [string]$BaseUrl = "http://127.0.0.1:8081",
    [string]$ManagerCpf = "44552366190",
    [string]$ManagerPassword = "Teste@123"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

function Invoke-ApiJson([string]$url, [string]$method, $body = $null, [string]$token = $null) {
    $headers = @{}
    if ($token) { $headers["Authorization"] = "Bearer $token" }
    $params = @{ Uri = $url; Method = $method; Headers = $headers; TimeoutSec = 10 }
    if ($null -ne $body) {
        $params["ContentType"] = "application/json; charset=utf-8"
        $params["Body"] = [System.Text.Encoding]::UTF8.GetBytes(($body | ConvertTo-Json -Depth 6))
    }
    return Invoke-RestMethod @params
}

function Get-ApiList([string]$url, [string]$token) {
    $res = Invoke-ApiJson $url "GET" $null $token
    if ($null -eq $res) { return @() }
    return @($res | ForEach-Object { $_ })
}

Write-Host "1. Autenticando como GERENTE em $BaseUrl..." -ForegroundColor Cyan
$login = Invoke-ApiJson "$BaseUrl/api/auth/login" "POST" @{ cpf = $ManagerCpf; senha = $ManagerPassword }
$token = $login.token
if (-not $token) { throw "Falha ao obter token JWT." }

Write-Host "2. Verificando setores existentes..." -ForegroundColor Cyan
$setores = Get-ApiList "$BaseUrl/api/v1/setores" $token
if (-not ($setores | Where-Object { $_.nomeSetor -eq "Almoxarifado" }) -or -not ($setores | Where-Object { $_.nomeSetor -eq "Financeiro" })) {
    $null = Invoke-ApiJson "$BaseUrl/api/v1/setores/padrao" "POST" @{} $token
    $setores = Get-ApiList "$BaseUrl/api/v1/setores" $token
}

$setorLimpeza = $setores | Where-Object { $_.nomeSetor -eq "Limpeza" } | Select-Object -First 1
if (-not $setorLimpeza) {
    Write-Host "   Criando novo setor 'Limpeza'..." -ForegroundColor Yellow
    $setorLimpeza = Invoke-ApiJson "$BaseUrl/api/v1/setores" "POST" @{
        nomeSetor  = "Limpeza"
        capacidade = 30
        tipoSetor  = "SETOR_OPERACIONAL"
        endereco   = @{ cep = "50000000"; rua = "Rua da Higiene"; numero = "200"; bairro = "Centro"; cidade = "Recife"; estado = "PE" }
    } $token
    $setores = Get-ApiList "$BaseUrl/api/v1/setores" $token
} else {
    Write-Host "   Setor 'Limpeza' ja existe (ID $($setorLimpeza.idSetor))." -ForegroundColor DarkGray
}

$setorAlmox = $setores | Where-Object { $_.nomeSetor -eq "Almoxarifado" } | Select-Object -First 1
$setorFin = $setores | Where-Object { $_.nomeSetor -eq "Financeiro" } | Select-Object -First 1
if (-not $setorAlmox -or -not $setorFin) {
    throw "Setores Almoxarifado/Financeiro nao encontrados."
}

Write-Host "3. Cadastrando funcionarios (2 em setores distintos + 2 em Limpeza)..." -ForegroundColor Cyan
$funcionariosExistentes = Get-ApiList "$BaseUrl/api/v1/funcionarios" $token

$novosFuncionarios = @(
    @{ nome = "Carlos Almoxarife"; cpf = "52998224725"; email = "carlos.almox@estoquefacil.local"; cargo = "ALMOXARIFADO"; setorId = $setorAlmox.idSetor; setorNome = $setorAlmox.nomeSetor; tel = "81988881111" },
    @{ nome = "Ana Financeiro";    cpf = "11144477735"; email = "ana.fin@estoquefacil.local";       cargo = "FINANCEIRO";   setorId = $setorFin.idSetor;   setorNome = $setorFin.nomeSetor;   tel = "81988882222" },
    @{ nome = "Marcos Silva";      cpf = "39053344705"; email = "marcos.limpeza@estoquefacil.local";cargo = "FINANCEIRO";   setorId = $setorLimpeza.idSetor; setorNome = "Limpeza";         tel = "81988883333" },
    @{ nome = "Juliana Costa";     cpf = "71428793860"; email = "juliana.limpeza@estoquefacil.local";cargo= "FINANCEIRO";   setorId = $setorLimpeza.idSetor; setorNome = "Limpeza";         tel = "81988884444" }
)

foreach ($fn in $novosFuncionarios) {
    $jaExiste = $funcionariosExistentes | Where-Object { $_.cpf -eq $fn.cpf }
    if ($jaExiste) {
        Write-Host "   [JA EXISTE] $($fn.nome) (CPF $($fn.cpf))" -ForegroundColor DarkGray
        continue
    }
    $res = Invoke-ApiJson "$BaseUrl/api/v1/funcionarios" "POST" @{
        nome     = $fn.nome
        cpf      = $fn.cpf
        email    = $fn.email
        senha    = "Teste@123"
        cargo    = $fn.cargo
        telefone = $fn.tel
        setorId  = [int]$fn.setorId
        endereco = @{ cep = "50000000"; rua = "Avenida Central"; numero = "10"; bairro = "Centro"; cidade = "Recife"; estado = "PE" }
    } $token
    Write-Host "   [OK] $($res.nome) -> Setor: $($fn.setorNome) | Cargo: $($res.cargo) | CPF: $($res.cpf)" -ForegroundColor Green
}

Write-Host "4. Cadastrando 5 produtos de cada classificacao (CONSUMO, LIMPEZA, REPARO)..." -ForegroundColor Cyan
$produtosExistentes = Get-ApiList "$BaseUrl/api/v1/produtos" $token

$produtos = @(
    # CONSUMO (5)
    @{ nome = "Papel A4 500 Folhas";      codigo = "789300100001"; valor = 28.90; garantia = 0;  tipo = "CONSUMO" },
    @{ nome = "Caneta Esferografica Azul";codigo = "789300100002"; valor = 2.50;  garantia = 0;  tipo = "CONSUMO" },
    @{ nome = "Copo Descartavel 200ml";   codigo = "789300100003"; valor = 8.40;  garantia = 0;  tipo = "CONSUMO" },
    @{ nome = "Cafe Torrado 500g";        codigo = "789300100004"; valor = 19.80; garantia = 90; tipo = "CONSUMO" },
    @{ nome = "Etiqueta Adesiva Rolo";    codigo = "789300100005"; valor = 14.50; garantia = 0;  tipo = "CONSUMO" },
    # LIMPEZA (5)
    @{ nome = "Detergente Neutro 5L";     codigo = "789300200001"; valor = 24.90; garantia = 180; tipo = "LIMPEZA" },
    @{ nome = "Agua Sanitaria 2L";        codigo = "789300200002"; valor = 9.90;  garantia = 180; tipo = "LIMPEZA" },
    @{ nome = "Desinfetante Pinho 5L";    codigo = "789300200003"; valor = 29.50; garantia = 180; tipo = "LIMPEZA" },
    @{ nome = "Saco de Lixo 100L";        codigo = "789300200004"; valor = 32.00; garantia = 0;   tipo = "LIMPEZA" },
    @{ nome = "Pano Microfibra Multiuso"; codigo = "789300200005"; valor = 11.90; garantia = 0;   tipo = "LIMPEZA" },
    # REPARO (5)
    @{ nome = "Fita Isolante 20m";        codigo = "789300300001"; valor = 12.50; garantia = 365; tipo = "REPARO" },
    @{ nome = "Lampada LED 12W";          codigo = "789300300002"; valor = 16.90; garantia = 365; tipo = "REPARO" },
    @{ nome = "Chave Phillips Media";     codigo = "789300300003"; valor = 22.00; garantia = 365; tipo = "REPARO" },
    @{ nome = "Silicone Vedacao 280g";    codigo = "789300300004"; valor = 27.40; garantia = 180; tipo = "REPARO" },
    @{ nome = "Parafuso Bucha 8mm Kit";   codigo = "789300300005"; valor = 18.00; garantia = 0;   tipo = "REPARO" }
)

foreach ($pr in $produtos) {
    $jaExiste = $produtosExistentes | Where-Object { $_.nome -eq $pr.nome -or $_.codigoBarras -eq $pr.codigo }
    if ($jaExiste) {
        Write-Host "   [JA EXISTE] $($pr.nome)" -ForegroundColor DarkGray
        continue
    }
    $res = Invoke-ApiJson "$BaseUrl/api/v1/produtos" "POST" @{
        nome          = $pr.nome
        codigoBarras  = $pr.codigo
        garantia      = $pr.garantia
        valorUnitario = $pr.valor
        classificacao = $pr.tipo
    } $token
    Write-Host "   [OK] $($res.nome) ($($res.classificacao)) - R$ $($res.valorUnitario)" -ForegroundColor Green
}

Write-Host "5. Cadastrando fornecedores..." -ForegroundColor Cyan
$fornecedoresExistentes = Get-ApiList "$BaseUrl/api/v1/fornecedores" $token
$fornecedores = @(
    @{ cnpj = "11222333000181"; razaoSocial = "Papelaria e Consumo Brasil Ltda"; email = "contato@consumobrasil.local"; tel = "81977771111"; rua = "Av. Norte";       cidade = "Recife"; estado = "PE" },
    @{ cnpj = "11444777000161"; razaoSocial = "Higiene Total Distribuidora";     email = "vendas@higienetotal.local";   tel = "81977772222"; rua = "Rua da Limpeza";  cidade = "Olinda"; estado = "PE" },
    @{ cnpj = "00623904000173"; razaoSocial = "Ferragens e Reparos Nordeste";    email = "sac@reparosne.local";         tel = "81977773333"; rua = "Av. Industrial";  cidade = "Paulista"; estado = "PE" }
)

foreach ($f in $fornecedores) {
    $jaExiste = $fornecedoresExistentes | Where-Object { $_.cnpj -eq $f.cnpj }
    if ($jaExiste) {
        Write-Host "   [JA EXISTE] $($f.razaoSocial) (CNPJ $($f.cnpj))" -ForegroundColor DarkGray
        continue
    }
    $res = Invoke-ApiJson "$BaseUrl/api/v1/fornecedores" "POST" @{
        cnpj        = $f.cnpj
        razaoSocial = $f.razaoSocial
        email       = $f.email
        telefone    = $f.tel
        endereco    = @{ cep = "50000000"; rua = $f.rua; numero = "500"; bairro = "Centro"; cidade = $f.cidade; estado = $f.estado }
    } $token
    Write-Host "   [OK] $($res.razaoSocial) (CNPJ $($res.cnpj))" -ForegroundColor Green
}

Write-Host "`n6. Verificando replicacao nos 3 nos..." -ForegroundColor Cyan
Start-Sleep -Seconds 2
foreach ($port in @(8081, 8082, 8083)) {
    try {
        $prodsNode = Get-ApiList "http://127.0.0.1:$port/api/v1/produtos" $token
        $funcsNode = Get-ApiList "http://127.0.0.1:$port/api/v1/funcionarios" $token
        $setoresNode = Get-ApiList "http://127.0.0.1:$port/api/v1/setores" $token
        $fornNode = Get-ApiList "http://127.0.0.1:$port/api/v1/fornecedores" $token
        Write-Host "   NODE :$port -> Setores=$($setoresNode.Count) | Funcionarios=$($funcsNode.Count) | Produtos=$($prodsNode.Count) | Fornecedores=$($fornNode.Count)" -ForegroundColor Green
    } catch {
        Write-Host "   NODE :$port -> Indisponivel ($($_.Exception.Message))" -ForegroundColor Yellow
    }
}
