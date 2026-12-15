# Certificados de Autoridade Certificadora (CA)

Coloque nesta pasta apenas certificados públicos raiz (`.crt` ou `.pem`) emitidos pelo proxy/rede corporativa (eles são ignorados pelo Git via `.gitignore`).

## Como exportar o certificado raiz no Windows 11 (PowerShell)

```powershell
# 1. Identifique o Thumbprint da CA raiz da sua rede
Get-ChildItem Cert:\LocalMachine\Root | Select-Object Thumbprint, Subject

# 2. Exporte o certificado público em formato PEM para esta pasta
$cert = Get-ChildItem Cert:\LocalMachine\Root\<THUMBPRINT>
$pem = "-----BEGIN CERTIFICATE-----`n" + [Convert]::ToBase64String($cert.RawData, 'InsertLineBreaks') + "`n-----END CERTIFICATE-----"
Set-Content -Path .\certs\corp-ca.crt -Value $pem -Encoding Ascii
```

## Subindo o projeto via Docker (sem precisar de Java no host)

```powershell
Copy-Item .env.example .env
# Preencha as variáveis do .env antes de subir
docker compose up --build
```
