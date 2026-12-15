# Relatório de Validação e Testes — Cluster Distribuído de 3 Nós

## 1. Ambiente de Validação Executado

- **Data da execução:** 2026-12-15
- **Runtime Java:** OpenJDK 25.0.5.1 (compilação target `--release 21`) com limite de heap `-Xms128m -Xmx384m` por nó
- **Banco de Dados:** 3 instâncias PostgreSQL 19.0 isoladas (`127.0.0.1:5433`, `5434`, `5435`) com `shared_buffers = 32MB`
- **Nós do Cluster:** `NODE-01` (`:8081`), `NODE-02` (`:8082`), `NODE-03` (`:8083`) com `CLUSTER_QUORUM_ENABLED=true` (quórum 2/3), `heartbeat=600ms`, `electionTimeout=1600–2800ms`

---

## 2. Testes Unitários (Maven Surefire)

Comando executado:
```powershell
.\mvnw.cmd -o clean test "-Dtest=!ClusterSyncIntegrationTest,!EstoqueFacilApplicationTests"
```
**Resultado:** **36/36 testes aprovados** (0 falhas, 0 erros, 0 ignorados), cobrindo:
- `ClusterSyncUnitTest` (7 testes)
- `RaftConsensusUnitTest` (4 testes — cálculo de quórum, eleição/rejeição de termo inferior, heartbeat, bloqueio HTTP 503 em modo degradado)
- `JwtTokenServiceTest` (2 testes — assinatura e validação HMAC-SHA256 stateless, rejeição de token adulterado)
- `ControllerRedirectAndDashboardTest` (3 testes)
- `NavegadorGerenteRelatorioDeleteTest` (2 testes)
- `RelatorioDateBindingTest` (1 teste)
- `ProdutoServiceTest` (3 testes)
- `RelatorioServiceTest` (5 testes)
- `RequisicaoServiceTest` (1 teste)
- `SetorServiceTest` (4 testes)
- `InitialManagerCliRunnerTest` (4 testes)

*(Nota: `ClusterSyncIntegrationTest` e `EstoqueFacilApplicationTests` dependem de Docker/Testcontainers, indisponível no ambiente local, e foram substituídos pela validação em cluster real abaixo.)*

---

## 3. Testes de Tolerância a Falhas, Consenso e Replicação (12 Cenários Reais)

| # | Cenário Testado | Resultado | Evidências e Tempos Medidos |
|---|---|---|---|
| **1** | Todos os 3 nós operacionais | **PASS** | Líder eleito automaticamente (`NODE-03`, Termo 2). Escrita via seguidor concluída em **109 ms**; dados replicados nos 3 bancos (`DB1=1`, `DB2=1`, `DB3=1` produto). |
| **2** | Falha do `NODE-01` | **PASS** | Quórum mantido com 2 nós (`NODE-02` + `NODE-03`). Escrita concluída em **34 ms**. |
| **3** | Falha do `NODE-02` | **PASS** | Quórum mantido (`NODE-01` + `NODE-03`). Escrita concluída em **97 ms**. |
| **4** | Falha do `NODE-03` | **PASS** | Novo líder (`NODE-02`) manteve quórum com `NODE-01`. Escrita concluída em **210 ms**. |
| **5** | Dois nós indisponíveis (`NODE-02` e `NODE-03` fora) | **PASS** | `NODE-01` entrou em `degradedReadOnly=true`. Leituras `GET` retornaram HTTP 200 (4 itens); escritas `POST` foram bloqueadas com **HTTP 503 (`CLUSTER_DEGRADED_READ_ONLY`)**. |
| **6** | Interrupção temporária e reconexão | **PASS** | Ao religar `NODE-02`, o quórum restabeleceu-se automaticamente em **12.658 ms** (incluindo boot completo da JVM). |
| **7** | Falha do líder (`NODE-01`) e reeleição | **PASS** | `NODE-02` assumiu a liderança no **Termo 10** em **1.977 ms** (~2,0 s) e aceitou novas escritas imediatamente. |
| **8** | Sincronização de nó que retorna | **PASS** | Após religar `NODE-02` e `NODE-03`, todos os registros pendentes foram sincronizados (`DB1=4`, `DB2=4`, `DB3=4` produtos idênticos). |
| **9** | Falha de banco de dados no `NODE-03` | **PASS** | `/api/cluster/health` do `NODE-03` retornou **HTTP 503** (`dbHealthy=false`) e o líder abdicou/transferiu liderança; `NODE-01` e `NODE-02` continuaram operando com quórum. |
| **10** | Reinício completo do cluster | **PASS** | Termo Raft persistido em `cluster_raft_state` avançou de **11** para **13** após reinício dos 3 nós; líder `NODE-02` reeleito automaticamente com integridade preservada. |
| **11** | Backup e restauração | **PASS** | Backup `pg_dump -Fc` gerado (**66.868 bytes**), validado via `pg_restore --list` e `SHA-256` (`5950cfe0f76996c8...`), auditado via `/api/cluster/backup/record` (`SUCCESS`) e restaurado em banco novo com **6 produtos** preservados. |
| **12** | Operações concorrentes e consistência | **PASS** | 12 requisições `POST` paralelas distribuídas entre os 3 nós concluídas sem erro; contagem idêntica nos 3 PostgreSQL (`DB1=18`, `DB2=18`, `DB3=18`) e **0 conflitos** em `sync_conflict`. |

---

## 4. Métricas Reais de Recursos e Desempenho

- **RAM média por nó Java (`WorkingSet`):** `355,6 MB` (total combinado dos 3 processos Java: `1.066,7 MB`)
- **Heap JVM utilizada (`NODE-01`):** `76 MB` / limite máximo configurado: `384 MB`
- **Uso de disco (`PGDATA` por nó):** `74,4 MB`
- **Lag de replicação semi-síncrona (loopback LAN local):** `0 ms`
- **Tempo médio de resposta HTTP (`NODE-01` pós-reinício):** `211,0 ms` (amostra de 11 requisições: 6 leituras, 5 escritas)
- **Tempo de eleição/failover de líder:** `1.977 ms` (~2,0 s)
