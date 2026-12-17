/**
 * Cliente HTTP distribuído sem ponto único de falha (SPOF):
 * - Health-check periódico em todos os nós configurados
 * - Remoção automática de nós indisponíveis e reintegração ao retornarem
 * - Balanceamento Round-Robin para leituras (GET)
 * - Roteamento de escritas (POST/PUT/PATCH/DELETE) para o líder Raft com failover automático
 * - Reconexão automática e propagação transparente de JWT stateless
 */
export class ClusterApiClient {
  constructor(initialConfig) {
    this.config = { ...initialConfig };
    this.nodes = [];
    this.rrIndex = 0;
    this.listeners = new Set();
    this.timer = null;
    this.lastActiveNode = null;
    this.serverNodes = this.normalizeNodeDefinitions(this.config.nodes || []);
    this.loadSavedNodes();
  }

  loadSavedNodes() {
    const saved = localStorage.getItem("estoquefacil_cluster_nodes");
    let rawNodes = this.serverNodes;
    if (saved) {
      try {
        const parsed = JSON.parse(saved);
        if (Array.isArray(parsed) && parsed.length > 0) {
          rawNodes = parsed;
        } else if (parsed?.version === 2 && Array.isArray(parsed.nodes)) {
          rawNodes = parsed.nodes;
        }
      } catch (_) {
        // mantém padrão
      }
    }
    this.setNodes(rawNodes, false);
  }

  async loadExternalConfigJson() {
    try {
      const resp = await fetch("./config.json", { cache: "no-store" });
      if (resp.ok) {
        const json = await resp.json();
        if (Array.isArray(json.nodes) && json.nodes.length > 0) {
          const serverNodes = this.normalizeNodeDefinitions(json.nodes);
          const saved = localStorage.getItem("estoquefacil_cluster_nodes");
          let savedConfig = null;
          try {
            savedConfig = saved ? JSON.parse(saved) : null;
          } catch (_) {
            savedConfig = null;
          }

          const keepManualOverride = savedConfig?.version === 2
            && this.sameNodeDefinitions(savedConfig.baseNodes, serverNodes);
          const legacyMatchesServer = Array.isArray(savedConfig)
            && this.sameNodeDefinitions(savedConfig, serverNodes);

          this.serverNodes = serverNodes;
          this.setNodes(
            keepManualOverride ? savedConfig.nodes : legacyMatchesServer ? savedConfig : serverNodes,
            true
          );
        }
        if (json.healthIntervalMs) this.config.healthIntervalMs = json.healthIntervalMs;
        if (json.requestTimeoutMs) this.config.requestTimeoutMs = json.requestTimeoutMs;
      }
    } catch (_) {
      // config.json é opcional
    }
  }

  normalizeNodeUrl(raw) {
    const trimmed = String(raw || "").trim();
    if (!trimmed || trimmed === "/") {
      return "/";
    }
    return trimmed.replace(/\/+$/, "");
  }

  normalizeNodeDefinitions(rawNodes) {
    return rawNodes
      .filter((node) => node && typeof node.url === "string" && node.url.trim().length > 0)
      .map((node, index) => ({
        id: node.id || `NODE-0${index + 1}`,
        url: this.normalizeNodeUrl(node.url)
      }));
  }

  sameNodeDefinitions(left, right) {
    if (!Array.isArray(left) || !Array.isArray(right)) {
      return false;
    }
    return JSON.stringify(this.normalizeNodeDefinitions(left))
      === JSON.stringify(this.normalizeNodeDefinitions(right));
  }

  buildUrl(nodeUrl, path) {
    if (!nodeUrl || nodeUrl === "/") {
      return path;
    }
    return `${nodeUrl}${path}`;
  }

  setNodes(rawNodes, persist = true) {
    const definitions = this.normalizeNodeDefinitions(rawNodes);
    this.nodes = definitions
      .map((node) => ({
        id: node.id,
        url: node.url,
        healthy: false,
        dbHealthy: false,
        role: "UNKNOWN",
        leaderId: null,
        leaderUrl: null,
        quorumActive: false,
        degradedReadOnly: false,
        activeNodes: 0,
        totalNodes: rawNodes.length,
        lastReplicationLagMs: 0,
        latencyMs: null,
        lastError: "Verificando...",
        lastCheckedAt: null
      }));
    if (persist) {
      localStorage.setItem(
        "estoquefacil_cluster_nodes",
        JSON.stringify({
          version: 2,
          baseNodes: this.serverNodes,
          nodes: definitions
        })
      );
    }
    this.notify();
  }

  subscribe(fn) {
    this.listeners.add(fn);
    fn(this.getSnapshot());
    return () => this.listeners.delete(fn);
  }

  notify() {
    const snap = this.getSnapshot();
    for (const fn of this.listeners) {
      try {
        fn(snap);
      } catch (_) {}
    }
  }

  getToken() {
    return sessionStorage.getItem("estoquefacil_jwt") || "";
  }

  setToken(token) {
    if (token) {
      sessionStorage.setItem("estoquefacil_jwt", token);
    } else {
      sessionStorage.removeItem("estoquefacil_jwt");
    }
  }

  startHealthPolling() {
    this.stopHealthPolling();
    this.checkAllNodes();
    this.timer = setInterval(() => this.checkAllNodes(), this.config.healthIntervalMs || 3000);
  }

  stopHealthPolling() {
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }

  async checkAllNodes() {
    await Promise.all(this.nodes.map((node) => this.checkNode(node)));
    this.notify();
  }

  async checkNode(node) {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 1800);
    const start = performance.now();
    try {
      const resp = await fetch(this.buildUrl(node.url, "/api/cluster/health"), {
        method: "GET",
        signal: controller.signal,
        cache: "no-store"
      });
      const latency = Math.round(performance.now() - start);
      const data = await resp.json().catch(() => null);
      node.lastCheckedAt = new Date().toISOString();
      node.latencyMs = latency;

      if (resp.ok && data && data.dbHealthy) {
        node.healthy = true;
        node.dbHealthy = true;
        node.role = data.role || "FOLLOWER";
        node.leaderId = data.leaderId;
        node.leaderUrl = data.leaderUrl;
        node.quorumActive = Boolean(data.quorumActive);
        node.degradedReadOnly = Boolean(data.degradedReadOnly);
        node.activeNodes = data.activeNodes ?? 1;
        node.totalNodes = data.totalNodes ?? this.nodes.length;
        node.lastReplicationLagMs = data.lastReplicationLagMs ?? 0;
        node.lastError = null;
      } else {
        node.healthy = false;
        node.dbHealthy = Boolean(data && data.dbHealthy);
        node.role = (data && data.role) || "UNHEALTHY";
        node.lastError = data && !data.dbHealthy ? "Banco local indisponível" : `HTTP ${resp.status}`;
      }
    } catch (err) {
      node.healthy = false;
      node.dbHealthy = false;
      node.role = "OFFLINE";
      node.latencyMs = null;
      node.lastCheckedAt = new Date().toISOString();
      node.lastError = err.name === "AbortError" ? "Timeout" : "Inacessível";
    } finally {
      clearTimeout(timeout);
    }
  }

  getHealthyNodes() {
    return this.nodes.filter((n) => n.healthy);
  }

  getSnapshot() {
    const healthy = this.getHealthyNodes();
    const leaderNode =
      healthy.find((n) => n.role === "LEADER") ||
      healthy.find((n) => n.leaderUrl) ||
      null;
    const leaderUrl = leaderNode ? (leaderNode.role === "LEADER" ? leaderNode.url : leaderNode.leaderUrl) : null;
    const leaderId = leaderNode ? (leaderNode.role === "LEADER" ? leaderNode.id : `NODE-0${leaderNode.leaderId}`) : null;
    const quorumActive = healthy.some((n) => n.quorumActive);
    const degradedReadOnly = healthy.length > 0 && !quorumActive;

    return {
      nodes: this.nodes.map((n) => ({ ...n })),
      healthyCount: healthy.length,
      totalCount: this.nodes.length,
      quorumActive,
      degradedReadOnly,
      reconnecting: healthy.length === 0,
      leaderId,
      leaderUrl,
      lastActiveNode: this.lastActiveNode
    };
  }

  pickCandidates(isWrite) {
    let healthy = this.getHealthyNodes();
    if (healthy.length === 0) {
      // fallback tenta todos caso polling ainda não tenha detectado retorno
      healthy = [...this.nodes];
    }

    if (isWrite) {
      const leader = healthy.find((n) => n.role === "LEADER");
      const knownLeaderUrl = leader ? leader.url : healthy.find((n) => n.leaderUrl)?.leaderUrl;
      if (knownLeaderUrl) {
        const ordered = [];
        const primary = healthy.find((n) => n.url === knownLeaderUrl);
        if (primary) ordered.push(primary);
        for (const n of healthy) {
          if (n.url !== knownLeaderUrl) ordered.push(n);
        }
        return ordered;
      }
      return healthy;
    }

    // Round-Robin para leituras (GET)
    const start = this.rrIndex % healthy.length;
    this.rrIndex = (this.rrIndex + 1) % healthy.length;
    return [...healthy.slice(start), ...healthy.slice(0, start)];
  }

  async request(path, options = {}) {
    const method = (options.method || "GET").toUpperCase();
    const isWrite = ["POST", "PUT", "PATCH", "DELETE"].includes(method);
    const candidates = this.pickCandidates(isWrite);
    const token = this.getToken();

    let lastErr = null;
    for (const node of candidates) {
      const controller = new AbortController();
      const timeout = setTimeout(() => controller.abort(), this.config.requestTimeoutMs || 5000);
      try {
        const headers = { ...(options.headers || {}) };
        if (token) {
          headers["Authorization"] = `Bearer ${token}`;
        }
        if (options.body && !(options.body instanceof FormData) && !headers["Content-Type"]) {
          headers["Content-Type"] = "application/json";
        }

        const resp = await fetch(this.buildUrl(node.url, path), {
          method,
          headers,
          body: options.body && typeof options.body !== "string" && !(options.body instanceof FormData)
            ? JSON.stringify(options.body)
            : options.body,
          signal: controller.signal
        });

        this.lastActiveNode = `${node.id} (${node.url})`;

        if (resp.status === 503) {
          const errJson = await resp.json().catch(() => ({}));
          if (errJson.error === "CLUSTER_DEGRADED_READ_ONLY") {
            const err = new Error(errJson.message || "Cluster em modo somente leitura (quórum indisponível).");
            err.status = 503;
            err.code = errJson.error;
            throw err;
          }
          lastErr = new Error(errJson.message || `Nó ${node.id} indisponível (503).`);
          continue;
        }

        if (!resp.ok) {
          const errJson = await resp.json().catch(() => null);
          const msg = (errJson && (errJson.message || errJson.erro)) || `Erro HTTP ${resp.status}`;
          const err = new Error(msg);
          err.status = resp.status;
          throw err;
        }

        if (options.rawResponse) {
          return resp;
        }

        const contentType = resp.headers.get("content-type") || "";
        if (contentType.includes("application/json")) {
          return await resp.json();
        }
        return await resp.text();
      } catch (err) {
        if (err.status && err.status !== 503) {
          throw err;
        }
        if (err.code === "CLUSTER_DEGRADED_READ_ONLY") {
          throw err;
        }
        node.healthy = false;
        node.lastError = err.message;
        lastErr = err;
      } finally {
        clearTimeout(timeout);
      }
    }

    this.checkAllNodes();
    throw lastErr || new Error("Nenhum nó do cluster respondeu no momento. Tentando reconectar...");
  }

  get(path) {
    return this.request(path, { method: "GET" });
  }

  post(path, body) {
    return this.request(path, { method: "POST", body });
  }

  put(path, body) {
    return this.request(path, { method: "PUT", body });
  }

  patch(path, body) {
    return this.request(path, { method: "PATCH", body });
  }

  delete(path) {
    return this.request(path, { method: "DELETE" });
  }
}
