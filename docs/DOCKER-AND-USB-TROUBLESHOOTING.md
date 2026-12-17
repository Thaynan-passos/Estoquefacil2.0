# Diagnóstico e Solução: Docker, Compose, Nginx LB, Windows e Pendrive

Este documento resume as falhas encontradas por simulação/auditoria no repositório para execução em **Windows**, **pendrive USB** e **Linux Mint Live USB**, além da arquitetura separada com **Frontend**, **Backend** e **Load Balancer Nginx**.

---

## 1. Causas Raiz Identificadas e Corrigidas

1. **Erro de `overlayfs` / BuildKit (`overlaft`) no `Dockerfile`:**
   - **Causa:** O `Dockerfile` usava `# syntax=docker/dockerfile:1.7` e `RUN --mount=type=cache,id=maven-repository,target=/root/.m2,sharing=locked`. Esse recurso exige BuildKit com montagem `overlayfs`, o que falha sobre `overlayfs` (Linux Live USB), em builders legados sem BuildKit e em snapshotters/unidades removíveis no Windows, além de gerar contenção de lock em builds paralelos.
   - **Correção:** Removidos `# syntax=` e `--mount=type=cache`. As dependências Maven agora são baixadas via camada padrão (`dependency:go-offline`) antes de copiar `src/`.

2. **Contexto de build de ~197 MB vazando para o Docker:**
   - **Causa:** O `.dockerignore` não excluía `.local-cluster/` (mais de 4.100 arquivos do PostgreSQL local), `frontend/`, `nginx/`, `backups/`, `scripts/`, `docs/`. No Windows, arquivos do PostgreSQL em uso ou com bloqueio travavam o envio do contexto; no pendrive, esgotavam espaço e inodes do overlay.
   - **Correção:** `.dockerignore` atualizado na raiz, além de `frontend/.dockerignore` e `nginx/.dockerignore` dedicados.

3. **Falha de comunicação entre Compose, `Dockerfile` e `.env`:**
   - **Causa:** `docker-compose.yml` e `docker-compose.cluster-test.yml` exigiam `env_file: - .env` e faziam bind mount de arquivo único `./.env:/app/.env.properties:ro`. Como o repositório só possui `.env.example`, rodar sem criar `.env` fazia o Docker criar uma **pasta** `.env` vazia e falhar na montagem (`not a directory` / erro de overlay), além de falhar em pendrives FAT32/exFAT e unidades não compartilhadas no Windows.
   - **Correção:** Removidos `env_file: - .env` e o bind mount `./.env:/app/.env.properties:ro`. Configurações não secretas mantêm padrões de desenvolvimento; credenciais do banco e a chave JWT são obrigatórias e devem ser configuradas em `.env`.

4. **Quebras de linha CRLF (`\r\n`) em Windows -> Linux/Docker:**
   - **Causa:** Com `core.autocrlf=true` e sem `.gitattributes`, arquivos como `Dockerfile`, `docker-compose*.yml` e scripts `.sh` podiam ser salvos com CRLF.
   - **Correção:** Adicionado `.gitattributes` forçando `eol=lf` para arquivos Linux/Docker/YAML e `eol=crlf` para `.ps1`/`.cmd`/`.bat`, além de sanitização `sed -i 's/\r$//'` nos entrypoints Nginx.

5. **Socket UNIX do PostgreSQL em pendrive (`scripts/start-node.sh`):**
   - **Causa:** `PG_SOCK_DIR="${RUN_DIR}/pgsock"` falhava em sistemas de arquivos FAT32/exFAT (que não suportam sockets UNIX) ou caminhos longos (>107 bytes).
   - **Correção:** `PG_SOCK_DIR` agora usa `/tmp/estoquefacil-pgsock-node<id>` por padrão (sobrescrevível via variável de ambiente).

6. **Bug no `rebuild.ps1` no Windows:**
   - **Causa:** Chamava `./mvnw` (script Linux) em vez de `\.mvnw.cmd`.
   - **Correção:** Atualizado para `\.mvnw.cmd` e logs apontando para `nginx-lb backend-1 frontend`.

---

## 2. Arquitetura Separada com Load Balancer Nginx

```text
Navegador (http://localhost:8080)
        │
        ▼
  [ nginx-lb ]  (porta 8080 -> 80)
   ├── /lb-health           -> resposta local {"status":"UP"}
   ├── /api/*, /actuator/* e /internal/* -> backend-1:8080
   │                                        └── db:5432 (postgres:17-alpine)
   └── /*                   -> upstream frontend_pool (frontend-net)
                                 └── frontend:80 (SPA estática)
```

- **Redes isoladas:** `frontend-net` e `backend-net`. Apenas o `nginx-lb` se conecta às duas redes.
- **Same-origin automático:** O frontend usa `FRONTEND_NODES=NGINX-LB=/`, eliminando problemas de CORS e permitindo que o navegador envie `/api/*` direto para o Nginx LB.

---

## 3. Como Executar

### Stack Padrão (um nó: Frontend + Backend + Postgres + Nginx LB)
```powershell
docker compose up --build -d
```
Acesse: `http://localhost:8080`

Para formar um cluster na LAN, execute essa stack em cada computador com um `.env` próprio. Configure `CLUSTER_ENABLED=true`, `CLUSTER_QUORUM_ENABLED=true`, um `CLUSTER_NODE_ID` diferente, `CLUSTER_SELF_URL` com o IP LAN local e `CLUSTER_PEERS` com os IPs LAN dos outros computadores. Publique a porta do backend (`NODE_PORT`, padrão `8081`) entre os nós; mantenha a porta `8080` para o frontend. Use o mesmo `JWT_SECRET` e `CLUSTER_SYNC_SECRET` em todos os nós, e configure `FRONTEND_NODES` com os endereços LAN dos nós para o navegador monitorá-los. Cada computador mantém seu próprio PostgreSQL local.

### Stack Cluster 3 Nós (Raft + Quórum + Nginx LB)
```powershell
docker compose -f docker-compose.cluster-test.yml up --build -d
```
Acesse: `http://localhost:8080` (ou diretamente nos nós `:8081`, `:8082`, `:8083`).

### Criar Gerente Inicial
```powershell
.\criar-gerente.ps1
```
(No Linux: `./criar-gerente.sh`). O script detecta automaticamente `backend-1`, `app-1` ou `app`.

---

## 4. Boas Práticas para Windows e Pendrive

- **No Windows (Docker Desktop):** Evite rodar `docker compose up --build` diretamente de dentro de um pendrive FAT32/exFAT. Copie o projeto para o disco local (ex.: `C:\Projetos\Estoquefacil2.0`) ou use o WSL2 (`\\wsl$\...`). Se o cache antigo do BuildKit estiver corrompido:
  ```powershell
  docker builder prune -af
  $env:DOCKER_BUILDKIT = "0"
  docker compose build --no-cache
  ```
- **Em Pendrive / Linux Mint Live USB (modo pré-teste e instalação, sem nada instalado):**
  No modo Live, `/` roda em `overlayfs` e não há Docker, Java, PostgreSQL ou Nginx pré-instalados. Use o script automático [`scripts/run-live-mint.sh`](../scripts/run-live-mint.sh), que instala o necessário, trata partições FAT32/exFAT e sobe Frontend + 2 Backends + Load Balancer Nginx em `http://127.0.0.1:8080`:
  - **Modo recomendado sem Docker (menor uso de RAM e zero erro de `overlayfs`):**
    ```bash
    sudo bash scripts/run-live-mint.sh --mode native
    ```
  - **Modo com Docker (corrige automaticamente o erro de `overlayfs` usando loopback `ext4` ou driver `vfs`):**
    ```bash
    sudo bash scripts/run-live-mint.sh --mode docker
    ```
  - **Para encerrar tudo:**
    ```bash
    sudo bash scripts/stop-live-mint.sh
    ```
  - *Atenção:* Em sessão Live sem persistência, os dados em `/tmp` são perdidos ao reiniciar; para persistir o banco no modo native, informe `--pgdata /caminho/em/disco-ou-usb-ext4`.

---

## 5. Modo 100% Portátil (PC Bloqueado — Sem Docker, Sem Root/Admin e Sem Nenhuma Dependência Instalada)

Quando o PC de destino não tem Docker, Java, PostgreSQL, Nginx, Python, internet ou acesso de administrador/root (ou bloqueia PowerShell):

1. **Gere o pacote autocontido uma única vez** em uma máquina de build:
   - **Windows:** `.\build-portable-bundle.ps1` (gera `portable-dist-win/` com `runtime\jre21`, `runtime\pgsql`, `frontend/` e lançadores `.bat`).
   - **Linux:** `./scripts/build-portable-bundle.sh ./portable-dist --pgsql-dir /caminho/pgsql` (gera `portable-dist/` com `runtime/jre21`, `runtime/pgsql`, `frontend/` e lançadores `.sh`).
2. **Copie a pasta gerada para o pendrive** e execute no PC bloqueado:
   - **Windows (sem admin, sem PowerShell):** execute `iniciar-portatil.bat`, depois `criar-gerente-portatil.bat` e acesse `http://127.0.0.1:8080`. Para encerrar: `parar-portatil.bat`.
   - **Linux (sem `sudo`/`root`, sem `apt`, sem Docker/Nginx):**
     ```bash
     bash iniciar-portatil.sh
     bash criar-gerente-portatil.sh
     ```
     Acesse `http://127.0.0.1:8080`. Para encerrar: `bash parar-portatil.sh`.
3. **Como funciona sem Nginx/Docker:** o próprio runtime Java embarcado (`PortableLoadBalancer` via `--portable-lb`) sobe o Load Balancer na porta `8080`, servindo o `frontend/` separado e balanceando `/api/`, `/actuator/` e `/internal/` entre 2 backends (`127.0.0.1:8081` e `127.0.0.1:8082`) conectados ao PostgreSQL portátil (`127.0.0.1:5433`).
