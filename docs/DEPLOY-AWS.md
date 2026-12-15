# Deploy na AWS — EstoqueFacil

Este guia apresenta os dois caminhos recomendados para publicar o **EstoqueFacil** na AWS em instância única usando os arquivos já preparados neste repositório.

> **Precisa de alta disponibilidade com 3 instâncias EC2 (tolerância a queda de até 2 instâncias)?** Consulte o guia dedicado em [DEPLOY-AWS-CLUSTER.md](./DEPLOY-AWS-CLUSTER.md) com o arquivo `docker-compose.aws-cluster.yml`.

```mermaid
flowchart LR
    User["Usuário (Navegador)"] -->|HTTPS 443 / HTTP 80| Proxy["Caddy Proxy (EC2) ou App Runner"]
    Proxy -->|HTTP 8080 interno| App["EstoqueFacil (Spring Boot / Java 21)"]
    App -->|PostgreSQL 5432| DB["PostgreSQL 17 (Container EBS ou Amazon RDS)"]
```

---

## Opção 1: AWS EC2 + Docker Compose (Mais simples e econômica)

Ideal para começar rápido e aproveitar o **AWS Free Tier** (`t3.micro` ou `t2.micro` com Ubuntu 24.04 LTS).

### 1. Criar a instância EC2
1. No console da AWS, abra **EC2 → Launch instance**.
2. Escolha **Ubuntu Server 24.04 LTS**, tipo **t3.micro** (ou **t2.micro**).
3. Crie ou selecione um par de chaves (`.pem`) para acesso SSH.
4. Em **Network settings (Security Group)**, libere:
   - **SSH (22):** apenas para **Meu IP** (*My IP*)
   - **HTTP (80):** `0.0.0.0/0`
   - **HTTPS (443):** `0.0.0.0/0`
   - *Não exponha as portas `8080` nem `5432`.*
5. Em **Storage**, recomende **20 GB gp3** (para imagens Docker + volume do PostgreSQL).

### 2. Instalar Docker na EC2
Conecte via SSH na instância e execute:

```bash
sudo apt-get update
sudo apt-get install -y ca-certificates curl git
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker "$USER"
newgrp docker
```

### 3. Clonar o projeto e configurar o `.env`

```bash
git clone <URL-DO-SEU-REPOSITORIO-GITHUB>
cd EstoqueFacil
cp .env.example .env
nano .env
```

Preencha no `.env`:
- `DB_HOST=db`
- `DB_PORT=5432`
- `DB_NAME=estoquefacil`
- `DB_USER=estoquefacil`
- `DB_PASSWORD=<crie-uma-senha-forte>`
- `DB_SSL_MODE=prefer`
- `APP_DOMAIN=:80` (se acessar pelo IP público da EC2) **ou** `APP_DOMAIN=estoque.seudominio.com` (se apontar um domínio DNS para o IP da EC2 — o Caddy gera certificado HTTPS automaticamente via Let's Encrypt!)
- `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` (opcional, para envio de e-mails).
- `CLUSTER_ENABLED=false`

### 4. Subir a aplicação

```bash
docker compose -f docker-compose.aws.yml up --build -d
docker compose -f docker-compose.aws.yml ps
```

### 5. Criar o gerente inicial

```bash
chmod +x criar-gerente.sh
./criar-gerente.sh
```

Após criar o gerente:
1. Acesse `http://<IP-DA-EC2>/login` (ou `https://estoque.seudominio.com/login`).
2. Entre com o CPF e senha cadastrados.
3. No menu lateral, abra **Gerenciar Setores** e clique em **Criar Setores Padrão Automaticamente** (ou cadastre setores personalizados).

### Backup rápido do banco na EC2

```bash
docker compose -f docker-compose.aws.yml exec -T db \
  pg_dump -U "$DB_USER" "$DB_NAME" > backup_$(date +%F).sql
```

---

## Opção 2: AWS App Runner + Amazon ECR + Amazon RDS (Totalmente gerenciado)

Ideal para produção sem precisar administrar servidor Linux ou certificados SSL.

### 1. Criar o banco PostgreSQL no Amazon RDS
1. No console da AWS, abra **RDS → Create database → PostgreSQL 17**.
2. Escolha o template **Free tier** (`db.t4g.micro` / `db.t3.micro`).
3. Defina o nome do banco inicial como `estoquefacil`, usuário e senha forte.
4. Anote o **Endpoint** gerado pelo RDS (ex.: `estoquefacil.xxxxxx.us-east-1.rds.amazonaws.com`).

### 2. Enviar a imagem Docker para o Amazon ECR
Na sua máquina (com AWS CLI e Docker instalados):

```bash
aws ecr create-repository --repository-name estoquefacil --region us-east-1
aws ecr get-login-password --region us-east-1 | docker login --username AWS --password-stdin <ACCOUNT_ID>.dkr.ecr.us-east-1.amazonaws.com
docker build -t estoquefacil:latest .
docker tag estoquefacil:latest <ACCOUNT_ID>.dkr.ecr.us-east-1.amazonaws.com/estoquefacil:latest
docker push <ACCOUNT_ID>.dkr.ecr.us-east-1.amazonaws.com/estoquefacil:latest
```

### 3. Criar o serviço no AWS App Runner
1. Abra **App Runner → Create service → Container registry (Amazon ECR)**.
2. Selecione a imagem `estoquefacil:latest`.
3. Configure:
   - **Port:** `8080`
   - **Health check path:** `/actuator/health`
   - **Variáveis de ambiente:**
     - `SPRING_DOCKER_COMPOSE_ENABLED=false`
     - `CLUSTER_ENABLED=false`
     - `DB_HOST=<endpoint-do-rds>`
     - `DB_PORT=5432`
     - `DB_NAME=estoquefacil`
     - `DB_USER=<usuario-do-rds>`
     - `DB_PASSWORD=<senha-do-rds>`
     - `DB_SSL_MODE=require`
     - `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` (se usar e-mail)
4. Caso o RDS esteja em VPC privada, associe um **VPC Connector** no App Runner e libere a porta `5432` no Security Group do RDS apenas para o Security Group do VPC Connector.

### 4. Criar o gerente inicial no RDS
Com o RDS acessível (ou via bastion/túnel SSH), configure `DB_HOST`, `DB_USER`, `DB_PASSWORD` e `DB_SSL_MODE=require` no ambiente local e execute:

```powershell
.\criar-gerente.ps1 -Modo Local
```
(ou `./criar-gerente.sh --modo local` em Linux/macOS).
