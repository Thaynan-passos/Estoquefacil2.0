# Procedimentos de Backup, Retenção e Recuperação de Desastres

## 1. Política de Backup

A replicação entre `NODE-01`, `NODE-02` e `NODE-03` protege contra falha de máquina/disco individual, mas **não protege contra exclusões acidentais ou erros humanos propagados ao cluster**. Por isso, o sistema mantém backups independentes:

- **Formato:** `pg_dump -Fc` (formato custom compactado do PostgreSQL), permitindo restauração seletiva ou integral.
- **Armazenamento Independente:** Diretório configurado via `BACKUP_DIR` no `.env.properties` (recomenda-se SSD externo USB dedicado ou compartilhamento de rede somente-apêndice).
- **Verificação Automática de Integridade:**
  1. Validação estrutural com `pg_restore --list <arquivo.dump>`.
  2. Geração de assinatura criptográfica `<arquivo.dump>.sha256` via `sha256sum`.
  3. Registro automático do resultado na tabela `public.cluster_backup_log` via `POST /api/cluster/backup/record` (visível no Dashboard de Monitoramento).
- **Retenção Padrão:** `BACKUP_RETENTION_DAYS=14` dias (configurável em `.env.properties`).

---

## 2. Executando Backups

### Manual ou Agendado (via `cron` de usuário comum, sem `root`)
```bash
./scripts/backup.sh FULL
```
Para agendar backup diário às 18:30 no crontab do usuário atual (`crontab -e`):
```cron
30 18 * * * /caminho/para/portable-dist/scripts/backup.sh FULL >> /caminho/para/portable-dist/logs/backup.log 2>&1
```

---

## 3. Procedimento de Restauração

1. Pare os nós da aplicação caso vá restaurar o cluster inteiro (para evitar que nós antigos sobrescrevam os dados restaurados):
   ```bash
   ./scripts/stop-node.sh
   ```
2. Suba apenas o PostgreSQL do nó primário (`NODE-01`) ou execute em um banco novo de validação:
   ```bash
   ./scripts/restore.sh /mnt/estoquefacil-ssd/backups/estoquefacil_NODE-01_FULL_20261215_183000.dump
   ```
   O script `restore.sh` verifica o hash `.sha256` antes de executar `pg_restore --clean --if-exists --no-owner`.
3. Se restaurou o cluster completo após perda total dos 3 nós:
   - Restaure o dump no `NODE-01` com `CLUSTER_SEED_ENABLED=true`.
   - Limpe ou reinicialize `PGDATA` vazios nos nós `NODE-02` e `NODE-03` (`CLUSTER_SEED_ENABLED=false`).
   - Inicie os 3 nós; `NODE-02` e `NODE-03` sincronizarão automaticamente todo o estado a partir do `NODE-01`.

---

## 4. Recuperação de Um Único Nó Após Falha (`Troubleshooting`)

1. Verifique os logs em `logs/backend.log` e `logs/postgres.log`.
2. Execute a recuperação guiada:
   ```bash
   ./scripts/recover-node.sh
   ```
3. Confirme que o nó voltou ao quórum e sincronizou os cursores:
   ```bash
   ./scripts/verify-sync.sh
   ```
4. **Se um nó ficou corrompido fisicamente (ex.: falha de energia no pendrive):**
   - Pare o nó (`./scripts/stop-node.sh`), remova apenas o `PGDATA` corrompido desse nó e inicie novamente (`./scripts/start-node.sh`).
   - Como os outros 2 nós mantêm o quórum e o histórico em `sync_event`, o nó novo inicializará o schema via Flyway e puxará os dados automaticamente no primeiro ciclo de sincronização (`CLUSTER_SYNC_INTERVAL_MS=3000`).
