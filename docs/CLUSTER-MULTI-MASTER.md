# Cluster Multi-Master Peer-to-Peer (3 Máquinas)

Este guia descreve como executar o **EstoqueFacil** em **3 máquinas diferentes** (Windows e/ou Linux na mesma rede local LAN), com **sincronização automática** e **tolerância à falha de até 2 máquinas** (se 2 máquinas desligarem, a 1 máquina restante continua operando e gravando normalmente no seu PostgreSQL local, sincronizando tudo quando as outras religarem).

---

## 1. Arquitetura

```mermaid
flowchart LR
    subgraph M1["Máquina 1 (nodeId=1)"]
        A1["EstoqueFacil :8080"] <--> DB1[("PostgreSQL 17 Local\nIDs 1, 4, 7...")]
    end

    subgraph M2["Máquina 2 (nodeId=2)"]
        A2["EstoqueFacil :8080"] <--> DB2[("PostgreSQL 17 Local\nIDs 2, 5, 8...")]
    end

    subgraph M3["Máquina 3 (nodeId=3)"]
        A3["EstoqueFacil :8080"] <--> DB3[("PostgreSQL 17 Local\nIDs 3, 6, 9...")]
    end

    A1 <-->|"HTTP :8080 + X-Cluster-Token"| A2
    A2 <-->|"HTTP :8080 + X-Cluster-Token"| A3
    A1 <-->|"HTTP :8080 + X-Cluster-Token"| A3
```

### Garantias Implementadas
- **Continuidade com 2 quedas:** Não há bloqueio por quórum. Cada nó possui seu próprio banco PostgreSQL local persistido em volume Docker (`pg_data`).
- **Sem colisão de chaves primárias:** O `ClusterDatabaseBootstrap` particiona todas as sequences `IDENTITY` automaticamente (`INCREMENT BY 3`, começando em `1` no nó 1, `2` no nó 2 e `3` no nó 3).
- **Outbox transacional por Triggers:** Qualquer `INSERT`, `UPDATE` ou `DELETE` nas 15 tabelas de domínio gera um evento em `sync_event` na mesma transação ACID.
- **Replicação transitiva:** Cada evento mantém seu `(origin_node, origin_seq)` original. Se o Nó 1 replicar para o Nó 2 e desligar antes de o Nó 3 voltar, o Nó 3 recebe os dados do Nó 1 através do Nó 2.
- **Resolução determinística de conflitos:** Conflitos simultâneos durante quedas de rede são resolvidos por *Last-Write-Wins* `(occurred_at, origin_node)` e violações de unicidade secundária (ex.: mesmo `codigo_barras` criado offline em dois nós) ficam auditáveis na tabela `sync_conflict` sem travar a fila.

---

## 2. Pré-requisitos de Rede e Firewall

1. **IPs fixos na LAN** (ou reserva DHCP no roteador) para as 3 máquinas, por exemplo:
   - Máquina 1: `192.168.0.11`
   - Máquina 2: `192.168.0.12`
   - Máquina 3: `192.168.0.13`
2. **Sincronização de relógio (NTP):** mantenha o relógio automático ativado no Windows e no Linux, pois o desempate *Last-Write-Wins* usa timestamp.
3. **Liberar apenas a porta `8080/TCP` na LAN** (a porta `5432` do PostgreSQL **não** deve ser exposta):
   - **Windows (PowerShell como Administrador):**
     ```powershell
     New-NetFirewallRule -DisplayName "EstoqueFacil Cluster 8080" -Direction Inbound -Protocol TCP -LocalPort 8080 -Action Allow -Profile Private
     ```
   - **Linux (UFW):**
     ```bash
     sudo ufw allow from 192.168.0.0/24 to any port 8080 proto tcp
     ```

---

## 3. Configuração do `.env` em cada Máquina

Gere uma chave secreta forte e idêntica para as 3 máquinas (por exemplo, `openssl rand -hex 32`) e defina os valores abaixo no arquivo `.env` de cada máquina (substituindo IPs e credenciais conforme o seu ambiente).

### Máquina 1 (`192.168.0.11`)
```env
CLUSTER_ENABLED=true
CLUSTER_NODE_ID=1
CLUSTER_TOTAL_NODES=3
CLUSTER_PEERS=http://192.168.0.12:8080,http://192.168.0.13:8080
CLUSTER_SYNC_SECRET=<MESMA_CHAVE_SECRETA_FORTE_NAS_3_MAQUINAS>
CLUSTER_SEED_ENABLED=true
CLUSTER_SYNC_INTERVAL_MS=3000
CLUSTER_HTTP_TIMEOUT_MS=2000
CLUSTER_BATCH_SIZE=200
```

### Máquina 2 (`192.168.0.12`)
```env
CLUSTER_ENABLED=true
CLUSTER_NODE_ID=2
CLUSTER_TOTAL_NODES=3
CLUSTER_PEERS=http://192.168.0.11:8080,http://192.168.0.13:8080
CLUSTER_SYNC_SECRET=<MESMA_CHAVE_SECRETA_FORTE_NAS_3_MAQUINAS>
CLUSTER_SEED_ENABLED=false
CLUSTER_SYNC_INTERVAL_MS=3000
CLUSTER_HTTP_TIMEOUT_MS=2000
CLUSTER_BATCH_SIZE=200
```

### Máquina 3 (`192.168.0.13`)
```env
CLUSTER_ENABLED=true
CLUSTER_NODE_ID=3
CLUSTER_TOTAL_NODES=3
CLUSTER_PEERS=http://192.168.0.11:8080,http://192.168.0.12:8080
CLUSTER_SYNC_SECRET=<MESMA_CHAVE_SECRETA_FORTE_NAS_3_MAQUINAS>
CLUSTER_SEED_ENABLED=false
CLUSTER_SYNC_INTERVAL_MS=3000
CLUSTER_HTTP_TIMEOUT_MS=2000
CLUSTER_BATCH_SIZE=200
```

> **Importante:** Apenas a **Máquina 1** deve iniciar com `CLUSTER_SEED_ENABLED=true`, para criar o gerente inicial e os 3 setores padrão uma única vez e replicá-los para as máquinas 2 e 3.

Suba cada máquina normalmente com:
```bash
docker compose up -d --build
```
Em cada máquina, acesse `http://localhost:8080`.

### 3.1 Execução Nativa (sem Docker, com PostgreSQL local + Java 21+)
Em máquinas Windows ou Linux sem Docker Desktop, é possível executar a aplicação diretamente contra o PostgreSQL local:
1. Crie o banco local `estoquefacil` no PostgreSQL (porta `5432`) e defina `DB_HOST=localhost` e `SPRING_DOCKER_COMPOSE_ENABLED=false` em `.env.properties` na raiz (ou via variáveis de ambiente).
2. Copie todas as variáveis `CLUSTER_*`, `DB_*`, `GERENTE_*` e `SETOR_*` para `.env.properties` na mesma pasta do JAR.
3. Inicie a aplicação com:
   ```powershell
   .\run-app.ps1
   ```
   ou diretamente:
   ```bash
   java -jar target/EstoqueFacil-0.0.1-SNAPSHOT.jar
   ```

---

## 4. Simulação Local de 3 Nós (Teste de Queda de 2 Máquinas)

O arquivo [docker-compose.cluster-test.yml](../docker-compose.cluster-test.yml) permite simular as 3 máquinas localmente nas portas `8081`, `8082` e `8083`:

1. Garanta que o `.env` local possua `DB_NAME`, `DB_USER`, `DB_PASSWORD`, dados iniciais do gerente/setores e `CLUSTER_SYNC_SECRET`.
2. Suba o cluster de teste:
   ```bash
   docker compose -f docker-compose.cluster-test.yml up -d --build
   ```
3. Simule o desligamento de 2 máquinas (`app-2`/`db-2` e `app-3`/`db-3`):
   ```bash
   docker compose -f docker-compose.cluster-test.yml stop app-2 db-2 app-3 db-3
   ```
4. Acesse `http://localhost:8081`, faça login e cadastre produtos, lotes ou requisições normalmente.
5. Religue as 2 máquinas:
   ```bash
   docker compose -f docker-compose.cluster-test.yml start db-2 app-2 db-3 app-3
   ```
6. Após ~3 segundos (`CLUSTER_SYNC_INTERVAL_MS`), os dados gravados na Máquina 1 aparecerão automaticamente em `http://localhost:8082` e `http://localhost:8083`.

---

## 5. Monitoramento e Auditoria

- **Health Check local:** `GET /actuator/health` (retorna `UP` com `mode: "MESH_HEALTHY"` ou `"DEGRADED_STANDALONE"` quando pares estão desligados).
- **Status detalhado do cluster (perfil `GERENTE`):** `GET /api/cluster/status` exibe `nodeId`, `cursors`, `totalConflicts` e o estado individual (`online`, `lastSuccessAt`, `totalEventsPulled`, `lastError`) de cada par.
- **Auditoria de conflitos:** caso dois nós criem registros conflitantes offline (por exemplo, mesmo código de barras ou atualização simultânea no mesmo registro), consulte no PostgreSQL:
  ```sql
  SELECT id, origin_node, table_name, operation, row_key, resolution, details, detected_at
  FROM public.sync_conflict
  ORDER BY detected_at DESC;
  ```
- **Conciliação de estoque:** se duas máquinas permanecerem sem comunicação entre si e baixarem o mesmo lote simultaneamente, todas as movimentações de saída de ambas ficam preservadas; recomenda-se conferir o saldo físico pela tela de **Inventário** após restabelecer a rede.
