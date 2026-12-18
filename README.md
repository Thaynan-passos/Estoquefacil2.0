<div align="center">

# 📦 EstoqueFácil 2.0

**Sistema Distribuído de Gerenciamento de Estoque**  
Alta disponibilidade com **IP Virtual (Keepalived VRRP)**, **Load Balancer Nginx**, **Consenso Raft + Quórum** e **Sincronização Multi-Master em PostgreSQL 17**.

[![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0.6-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-336791?logo=postgresql&logoColor=white)](https://www.postgresql.org/)
[![Nginx](https://img.shields.io/badge/Nginx-Load%20Balancer-009639?logo=nginx&logoColor=white)](https://nginx.org/)
[![Keepalived](https://img.shields.io/badge/Keepalived-VRRP%20VIP-1E3A8A)](https://www.keepalived.org/)
[![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker&logoColor=white)](https://www.docker.com/)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](./LICENSE)

[Funcionalidades](#-funcionalidades) •
[Arquitetura](#-arquitetura-distribuída) •
[Execução Rápida](#-modo-1-execução-local-máquina-única) •
[Cluster N Máquinas](#-modo-2-cluster-distribuído-em-3-ou-n-máquinas-com-vip) •
[Comandos Úteis](#-comandos-úteis)

</div>

---

## 📋 Funcionalidades

| Módulo | Recursos Principais |
|---|---|
| **📊 Dashboard** | Indicadores em tempo real por perfil (`GERENTE`, `ALMOXARIFADO`, `FINANCEIRO`) e atividades recentes |
| **📦 Produtos & Lotes** | Cadastro de produtos, classificação (`CONSUMO`, `LIMPEZA`, `REPARO`), controle de lotes e validade |
| **📝 Requisições** | Solicitação de materiais, aprovação/rejeição gerencial e código único de retirada (`RET-XXXXXX`) |
| **🔄 Movimentação & Inventário** | Registro de entradas de fornecedores, saídas para setores e auditoria/reconciliação física |
| **🏢 Fornecedores, Setores & Equipe** | Gestão de fornecedores (CNPJ), setores com endereço completo e funcionários com controle de status |
| **📄 Relatórios Financeiros** | Consolidação de entradas/saídas por período e exportação em **PDF** (OpenPDF) |
| **🛡️ Alta Disponibilidade** | Load Balancer Nginx separado do frontend/backend, eleição de líder Raft, quórum `(N/2)+1` e ressincronização automática |

---

## 🏗️ Arquitetura Distribuída

O sistema separa **Frontend**, **Backend**, **Banco de Dados**, **Load Balancer (Nginx)** e **IP Virtual (Keepalived VRRP)** em containers independentes, permitindo escalar horizontalmente de **3 até N máquinas**:

```mermaid
flowchart TB
    Client["🖥️ Navegador / Usuários<br/>http://192.168.0.100:8080 (VIP)"] --> VIP["🌐 IP Virtual Compartilhado<br/>Keepalived VRRP (Failover ~2s)"]
    VIP --> LB["⚖️ Nginx Load Balancer (:8080)<br/>least_conn + failover automático"]

    LB -->|"/* (arquivos estáticos)"| FE["🎨 Frontend SPA (:80)<br/>frontend-net"]
    LB -->|"/api/*  /actuator/*  /internal/*"| N1["⚙️ Máquina 1 (app :8081)<br/>NODE-01"]
    LB -->|"/api/*  /actuator/*  /internal/*"| N2["⚙️ Máquina 2 (app :8081)<br/>NODE-02"]
    LB -->|"/api/*  /actuator/*  /internal/*"| NN["⚙️ Máquina N (app :8081)<br/>NODE-0N"]

    N1 <-->|"Raft + Sync P2P<br/>Quórum (N/2)+1"| N2
    N2 <-->|"Raft + Sync P2P<br/>Quórum (N/2)+1"| NN
    N1 <-->|"Raft + Sync P2P"| NN

    N1 --> DB1[("🐘 PostgreSQL 17<br/>Nó 1")]
    N2 --> DB2[("🐘 PostgreSQL 17<br/>Nó 2")]
    NN --> DBN[("🐘 PostgreSQL 17<br/>Nó N")]
```

> [!NOTE]
> - **Tolerância a falhas:** se uma máquina cair, o **VIP** migra automaticamente para outra máquina saudável e o **Nginx** redireciona o tráfego para os nós ativos.
> - **Recuperação automática:** ao religar a máquina que caiu, o serviço `ClusterSyncService` puxa em paralelo todos os eventos (`sync_event`) perdidos enquanto esteve fora, deixando todos os bancos idênticos.

---

## 🛠️ Stack Tecnológica

| Camada | Tecnologia | Função |
|---|---|---|
| **Backend** | Java 21 + Spring Boot 4.0.6 | API REST (`/api/v1/**`), MVC Thymeleaf, Raft & Sync P2P |
| **Segurança** | Spring Security + JWT (HMAC-SHA256) + BCrypt | Autenticação stateless para SPA, sessões por aba e token de cluster |
| **Banco & Migrações** | PostgreSQL 17 + Flyway + Hibernate | Persistência relacional com versionamento automático de schema |
| **Frontend** | SPA HTML/CSS/JS + Templates Thymeleaf | Interface unificada desacoplada do backend |
| **Balanceamento & VIP** | Nginx 1.27 Alpine + Keepalived (Alpine) | Proxy reverso com failover e IP Virtual VRRP na LAN |

---

## 📁 Estrutura do Projeto

```text
Estoquefacil2.0/
├── .github/workflows/           # Pipelines CI (testes Maven e build Docker Compose)
├── certs/                       # Certificados CA customizados (.crt / .pem) para build corporativo
├── frontend/                    # SPA independente (Dockerfile Nginx + config.json dinâmico)
├── nginx/                       # Load Balancer Nginx dedicado (upstreams dinâmicos + /lb-health)
├── vip/                         # Keepalived VRRP para IP Virtual compartilhado entre N máquinas
├── src/
│   ├── main/
│   │   ├── java/.../
│   │   │   ├── cluster/         # Motor Raft, Quórum, Replicação semi-síncrona e Sync P2P
│   │   │   ├── controller/      # Controllers MVC e REST API (/api/v1/**)
│   │   │   ├── model/           # Entidades JPA
│   │   │   ├── repository/      # Repositórios Spring Data JPA
│   │   │   ├── security/        # Filtro e serviço JWT stateless
│   │   │   ├── service/         # Regras de negócio
│   │   │   └── utils/           # Segurança, Flyway e CLI inicial (InitialManagerCliRunner)
│   │   └── resources/
│   │       ├── db/migration/    # Scripts Flyway (V1, V2, V3)
│   │       ├── static/css/      # Folhas de estilo das telas
│   │       └── templates/       # Views Thymeleaf
│   └── test/                    # Testes unitários e de integração
├── .env.example                 # Modelo de variáveis de ambiente
├── Dockerfile                   # Build multi-stage do backend Java 21
├── docker-compose.yml           # Stack máquina única (DB + 2 Backends + Frontend + Nginx LB)
├── docker-compose.node.yml      # Stack distribuída por máquina (DB + App + Frontend + Nginx LB + VIP)
├── mvnw / mvnw.cmd              # Maven Wrapper
└── pom.xml                      # Dependências e build Maven
```

---

## 🚀 Passo a Passo de Execução

### Pré-requisitos
- **Docker Engine** / **Docker Desktop** com **Docker Compose v2** (`docker compose version`)
- *(Opcional para rodar sem Docker)* **Java 21+** e **PostgreSQL 17+**

---

### 🟢 Modo 1: Execução Local (Máquina Única)

Este modo sobe **1 PostgreSQL**, **2 instâncias do Backend** (`backend-1` e `backend-2`), **1 Frontend** e o **Load Balancer Nginx** na porta `8080`.

#### Passo 1 — Clonar o repositório
```bash
git clone https://github.com/Thaynan-passos/Estoquefacil2.0.git
cd EstoqueFacil2.0
```

#### Passo 2 — (Opcional) Configurar o `.env`
O `docker-compose.yml` já possui valores padrão seguros e funciona mesmo sem `.env`. Caso queira personalizar senhas, porta ou SMTP:
```bash
cp .env.example .env
```

#### Passo 3 — Subir todos os containers
```bash
docker compose up --build -d
```

Aguarde os healthchecks ficarem `healthy` (`docker compose ps`).

#### Passo 4 — Criar o Gerente Inicial
Execute o runner oficial dentro do container `backend-1` informando os dados do primeiro gerente:
```bash
docker compose exec -T \
  -e MANAGER_NAME="Administrador" \
  -e MANAGER_CPF="12345678909" \
  -e MANAGER_EMAIL="gerente@empresa.com" \
  -e MANAGER_PASSWORD="Senha@123" \
  -e MANAGER_PHONE="81999999999" \
  -e MANAGER_CEP="50000000" \
  -e MANAGER_STREET="Rua Principal" \
  -e MANAGER_NUMBER="100" \
  -e MANAGER_NEIGHBORHOOD="Centro" \
  -e MANAGER_CITY="Recife" \
  -e MANAGER_STATE="PE" \
  backend-1 java -jar /app/app.jar \
  --spring.main.web-application-type=none \
  --spring.docker.compose.enabled=false \
  --cluster.enabled=false \
  --app.cli.create-manager=true
```
> [!TIP]
> **Regras da senha:** 8 a 14 caracteres, contendo letra maiúscula, minúscula, número e símbolo (`#?!@$%^&*-`).

#### Passo 5 — Acessar o sistema
Abra **`http://localhost:8080`** no navegador, faça login com o CPF e senha criados e cadastre os setores iniciais em **Setores** (há um botão para gerar os setores padrão com 1 clique).

---

### 🌐 Modo 2: Cluster Distribuído em 3 (ou N) Máquinas com VIP

Use o arquivo `docker-compose.node.yml` em cada máquina física/VM da rede LAN. Cada máquina mantém seu próprio PostgreSQL e replica transações via Raft/Quórum com as demais.

#### Passo 1 — Configurar o `.env` em cada máquina

Exemplo para **3 máquinas** (`192.168.0.11`, `192.168.0.12`, `192.168.0.13`) compartilhando o **IP Virtual `192.168.0.100`**:

<details open>
<summary><strong>Máquina 1 — <code>192.168.0.11</code> (NODE-01)</strong></summary>

```env
DB_PASSWORD=senha-forte-banco
CLUSTER_ENABLED=true
CLUSTER_NODE_ID=1
CLUSTER_TOTAL_NODES=3
NODE_IP=192.168.0.11
NODE_API_PORT=8081
CLUSTER_PEERS=http://192.168.0.12:8081,http://192.168.0.13:8081
LB_BACKEND_SERVERS=192.168.0.11:8081,192.168.0.12:8081,192.168.0.13:8081
CLUSTER_SYNC_SECRET=chave-secreta-identica-nos-3-nos
CLUSTER_SEED_ENABLED=true

VIP_ADDRESS=192.168.0.100/24
VIP_INTERFACE=auto
VIP_ROUTER_ID=51
VIP_PASSWORD=efvip123
VIP_UNICAST_PEERS=192.168.0.12,192.168.0.13
```

</details>

<details>
<summary><strong>Máquina 2 — <code>192.168.0.12</code> (NODE-02)</strong></summary>

```env
DB_PASSWORD=senha-forte-banco
CLUSTER_ENABLED=true
CLUSTER_NODE_ID=2
CLUSTER_TOTAL_NODES=3
NODE_IP=192.168.0.12
NODE_API_PORT=8081
CLUSTER_PEERS=http://192.168.0.11:8081,http://192.168.0.13:8081
LB_BACKEND_SERVERS=192.168.0.11:8081,192.168.0.12:8081,192.168.0.13:8081
CLUSTER_SYNC_SECRET=chave-secreta-identica-nos-3-nos
CLUSTER_SEED_ENABLED=false

VIP_ADDRESS=192.168.0.100/24
VIP_INTERFACE=auto
VIP_ROUTER_ID=51
VIP_PASSWORD=efvip123
VIP_UNICAST_PEERS=192.168.0.11,192.168.0.13
```

</details>

<details>
<summary><strong>Máquina 3 — <code>192.168.0.13</code> (NODE-03)</strong></summary>

```env
DB_PASSWORD=senha-forte-banco
CLUSTER_ENABLED=true
CLUSTER_NODE_ID=3
CLUSTER_TOTAL_NODES=3
NODE_IP=192.168.0.13
NODE_API_PORT=8081
CLUSTER_PEERS=http://192.168.0.11:8081,http://192.168.0.12:8081
LB_BACKEND_SERVERS=192.168.0.11:8081,192.168.0.12:8081,192.168.0.13:8081
CLUSTER_SYNC_SECRET=chave-secreta-identica-nos-3-nos
CLUSTER_SEED_ENABLED=false

VIP_ADDRESS=192.168.0.100/24
VIP_INTERFACE=auto
VIP_ROUTER_ID=51
VIP_PASSWORD=efvip123
VIP_UNICAST_PEERS=192.168.0.11,192.168.0.12
```

</details>

#### Passo 2 — Liberar portas na LAN e subir as máquinas
Garanta que as portas TCP **`8080`** (Nginx LB), **`8081`** (Backend/Raft) e o protocolo **VRRP (`ip protocol 112` ou tráfego unicast entre os nós)** estejam liberados no firewall entre as máquinas.

- **Em servidores/VMs Linux (com IP Virtual VRRP ativo):**
  ```bash
  docker compose -f docker-compose.node.yml --profile vip up --build -d
  ```
- **No Docker Desktop (Windows/macOS, sem `network_mode: host` VRRP):**
  ```bash
  docker compose -f docker-compose.node.yml up --build -d
  ```

#### Passo 3 — Criar o Gerente Inicial (apenas na Máquina 1)
Execute o mesmo comando CLI de criação do gerente trocando `backend-1` por `app` (e com `-f docker-compose.node.yml`). A replicação sincroniza o usuário automaticamente para as demais máquinas.

#### Passo 4 — Acessar e testar tolerância a falhas
1. Acesse pelo **IP Virtual**: **`http://192.168.0.100:8080`** (ou diretamente pelo `:8080` de qualquer máquina).
2. Cadastre um produto ou lote e confirme que ele aparece imediatamente em todas as máquinas.
3. **Derrube uma máquina** (`docker compose -f docker-compose.node.yml down` na Máquina 1 ou 2): o sistema continua operando normalmente via VIP e quórum `2/3`.
4. Cadastre novos registros enquanto a máquina está fora.
5. **Religue a máquina** (`up -d`): ela puxará automaticamente os registros pendentes via `ClusterSyncService` em poucos segundos.

> [!IMPORTANT]
> **Para escalar para N máquinas:** defina `CLUSTER_TOTAL_NODES=N`, atribua `CLUSTER_NODE_ID=1..N` em cada máquina e atualize `CLUSTER_PEERS`, `LB_BACKEND_SERVERS` e `VIP_UNICAST_PEERS` com os IPs dos nós.

---

### 💻 Modo 3: Desenvolvimento Local via Maven (Sem Docker)

Com **Java 21+** e **PostgreSQL** local configurados no `.env` (`DB_HOST=localhost`):

```bash
# Rodar testes unitários (sem Testcontainers/Docker)
./mvnw test "-Dtest=!ClusterSyncIntegrationTest,!EstoqueFacilApplicationTests"

# Iniciar a aplicação localmente
./mvnw spring-boot:run
```
*(No Windows PowerShell/CMD, substitua `./mvnw` por `.\mvnw.cmd`.)*

---

## 🔐 Perfis de Acesso & Segurança

| Cargo | Permissões no Sistema |
|---|---|
| **GERENTE** | Acesso total: dashboard, análise/aprovação de requisições, fornecedores, funcionários, setores e relatórios PDF |
| **ALMOXARIFADO** | Controle de estoque: produtos, lotes, entradas, saídas, inventário e confirmação de retiradas por código |
| **FINANCEIRO** | Solicitação de materiais, acompanhamento e histórico das próprias requisições |

- **Autenticação dupla:** API REST stateless com **JWT (HMAC-SHA256)** para a SPA em `frontend/` e **Spring Security** com proteção **CSRF** por aba nas rotas Thymeleaf.
- **Proteção interna do cluster:** endpoints `/internal/**` exigem o header `X-Cluster-Token` validado em tempo constante (`MessageDigest.isEqual`).
- **Senhas:** armazenadas exclusivamente com hash **BCrypt**.

---

## 🧰 Comandos Úteis

```bash
# Ver status e healthcheck dos serviços
docker compose ps

# Acompanhar logs do Load Balancer e dos backends
docker compose logs -f nginx-lb backend-1 backend-2

# Testar o balanceamento Nginx (observe o cabeçalho X-Upstream-Addr alternando)
curl -I http://localhost:8080/actuator/health

# Verificar saúde do Load Balancer Nginx
curl http://localhost:8080/lb-health

# Parar containers mantendo os dados do PostgreSQL
docker compose down

# Parar containers e apagar volumes do banco
docker compose down -v
```

---

## 👥 Autores & Licença

Projeto acadêmico desenvolvido para **Análise e Projeto de Sistemas (APS)** — Curso de **Análise e Desenvolvimento de Sistemas (ADS)** no **Instituto Federal de Pernambuco (IFPE — Campus Paulista)**.

- **Gabriel Veríssimo** — [@GabVr](https://github.com/GabVr)
- **Thaynan Passos** — [@Thaynan-passos](https://github.com/Thaynan-passos)

Distribuído sob a licença [Apache 2.0](./LICENSE).
