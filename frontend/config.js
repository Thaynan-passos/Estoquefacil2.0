window.ESTOQUE_CONFIG = {
  // Lista padrão de nós do cluster (pode ser sobrescrita por config.json ou pela interface "Configurar Nós LAN")
  nodes: [
    { id: "NODE-01", url: "http://127.0.0.1:8081" },
    { id: "NODE-02", url: "http://127.0.0.1:8082" },
    { id: "NODE-03", url: "http://127.0.0.1:8083" }
  ],
  healthIntervalMs: 3000,
  requestTimeoutMs: 5000
};
