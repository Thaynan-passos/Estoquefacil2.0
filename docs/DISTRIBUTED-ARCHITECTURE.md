# Arquitetura Distribuída Portátil (3 Nós — Raft + Replicação Semi-Síncrona)

## 1. Visão Geral

O **EstoqueFácil 2.0** foi evoluído para operar simultaneamente em **3 computadores distintos (`NODE-01`, `NODE-02`, `NODE-03`)** em uma LAN cabeada restrita, preservando integralmente todas as regras de negócio, o esquema relacional PostgreSQL e as telas originais (mantendo as rotas Thymeleaf legadas em paralelo à nova API REST stateless e ao Frontend independente).

```mermaid
flowchart LR
    FE["Frontend Independente (SPA)\nRound-Robin Leituras + Failover Escritas"]
    FE -->|"Leitura GET / Escrita -> Líder"| N1["NODE-01 (:8080)\nBackend + Raft + PG17"]
    FE -->|"Leitura GET / Forward -> Líder"| N2["NODE-02 (:8080)\nBackend + Raft + PG17"]
    FE -->|"Leitura GET / Forward -> Líder"| N3["NODE-03 (:8080)\nBackend + Raft + PG17"]

    N1 <-->|"Raft RPC + Replicação Semi-Síncrona\nHTTP + X-Cluster-Token"| N2
    N2 <-->|"Raft RPC + Replicação Semi-Síncrona"| N3
    N1 <-->|"Raft RPC + Replicação Semi-Síncrona"| N3
```

---

## 2. Consenso Raft, Quórum (2/3) e Prevenção de Split-Brain

Implementado nativamente no pacote `cluster` (`RaftConsensusService`, `QuorumReplicationService`, `ClusterWriteGuardFilter`) sem dependências externas (`etcd`, `ZooKeeper`, `Kubernetes` ou `Docker`):

- **Eleição de Líder:** Termos monotônicos persistidos em `public.cluster_raft_state`, timeouts aleatórios de eleição (`2500–4500 ms` padrão) e heartbeats paralelos (`1000 ms` padrão).
- **Quórum Obrigatório ($\lfloor 3/2 \rfloor + 1 = 2$ nós):**

| Nós Ativos | Comportamento do Sistema |
|---|---|
| **3 nós** | Operação completa: leituras balanceadas em Round-Robin, escritas coordenadas pelo Líder com replicação semi-síncrona. |
| **2 nós** | Operação completa com quórum: caso o Líder caia, um dos 2 sobreviventes assume a liderança automaticamente. |
| **1 nó** | **Modo Degradado Seguro (Somente Leitura):** consultas `GET` e login funcionam normalmente; operações de escrita (`POST`, `PUT`, `PATCH`, `DELETE`) são bloqueadas com **HTTP `503` (`CLUSTER_DEGRADED_READ_ONLY`)** para impedir divergência de estoque (*split-brain*). |
| **0 nós** | Serviço indisponível; o frontend entra em estado `Reconectando` até algum nó retornar. |

- **Limitação inerente de sistemas baseados em consenso (Teorema CAP):** Durante uma partição de rede que isole um nó (1 vs. 2), o lado minoritário (1 nó) **não pode aceitar escritas**, pois não há garantia de consistência forte sem maioria. Isso evita dois líderes simultâneos e vendas/baixas conflitantes do mesmo lote.

---

## 3. Replicação Transacional Semi-Síncrona

1. Cada nó possui seu próprio PostgreSQL local com **sequences `IDENTITY` particionadas** (`INCREMENT BY 3`, início `1`, `2` ou `3`) e **outbox transacional por triggers** (`sync_event`).
2. Toda escrita recebida por um seguidor é encaminhada internamente ao **Líder** (`ClusterWriteGuardFilter`).
3. Após o commit local no Líder, o `QuorumReplicationService` envia os eventos recém-gerados em paralelo para os seguidores via `POST /internal/sync/replicate` e aguarda confirmação de pelo menos **1 seguidor** (atingindo quórum 2/3).
4. Quando um nó que ficou offline retorna, o `ClusterSyncService` realiza o *catch-up* incremental automático via `/internal/sync/events`, aplicando todos os eventos perdidos de forma idempotente.
5. **Replicação não substitui backup:** o sistema inclui scripts automatizados de backup físico/lógico (`pg_dump -Fc`) com validação de integridade (`SHA-256` + `pg_restore --list`).

---

## 4. Separação Independente de Frontend e Backend

- **Autenticação Stateless (JWT HMAC-SHA256):** `AuthApiController` (`/api/auth/login`, `/api/auth/me`, `/api/auth/logout`) emite tokens JWT compartilhados via `JWT_SECRET` entre os 3 nós — se o nó em uso cair, o usuário não perde a sessão.
- **API REST Unificada (`/api/v1/**`):** cobre Produtos, Lotes, Inventário, Movimentações (Entrada/Saída), Requisições (criação, aprovação/rejeição, retirada por código), Fornecedores, Funcionários, Setores e Relatórios (incluindo geração de PDF).
- **Balanceador no Frontend (`frontend/api-client.js`):**
  - Executa *health-check* periódico em `/api/cluster/health` dos 3 nós.
  - Remove automaticamente nós indisponíveis ou com banco fora do ar (`dbHealthy=false`) e os reintegra ao retornarem.
  - Distribui leituras (`GET`) em **Round-Robin** entre os nós saudáveis.
  - Direciona escritas ao **Líder atual**, com failover automático caso ocorra troca de líder durante a requisição.
- **Dashboard de Monitoramento (`GERENTE`):** disponível na aba **Monitoramento Cluster** do frontend, consumindo `/api/cluster/metrics` (líder, termo, quórum, lag de replicação, saúde do banco, estatísticas HTTP, CPU/RAM/disco, último backup e histórico de falhas).

---

## 5. Trade-offs e Limitações Conhecidas

- **Java 21 mínimo:** O Spring Boot 4.0.6 exige Java 21+. Para máquinas legadas sem Java 21 instalado, utiliza-se o runtime embarcado gerado via `jlink` (`runtime/jre21`).
- **Relógios na LAN:** Embora o consenso Raft use termos lógicos e sequências, a tabela de auditoria de versões (`sync_row_version`) utiliza timestamps; recomenda-se manter NTP ativo ou relógios próximos entre os nós.
- **Métricas de CPU do SO:** Dependem do `com.sun.management.OperatingSystemMXBean` da JVM; em ambientes containerizados muito restritos podem retornar `-1` (`N/A`).
