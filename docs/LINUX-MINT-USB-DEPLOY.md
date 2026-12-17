# Guia de Implantação Portátil (Linux Mint USB & Rede LAN Restrita)

Este guia descreve como preparar e executar os 3 nós (`NODE-01`, `NODE-02`, `NODE-03`) do **EstoqueFácil 2.0** sem Docker, sem Kubernetes, sem acesso contínuo à internet e **sem privilégios de administrador (`root`)**.

---

## 1. Requisitos Mínimos por Nó

- **CPU:** x86_64 dual-core (ex.: Intel Core i3 / Celeron / equivalente legado).
- **RAM:** 1 GB livre (~250–384 MB para JVM com `-Xmx384m` + ~64–128 MB para PostgreSQL).
- **Armazenamento:** ~1,2 GB para runtime portátil + aplicação + dados iniciais.
- **Rede:** Cabo Ethernet na mesma sub-rede LAN com **apenas 1 porta TCP da aplicação** liberada entre os 3 nós (padrão `8080`) e opcionalmente porta `3000` para acesso ao frontend estático. A porta `5432` do PostgreSQL permanece restrita a `127.0.0.1`.

---

## 2. Gerando o Pacote Portátil (100% Sem Dependências)

### No Linux (ou WSL) com JDK 21+ e Maven:
```bash
./scripts/build-portable-bundle.sh ./portable-dist --pgsql-dir /caminho/para/pgsql-linux
```
O comando gera `portable-dist/` contendo:
- `EstoqueFacil-0.0.1-SNAPSHOT.jar`
- `runtime/jre21/` (JRE reduzido via `jlink` com `jdk.httpserver`, independente do Java do sistema)
- `runtime/pgsql/` (quando `--pgsql-dir` é informado)
- `frontend/` (SPA estática offline)
- `iniciar-portatil.sh`, `parar-portatil.sh`, `criar-gerente-portatil.sh` (execução 100% em espaço de usuário, **sem `root`/`sudo`, sem `apt`, sem Docker e sem Nginx instalados**)
- `scripts/` (automação completa em Bash para cluster 3 nós)
- `config/` (`node-01.env.example`, `node-02.env.example`, `node-03.env.example`)

### No Windows com JDK 21+ (sem precisar de Docker nem admin no PC final):
```powershell
.\build-portable-bundle.ps1
```
Gera `portable-dist-win/` com `runtime\jre21`, `runtime\pgsql`, `frontend\` e `iniciar-portatil.bat`, `parar-portatil.bat`, `criar-gerente-portatil.bat` (funciona mesmo com PowerShell bloqueado por política corporativa).

> **Modo 100% Portátil em PC bloqueado (sem Docker, sem root/admin, sem internet):**
> - **Linux:** `bash iniciar-portatil.sh` (sobe PostgreSQL portátil na porta `5433`, 2 backends nas portas `8081`/`8082` e o `PortableLoadBalancer` + frontend em `http://127.0.0.1:8080`).
> - **Windows:** dê dois cliques em `iniciar-portatil.bat` (ou execute no `cmd`).
> - **PostgreSQL portátil sem `root`:** o `runtime/pgsql/` roda com usuário comum e socket UNIX em `/tmp/estoquefacil-pgsock` (sem tocar em `/var/run/postgresql` ou `/var/lib/postgresql`).

---

## 3. Opções de Implantação em Pendrive USB (Linux Mint)

### Opção A — Linux Mint Live USB (Modo Pré-Teste e Instalação — Sem Nada Instalado)
Se o sistema acabou de dar boot pelo pendrive do Linux Mint (sem Docker, Java, PostgreSQL ou Nginx instalados e com `/` rodando em `overlayfs`), basta conectar à internet e executar o script automático:

- **Sem Docker (recomendado para Live USB / pouca RAM — já sobe Frontend + 2 Backends + Nginx LB na porta `8080`):**
  ```bash
  sudo bash scripts/run-live-mint.sh --mode native
  ```
- **Com Docker (cria automaticamente loopback `ext4` ou configura driver `vfs` para eliminar o erro de `overlayfs`):**
  ```bash
  sudo bash scripts/run-live-mint.sh --mode docker
  ```
- **Encerrar serviços:**
  ```bash
  sudo bash scripts/stop-live-mint.sh
  ```
> **Importante:** No modo Live puro (sem persistência), tudo gravado em `/tmp` é perdido ao desligar. Para preservar o banco no modo `--mode native`, passe `--pgdata /media/mint/SSD_EXTERNO/pgdata`.

### Opção A2 — Linux Mint Live USB (Pacote Portátil Offline com 3 Nós)
Indicada quando não é permitido instalar o SO no disco local nem alterar configurações permanentes:
1. Inicialize o computador pelo Live USB do Linux Mint.
2. Conecte o **SSD externo USB** (ou segunda mídia com o pacote `portable-dist/`).
3. Em caso de Live USB puro, mantenha **PGDATA e BACKUP_DIR apontando para o SSD externo** para que os dados não se percam ao desligar.
4. Execute:
   ```bash
   ./scripts/identify-node.sh
   ./scripts/detect-network.sh
   ./scripts/configure-node.sh --node-id 1 --self-ip 192.168.0.11 \
     --peers "http://192.168.0.12:8080,http://192.168.0.13:8080" \
     --secret "SEGREDO_FORTE_3_NOS" \
     --pgdata /media/mint/SSD_EXTERNO/pgdata-node01 \
     --backup-dir /media/mint/SSD_EXTERNO/backups
   ./scripts/start-node.sh
   ```

### Opção B — Linux Mint Persistent USB
Indicada quando se deseja preservar `.env.properties`, identidade do nó (`NODE-01/02/03`) e dependências no próprio dispositivo USB:
1. Crie o pendrive com partição de persistência (`casper-rw`) ou instalação completa do Linux Mint em SSD USB.
2. Copie `portable-dist/` para `/home/mint/estoquefacil` (ou para o SSD externo).
3. Configure cada pendrive com seu respectivo arquivo `.env.properties` (`NODE-01`, `NODE-02`, `NODE-03`).
4. **Recomendação de hardware:** Pendrives flash comuns têm baixa taxa de IOPS aleatórios e desgaste rápido de escrita (especialmente com `synchronous_commit = on` e WAL do PostgreSQL). **Utilize preferencialmente um SSD externo USB 3.0** para `PGDATA` e `BACKUP_DIR`.

---

## 4. Restrições Corporativas e Contingência

- **Bloqueio de boot via USB / Secure Boot:** Caso a BIOS impeça boot USB, copie a pasta `portable-dist/` diretamente para o diretório do usuário no Linux ou Windows existente (sem privilégios de administrador) e execute via `start-node.sh`.
- **Bloqueio de multicast/broadcast na LAN:** Não é necessário multicast. O `discover-nodes.sh` suporta fallback direto pela lista manual `CLUSTER_PEERS` em `.env.properties`.
- **DHCP vs IP Estático:** Se a LAN usar DHCP sem reserva de IP e os IPs mudarem após reinício, atualize `CLUSTER_SELF_URL`, `CLUSTER_PEERS` e `frontend/config.json` (ou pela tela **Configurar Nós LAN** no navegador) e reinicie com `./scripts/stop-node.sh && ./scripts/start-node.sh`.

---

## 5. Resumo dos Scripts em `scripts/`

| Script | Finalidade |
|---|---|
| `identify-node.sh` | Exibe CPU, RAM, disco, interfaces e identidade configurada |
| `detect-network.sh` | Detecta interface cabeada, IPv4, CIDR e gateway |
| `configure-node.sh` | Gera `.env.properties` para `NODE-01`, `NODE-02` ou `NODE-03` |
| `discover-nodes.sh` | Testa peers configurados ou varre sub-rede via TCP unicast |
| `check-connectivity.sh` | Valida HTTP `/api/cluster/health`, latência e autenticação `X-Cluster-Token` |
| `start-node.sh` | Inicia PostgreSQL local (sem root), Backend Java e Frontend |
| `stop-node.sh` | Encerra Frontend, Backend e PostgreSQL local com segurança |
| `run-live-mint.sh` | Bootstrap automático em Live USB vazio (`--mode native` ou `--mode docker` com fix de `overlayfs`) |
| `stop-live-mint.sh` | Encerra o ambiente iniciado pelo `run-live-mint.sh` |
| `verify-sync.sh` | Consulta líder, termo, quórum e saúde nos 3 nós |
| `monitor-cluster.sh` | Painel contínuo de saúde no terminal |
| `backup.sh` | Executa `pg_dump -Fc`, valida `SHA-256` + `pg_restore --list` e aplica retenção |
| `restore.sh` | Valida `SHA-256` e restaura o banco a partir de `.dump` |
| `recover-node.sh` | Reinicia e reintegra um nó após falha abrupta |
