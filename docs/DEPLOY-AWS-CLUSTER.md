# Deploy em Cluster Multi-Master na AWS (3 EC2 + ALB) — EstoqueFacil

Este guia mostra como executar o **EstoqueFacil** em **3 instâncias EC2 em Availability Zones (AZs) diferentes** na AWS, utilizando o motor **Cluster Multi-Master Peer-to-Peer** nativo da aplicação com um **Application Load Balancer (ALB)** na frente.

**Garantia principal:** se **2 das 3 instâncias EC2 caírem** (ou se 2 AZs ficarem indisponíveis), a **1 instância restante continua online e salvando todas as alterações** no seu PostgreSQL local (volume EBS). Quando as outras 2 instâncias voltarem, todos os dados são sincronizados automaticamente em poucos segundos.

---

## Arquitetura

```mermaid
flowchart TB
    User["Usuário (HTTPS 443)"] --> ALB["Application Load Balancer (ALB)\n• HTTPS via ACM\n• Health Check: /actuator/health\n• Sticky Sessions: ON\n• Bloqueia /internal/sync/* (403)"]

    ALB -->|HTTP :8080| EC1["EC2 #1 (AZ-a | nodeId=1)\nApp + PostgreSQL 17 (EBS)"]
    ALB -->|HTTP :8080| EC2["EC2 #2 (AZ-b | nodeId=2)\nApp + PostgreSQL 17 (EBS)"]
    ALB -->|HTTP :8080| EC3["EC2 #3 (AZ-c | nodeId=3)\nApp + PostgreSQL 17 (EBS)"]

    EC1 <-->|"VPC Privada :8080\nX-Cluster-Token"| EC2
    EC2 <-->|"VPC Privada :8080\nX-Cluster-Token"| EC3
    EC1 <-->|"VPC Privada :8080\nX-Cluster-Token"| EC3
```

---

## Passo 1: Criar os Security Groups na VPC

No console da AWS, abra **EC2 → Security Groups** e crie **2 Security Groups** na mesma VPC:

### 1.1 `sg-estoquefacil-alb` (para o Load Balancer)
- **Inbound rules:**
  - `HTTP (80)` — origem `0.0.0.0/0` (para redirecionar para HTTPS)
  - `HTTPS (443)` — origem `0.0.0.0/0`
- **Outbound rules:** padrão (todo o tráfego).

### 1.2 `sg-estoquefacil-cluster` (para as 3 instâncias EC2)
- **Inbound rules:**
  - `Custom TCP (8080)` — origem: **`sg-estoquefacil-alb`** *(tráfego dos usuários via ALB)*
  - `Custom TCP (8080)` — origem: **`sg-estoquefacil-cluster`** *(auto-referência: sincronização P2P entre as 3 EC2 na rede privada)*
  - `SSH (22)` — origem: **Meu IP** *(se for conectar pelo navegador via **EC2 Instance Connect**, adicione também o bloco oficial da região, ex.: `18.206.107.24/29` em `us-east-1`; ou use AWS Systems Manager Session Manager sem abrir a porta 22)*
- **Importante:** **não** exponha a porta `5432` (PostgreSQL) nem libere a porta `8080` para `0.0.0.0/0`.

---

## Passo 2: Criar as 3 Instâncias EC2 em 3 AZs Diferentes

Crie 3 instâncias em **EC2 → Launch instance** com as configurações abaixo:

| Instância | Subnet / Availability Zone | `CLUSTER_NODE_ID` | `CLUSTER_SEED_ENABLED` |
| :--- | :--- | :---: | :---: |
| `estoquefacil-no-1` | Subnet na **AZ-a** (ex.: `us-east-1a`) | `1` | `true` |
| `estoquefacil-no-2` | Subnet na **AZ-b** (ex.: `us-east-1b`) | `2` | `false` |
| `estoquefacil-no-3` | Subnet na **AZ-c** (ex.: `us-east-1c`) | `3` | `false` |

> **Atenção sobre Subnet Pública vs. Privada:**
> - **Caminho mais econômico (recomendado para orçamento reduzido):** coloque as 3 EC2 em **subnets públicas** (com IP público apenas para saída de `apt-get`, `git clone` e Docker Hub) e mantenha o **`sg-estoquefacil-cluster` fechado para `0.0.0.0/0`** na porta `8080` (aceitando tráfego somente do ALB e do próprio cluster).
> - **Subnet privada:** use apenas se a VPC tiver um **NAT Gateway** (~USD 32/mês + tráfego) ou **VPC Endpoints** configurados; sem isso, as instâncias não conseguirão baixar pacotes nem imagens Docker.

- **SO:** Ubuntu Server 24.04 LTS.
- **Tipo de instância:**
  - **Recomendado:** `t3.small` (2 GB RAM) — roda Java 21 + PostgreSQL 17 com folga.
  - **Alternativa econômica (Free Tier):** `t3.micro` (1 GB RAM) — **configure 2 GB de swap** (Passo 3) e defina `JAVA_OPTS=-Xmx512m` no `.env`.
- **Storage:** **20 GB gp3** em cada EC2.
- **Security Group:** selecione `sg-estoquefacil-cluster` nas 3 instâncias.

Após criar as 3 instâncias, anote o **Private IPv4 address** de cada uma (exemplo usado neste guia):
- **EC2 #1:** `10.0.1.11`
- **EC2 #2:** `10.0.2.12`
- **EC2 #3:** `10.0.3.13`

---

## Passo 3: Instalar Docker (e Swap se usar `t3.micro`) nas 3 EC2

Conecte via SSH em cada uma das 3 instâncias e execute:

```bash
sudo apt-get update
sudo apt-get install -y ca-certificates curl git
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker "$USER"
newgrp docker
```

*(Opcional — obrigatório apenas se usar `t3.micro` com 1 GB de RAM)* Criar arquivo de swap de 2 GB:

```bash
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

### Verificar sincronização de relógio (AWS Time Sync / NTP)
Como a resolução de conflitos (*Last-Write-Wins*) utiliza o timestamp de gravação (`occurred_at`), confirme que o relógio está sincronizado nas 3 EC2 (o Ubuntu na AWS já usa o **AWS Time Sync Service** `169.254.169.123` via `chrony`):

```bash
timedatectl status
# Garanta que "System clock synchronized: yes" esteja ativo
```

Clone o repositório nas 3 instâncias:

```bash
git clone <URL-DO-SEU-REPOSITORIO-GITHUB>
cd EstoqueFacil
cp .env.example .env
```

---

## Passo 4: Configurar o `.env` em cada EC2

Primeiro, gere uma chave secreta forte (execute uma vez em qualquer máquina) e use **exatamente a mesma chave** nas 3 instâncias:

```bash
openssl rand -hex 32
```

Use também a mesma senha forte em `DB_PASSWORD` nas 3 instâncias. Substitua os IPs privados de exemplo pelos **IPs privados reais** da sua VPC (rode `hostname -I` em cada EC2 — normalmente começa com `172.31.x.x` ou `10.x.x.x`). **Nunca use o IP público em `CLUSTER_PEERS`**, pois a regra do Security Group só funciona na rede privada e o IP público muda ao fazer `Stop`/`Start`.

> **Dica para produção (Route 53 Private Hosted Zone):** Parar e iniciar (`Stop`/`Start`) uma EC2 mantém o IP privado, mas **destruir (`Terminate`) e recriar** gera um IP novo e exige editar o `.env` das outras duas máquinas. Para evitar isso, crie uma **Private Hosted Zone** no Route 53 (ex.: `estoque.internal`) com registros A `no1.estoque.internal`, `no2.estoque.internal` e `no3.estoque.internal` e use esses nomes em `CLUSTER_PEERS`.

### EC2 #1 (`10.0.1.11`)
```env
DB_HOST=db
DB_PORT=5432
DB_NAME=estoquefacil
DB_USER=estoquefacil
DB_PASSWORD=<SENHA_FORTE_DO_BANCO>
DB_SSL_MODE=prefer
PORT=8080
# Descomente a linha abaixo apenas se usar t3.micro (1 GB RAM):
# JAVA_OPTS=-Xmx512m

CLUSTER_ENABLED=true
CLUSTER_NODE_ID=1
CLUSTER_TOTAL_NODES=3
CLUSTER_PEERS=http://10.0.2.12:8080,http://10.0.3.13:8080
CLUSTER_SYNC_SECRET=<CHAVE_SECRETA_IDENTICA_NAS_3_EC2>
CLUSTER_SEED_ENABLED=true
CLUSTER_SYNC_INTERVAL_MS=3000
CLUSTER_HTTP_TIMEOUT_MS=2000
CLUSTER_BATCH_SIZE=200
```

### EC2 #2 (`10.0.2.12`)
```env
DB_HOST=db
DB_PORT=5432
DB_NAME=estoquefacil
DB_USER=estoquefacil
DB_PASSWORD=<SENHA_FORTE_DO_BANCO>
DB_SSL_MODE=prefer
PORT=8080
# JAVA_OPTS=-Xmx512m

CLUSTER_ENABLED=true
CLUSTER_NODE_ID=2
CLUSTER_TOTAL_NODES=3
CLUSTER_PEERS=http://10.0.1.11:8080,http://10.0.3.13:8080
CLUSTER_SYNC_SECRET=<CHAVE_SECRETA_IDENTICA_NAS_3_EC2>
CLUSTER_SEED_ENABLED=false
CLUSTER_SYNC_INTERVAL_MS=3000
CLUSTER_HTTP_TIMEOUT_MS=2000
CLUSTER_BATCH_SIZE=200
```

### EC2 #3 (`10.0.3.13`)
```env
DB_HOST=db
DB_PORT=5432
DB_NAME=estoquefacil
DB_USER=estoquefacil
DB_PASSWORD=<SENHA_FORTE_DO_BANCO>
DB_SSL_MODE=prefer
PORT=8080
# JAVA_OPTS=-Xmx512m

CLUSTER_ENABLED=true
CLUSTER_NODE_ID=3
CLUSTER_TOTAL_NODES=3
CLUSTER_PEERS=http://10.0.1.11:8080,http://10.0.2.12:8080
CLUSTER_SYNC_SECRET=<CHAVE_SECRETA_IDENTICA_NAS_3_EC2>
CLUSTER_SEED_ENABLED=false
CLUSTER_SYNC_INTERVAL_MS=3000
CLUSTER_HTTP_TIMEOUT_MS=2000
CLUSTER_BATCH_SIZE=200
```

---

## Passo 5: Subir o Cluster nas 3 EC2

Em **cada uma** das 3 instâncias, execute:

```bash
docker compose -f docker-compose.aws-cluster.yml up --build -d
docker compose -f docker-compose.aws-cluster.yml ps
```

> **Dica de performance (evitar compilar 3 vezes):** Rodar `--build` nas 3 EC2 compila o projeto Java/Maven em cada máquina (mais lento em `t3.micro`). Para deploys frequentes em produção, faça o build uma única vez e publique a imagem no **Amazon ECR** (como no [DEPLOY-AWS.md](./DEPLOY-AWS.md#2-enviar-a-imagem-docker-para-o-amazon-ecr)); nas EC2, basta apontar `image:` para o ECR e executar `docker compose -f docker-compose.aws-cluster.yml pull && docker compose -f docker-compose.aws-cluster.yml up -d`.

Verifique o health check local em cada EC2:

```bash
curl -s http://127.0.0.1:8080/actuator/health
```

O retorno esperado é `{"groups":["liveness","readiness"],"status":"UP"}`.

Para confirmar que a EC2 #1 consegue se comunicar com os outros 2 nós pela rede privada da VPC, execute na EC2 #1:

```bash
curl -s -H "X-Cluster-Token: <SEU_CLUSTER_SYNC_SECRET>" http://<IP_PRIVADO_NO_2>:8080/internal/sync/ping; echo ""
curl -s -H "X-Cluster-Token: <SEU_CLUSTER_SYNC_SECRET>" http://<IP_PRIVADO_NO_3>:8080/internal/sync/ping; echo ""
```

Ambos devem responder `{"nodeId":2,"status":"OK","totalNodes":3}` e `{"nodeId":3,"status":"OK","totalNodes":3}`.

---

## Passo 6: Criar o Gerente Inicial (Apenas na EC2 #1)

Execute **somente na EC2 #1**:

```bash
chmod +x criar-gerente.sh
./criar-gerente.sh --compose-file docker-compose.aws-cluster.yml
```

> **Nota sobre memória em `t3.micro` e finalização do comando:** O script abre temporariamente uma segunda JVM CLI (`-Xmx256m`) dentro do container enquanto a aplicação e o PostgreSQL estão ativos (em `t3.micro`, garanta que o swap de 2 GB do Passo 3 foi criado antes). Após exibir `Gerente inicial criado com sucesso!`, o processo pode permanecer aberto por causa da thread de agendamento do Spring — basta pressionar **`Ctrl + C`** para voltar ao prompt (o gerente já estará salvo e replicado).

Em ~3 segundos, o gerente criado na EC2 #1 será replicado automaticamente para as EC2 #2 e #3. Em seguida, faça login pelo endereço do ALB e crie os setores em **Gerenciar Setores** (`/gerenciar-setores`).

---

## Passo 7: Configurar o Application Load Balancer (ALB)

### 7.1 Criar o Target Group
Em **EC2 → Target Groups → Create target group**:
- **Target type:** `Instances`
- **Protocol / Port:** `HTTP` / `8080`
- **Health check path:** `/actuator/health`
- **Health check settings:**
  - *Healthy threshold:* `2`
  - *Unhealthy threshold:* `2`
  - *Timeout:* `5` segundos
  - *Interval:* `15` segundos
  - *Success codes:* `200`
- **Register targets:** adicione as 3 instâncias (`estoquefacil-no-1`, `estoquefacil-no-2`, `estoquefacil-no-3`) na porta `8080`.
- **Ativar Sticky Sessions / Perdurabilidade (OBRIGATÓRIO):**
  - Após criar o Target Group, abra a aba **Attributes (Atributos) → Edit (Editar)**.
  - Ative **Stickiness (Perdurabilidade)** → tipo **Load balancer generated cookie (Cookie gerado pelo load balancer)** (`AWSALB`), duração sugerida: `1 hour` (`1 hora`).
  - *Motivo:* a autenticação e proteção CSRF do Spring Security ficam na sessão HTTP do servidor. Sem *Sticky Sessions*, o usuário perde a sessão ao alternar entre nós.

### 7.2 Criar o Application Load Balancer
Em **EC2 → Load Balancers → Create load balancer → Application Load Balancer**:
- **Scheme:** `Internet-facing`
- **Network mapping:** selecione a VPC e marque exatamente as **3 Availability Zones** onde suas EC2 foram criadas (ex.: `us-east-1a`, `us-east-1b` e `us-east-1d`).
- **Security Group:** remova o `default` e selecione `sg-estoquefacil-alb`.
- **Listeners:**
  - **HTTPS :443** (recomendado com domínio próprio + certificado gratuito no **AWS Certificate Manager**) encaminhando para o Target Group criado, e **HTTP :80** redirecionando para `HTTPS :443`.
  - *(Se ainda não tiver domínio próprio para testes, use **HTTP :80** encaminhando direto para o Target Group. Atenção: ao testar apenas em `HTTP :80`, navegadores como o **Brave** podem tentar forçar `HTTPS :443` automaticamente e causar `ERR_TIMED_OUT` — desative o upgrade automático para HTTPS ou acesse explicitamente `http://<DNS-DO-ALB>/login`.)*

### 7.3 Bloquear `/internal/sync/*` no ALB (Segurança)
No listener principal do ALB (`HTTPS :443` ou `HTTP :80`), vá em **Manage rules → Add rule**:
- **Priority:** `1` (antes da regra padrão)
- **Condition:** *Path* is `/internal/sync/*`
- **Action:** *Return fixed response* → Status code `403`, Content-Type `application/json`, Body `{"erro":"Acesso negado"}`.

Assim, o endpoint de replicação só pode ser acessado diretamente entre as EC2 pela rede privada da VPC.

---

## Passo 8: Testar Queda de 2 Instâncias

1. Acesse a aplicação pela URL do ALB, faça login como gerente e confira `GET /api/cluster/status` (deve mostrar os 2 pares como `"online": true`).
2. No console da AWS, **pare (Stop)** `estoquefacil-no-2` e `estoquefacil-no-3`.
3. Aguarde ~30 segundos (tempo de detecção do Health Check do ALB).
4. Continue usando o sistema normalmente pela mesma URL do ALB:
   - Se a sua sessão anterior estava na EC2 #2 ou #3, o ALB redireciona para a EC2 #1 e basta fazer login novamente.
   - Cadastre produtos, lotes ou movimentações normalmente — todas as alterações ficam salvas no PostgreSQL/EBS da EC2 #1.
   - `GET /actuator/health` na EC2 #1 continuará retornando `UP` (`"mode": "DEGRADED_STANDALONE"`).
5. **Inicie (Start)** novamente `estoquefacil-no-2` e `estoquefacil-no-3`.
6. Assim que subirem (~30–40 segundos), os dados gravados durante a queda serão replicados automaticamente para as 2 instâncias restauradas e ambos os pares voltarão para `"online": true` em `GET /api/cluster/status`.
7. **Conferência direta no PostgreSQL da `no-2` e `no-3` (opcional):**
   ```bash
   docker exec -it estoquefacil-db psql -U estoquefacil -d estoquefacil -c "SELECT id_funcionario, nome, cpf, email, cargo, ativo FROM funcionario ORDER BY id_funcionario;"
   docker exec -it estoquefacil-db psql -U estoquefacil -d estoquefacil -c "SELECT * FROM sync_node_cursor;"
   ```

---

## Passo 9: Backups e Auditoria

- **Snapshots de EBS:** configure um plano diário no **AWS Backup** para os volumes EBS das 3 EC2. Em caso de destruição total de uma EC2, restaurar o volume EBS (ou subir uma nova EC2 vazia para puxar o histórico de `sync_event` dos nós sobreviventes) recupera o nó rapidamente.
- **Monitoramento de disco (`sync_event`):** a tabela `public.sync_event` funciona como *outbox* acumulativa (*append-only*, sem expurgo automático) para garantir replicação transitiva e reconstrução de nós. Monitore periodicamente o uso de disco (`df -h` ou alarme no CloudWatch) e expanda o volume EBS se necessário.
- **Dump lógico para S3 (opcional):**
  ```bash
  docker compose -f docker-compose.aws-cluster.yml exec -T db \
    pg_dump -U "$DB_USER" "$DB_NAME" | gzip > backup_$(date +%F_%H%M).sql.gz
  ```
- **Auditoria de conflitos** (caso ocorra partição de rede com escritas simultâneas no mesmo registro):
  ```bash
  docker compose -f docker-compose.aws-cluster.yml exec -T db \
    psql -U "$DB_USER" -d "$DB_NAME" -c \
    "SELECT id, origin_node, table_name, operation, row_key, resolution, detected_at FROM public.sync_conflict ORDER BY detected_at DESC LIMIT 20;"
  ```
