import { ClusterApiClient } from "./api-client.js";

const api = new ClusterApiClient(window.ESTOQUE_CONFIG);
let currentUser = null;
let currentView = "dashboard";
let reqFilterStatus = "TODOS";
let reqFilterSetor = "TODOS";
let reqFilterQuery = "";

const el = (id) => document.getElementById(id);

function escapeHtml(val) {
  return String(val ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function normalizarChaveTexto(val) {
  return String(val || "")
    .trim()
    .replace(/\s+/g, " ")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase();
}

function showToast(message, isError = false) {
  const toast = el("globalToast");
  toast.textContent = message;
  toast.className = `alert ${isError ? "alert-error" : "alert-ok"}`;
  toast.classList.remove("hidden");
  setTimeout(() => toast.classList.add("hidden"), 5000);
}

function renderClusterBar(snap) {
  const pill = el("clusterStatusPill");
  const degradedBanner = el("degradedBanner");

  if (snap.reconnecting) {
    pill.textContent = "Reconectando...";
    pill.className = "status-pill status-err";
    degradedBanner.classList.add("hidden");
  } else if (snap.degradedReadOnly) {
    pill.textContent = "Somente leitura";
    pill.className = "status-pill status-warn";
    degradedBanner.classList.remove("hidden");
  } else {
    pill.textContent = "Online";
    pill.className = "status-pill status-ok";
    degradedBanner.classList.add("hidden");
  }
}

function getAllowedTabs(cargo) {
  const tabs = [{ id: "dashboard", label: "Dashboard" }];
  if (cargo === "ALMOXARIFADO" || cargo === "GERENTE") {
    tabs.push(
      { id: "produtos", label: "Produtos" },
      { id: "inventario", label: "Lotes & Inventário" },
      { id: "movimentacoes", label: "Movimentações" }
    );
  }
  tabs.push({ id: "requisicoes", label: "Requisições" });
  if (cargo === "GERENTE") {
    tabs.push(
      { id: "fornecedores", label: "Fornecedores" },
      { id: "funcionarios", label: "Funcionários" },
      { id: "setores", label: "Setores" },
      { id: "relatorios", label: "Relatórios" }
    );
  }
  return tabs;
}

function renderSidebar() {
  const nav = el("sidebarNav");
  const tabs = getAllowedTabs(currentUser.cargo);
  nav.innerHTML = tabs
    .map((t) => `<button class="nav-btn ${currentView === t.id ? "active" : ""}" data-view="${t.id}">${escapeHtml(t.label)}</button>`)
    .join("");
  nav.querySelectorAll(".nav-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      currentView = btn.dataset.view;
      renderSidebar();
      loadCurrentView();
    });
  });
}

async function loadCurrentView() {
  const container = el("viewContainer");
  container.innerHTML = `<div class="card">Carregando...</div>`;
  try {
    switch (currentView) {
      case "dashboard": await renderDashboard(container); break;
      case "produtos": await renderProdutos(container); break;
      case "inventario": await renderInventario(container); break;
      case "movimentacoes": await renderMovimentacoes(container); break;
      case "requisicoes": await renderRequisicoes(container); break;
      case "fornecedores": await renderFornecedores(container); break;
      case "funcionarios": await renderFuncionarios(container); break;
      case "setores": await renderSetores(container); break;
      case "relatorios": await renderRelatorios(container); break;
      default: container.innerHTML = `<div class="card">Seção desconhecida.</div>`;
    }
  } catch (err) {
    container.innerHTML = `<div class="alert alert-error">${escapeHtml(err.message)}</div>`;
  }
}

function formatRequisicaoStatus(status) {
  if (status === "APROVADO") return `<span class="badge badge-aprovado">Aprovada</span>`;
  if (status === "NEGADO") return `<span class="badge badge-negado">Rejeitada</span>`;
  return `<span class="badge badge-pendente">Pendente</span>`;
}

function formatRequisicaoItens(req) {
  const itens = Array.isArray(req.itens) ? req.itens : [];
  if (itens.length === 0) return "-";
  return itens.map((i) => `${escapeHtml(i.produtoNome)} (${i.quantidadeSolicitada})`).join(", ");
}

function filterRequisicoesList(reqs, statusFilter, query, setorFilter = "TODOS") {
  const q = String(query || "").trim().toLowerCase();
  return reqs.filter((r) => {
    if (statusFilter && statusFilter !== "TODOS" && r.status !== statusFilter) {
      return false;
    }
    if (setorFilter && setorFilter !== "TODOS" && (r.setorNome || "") !== setorFilter) {
      return false;
    }
    if (!q) return true;
    const itensText = (r.itens || []).map((i) => i.produtoNome || "").join(" ");
    const haystack = [
      String(r.idRequisicao ?? ""),
      r.setorNome || "",
      r.funcionarioNome || "",
      r.motivo || "",
      r.codigoRetirada || "",
      itensText
    ].join(" ").toLowerCase();
    return haystack.includes(q);
  });
}

async function renderDashboard(container) {
  const d = await api.get("/api/dashboard/summary");
  container.innerHTML = `
    <h2>Visão Geral do Sistema</h2>
    <div class="grid-cards">
      <div class="card"><div class="kpi-label">Produtos</div><div class="kpi-value">${d.totalProdutos}</div></div>
      <div class="card"><div class="kpi-label">Estoque Baixo</div><div class="kpi-value">${d.estoqueBaixo}</div></div>
      <div class="card"><div class="kpi-label">Requisições Pendentes</div><div class="kpi-value">${d.requisicoesPendentes}</div></div>
      <div class="card"><div class="kpi-label">Funcionários</div><div class="kpi-value">${d.totalFuncionarios}</div></div>
    </div>
    <div class="card">
      <h3>Atividades Recentes</h3>
      <ul>${(d.atividades || []).map((a) => `<li>${escapeHtml(a)}</li>`).join("") || "<li>Sem atividades recentes.</li>"}</ul>
    </div>
  `;
}

async function renderProdutos(container) {
  const produtos = await api.get("/api/v1/produtos");
  container.innerHTML = `
    <h2>Produtos</h2>
    <div class="card">
      <h3>Novo Produto</h3>
      <form id="formProduto" class="form-grid">
        <div class="field-wide"><label>Nome</label><input name="nome" required /></div>
        <div><label>Código de Barras</label><input name="codigoBarras" required /></div>
        <div><label>Valor Unitário (R$)</label><input name="valorUnitario" type="number" step="0.01" required /></div>
        <div><label>Garantia (meses)</label><input name="garantia" type="number" min="0" value="0" /></div>
        <div><label>Classificação</label>
          <select name="classificacao">
            <option value="CONSUMO">CONSUMO</option>
            <option value="LIMPEZA">LIMPEZA</option>
            <option value="REPARO">REPARO</option>
          </select>
        </div>
        <div class="form-actions"><button type="submit" class="btn btn-primary">Cadastrar</button></div>
      </form>
    </div>
    <div class="card">
      <div class="table-wrap">
      <table>
        <thead><tr><th>ID</th><th>Nome</th><th>Código</th><th>Classificação</th><th>Valor</th><th>Estoque</th><th>Ações</th></tr></thead>
        <tbody>
          ${produtos.map((p) => `
            <tr>
              <td>${p.idProduto}</td>
              <td>${escapeHtml(p.nome)}</td>
              <td>${escapeHtml(p.codigoBarras)}</td>
              <td>${escapeHtml(p.classificacao)}</td>
              <td>R$ ${p.valorUnitario}</td>
              <td>${p.quantidadeTotal}</td>
              <td><button class="btn btn-danger btn-sm btn-del-prod" data-id="${p.idProduto}">Excluir</button></td>
            </tr>`).join("")}
        </tbody>
      </table>
      </div>
    </div>
  `;
  container.querySelector("#formProduto").addEventListener("submit", async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target);
    try {
      await api.post("/api/v1/produtos", {
        nome: fd.get("nome"),
        codigoBarras: fd.get("codigoBarras"),
        valorUnitario: Number(fd.get("valorUnitario")),
        garantia: Number(fd.get("garantia") || 0),
        classificacao: fd.get("classificacao")
      });
      showToast("Produto cadastrado com sucesso.");
      renderProdutos(container);
    } catch (err) { showToast(err.message, true); }
  });
  container.querySelectorAll(".btn-del-prod").forEach((btn) => {
    btn.addEventListener("click", async () => {
      try {
        await api.delete(`/api/v1/produtos/${btn.dataset.id}`);
        showToast("Produto removido.");
        renderProdutos(container);
      } catch (err) { showToast(err.message, true); }
    });
  });
}

async function renderInventario(container) {
  const [lotes, produtos, fornecedores, setores] = await Promise.all([
    api.get("/api/v1/lotes"),
    api.get("/api/v1/produtos"),
    api.get("/api/v1/fornecedores").catch(() => []),
    api.get("/api/v1/setores").catch(() => [])
  ]);

  container.innerHTML = `
    <h2>Lotes & Inventário</h2>
    <div class="card">
      <h3>Cadastrar Lote</h3>
      <form id="formLote" class="form-grid">
        <div><label>Número do Lote</label><input name="numeroLote" type="number" required /></div>
        <div><label>Produto</label><select name="produtoId">${produtos.map((p) => `<option value="${p.idProduto}">${escapeHtml(p.nome)}</option>`).join("")}</select></div>
        <div><label>Fornecedor</label><select name="fornecedorId">${fornecedores.map((f) => `<option value="${f.idFornecedor}">${escapeHtml(f.razaoSocial)}</option>`).join("")}</select></div>
        <div><label>Fabricação</label><input name="dataFabricacao" type="date" required /></div>
        <div><label>Validade</label><input name="dataValidade" type="date" required /></div>
        <div><label>Quantidade</label><input name="quantidade" type="number" min="1" required /></div>
        <div class="form-actions"><button type="submit" class="btn btn-primary">Criar Lote</button></div>
      </form>
    </div>
    <div class="card">
      <h3>Movimentar Lote (Entrada / Saída)</h3>
      <form id="formMov" class="form-grid">
        <div class="field-wide"><label>Lote</label><select name="loteId">${lotes.map((l) => `<option value="${l.idLote}">#${l.numeroLote} - ${escapeHtml(l.produtoNome)} (${l.quantidade})</option>`).join("")}</select></div>
        <div><label>Tipo</label><select name="tipo"><option value="entrada">Entrada</option><option value="saida">Saída</option></select></div>
        <div><label>Quantidade</label><input name="quantidade" type="number" min="1" required /></div>
        <div><label>Setor (Saída)</label><select name="setorId">${setores.map((s) => `<option value="${s.idSetor}">${escapeHtml(s.nomeSetor)}</option>`).join("")}</select></div>
        <div class="field-wide"><label>Descrição</label><input name="descricao" value="Movimentação de estoque" /></div>
        <div class="form-actions"><button type="submit" class="btn btn-success">Registrar</button></div>
      </form>
    </div>
    <div class="card">
      <div class="table-wrap">
      <table>
        <thead><tr><th>Lote</th><th>Produto</th><th>Fornecedor</th><th>Validade</th><th>Quantidade</th></tr></thead>
        <tbody>
          ${lotes.map((l) => `<tr><td>${l.numeroLote}</td><td>${escapeHtml(l.produtoNome)}</td><td>${escapeHtml(l.fornecedorNome)}</td><td>${l.dataValidade}</td><td>${l.quantidade}</td></tr>`).join("")}
        </tbody>
      </table>
      </div>
    </div>
  `;

  container.querySelector("#formLote").addEventListener("submit", async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target);
    try {
      await api.post("/api/v1/lotes", {
        numeroLote: Number(fd.get("numeroLote")),
        produtoId: Number(fd.get("produtoId")),
        fornecedorId: Number(fd.get("fornecedorId")),
        dataFabricacao: fd.get("dataFabricacao"),
        dataValidade: fd.get("dataValidade"),
        quantidade: Number(fd.get("quantidade"))
      });
      showToast("Lote criado.");
      renderInventario(container);
    } catch (err) { showToast(err.message, true); }
  });

  container.querySelector("#formMov").addEventListener("submit", async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target);
    const tipo = fd.get("tipo");
    try {
      if (tipo === "entrada") {
        await api.post("/api/v1/movimentacoes/entrada", {
          loteId: Number(fd.get("loteId")),
          quantidade: Number(fd.get("quantidade")),
          descricao: fd.get("descricao")
        });
      } else {
        await api.post("/api/v1/movimentacoes/saida", {
          loteId: Number(fd.get("loteId")),
          quantidade: Number(fd.get("quantidade")),
          setorId: Number(fd.get("setorId") || 1),
          observacoes: fd.get("descricao")
        });
      }
      showToast("Movimentação registrada.");
      renderInventario(container);
    } catch (err) { showToast(err.message, true); }
  });
}

async function renderMovimentacoes(container) {
  const movs = await api.get("/api/v1/movimentacoes");
  container.innerHTML = `
    <h2>Histórico de Movimentações</h2>
    <div class="card">
      <div class="table-wrap">
      <table>
        <thead><tr><th>ID</th><th>Data</th><th>Tipo</th><th>Produto</th><th>Qtd</th><th>Descrição</th><th>Executor</th></tr></thead>
        <tbody>
          ${movs.map((m) => `<tr><td>${m.idMovimentacao}</td><td>${m.dataMovimentacao}</td><td><span class="badge ${m.tipo === "ENTRADA" ? "badge-aprovado" : "badge-pendente"}">${escapeHtml(m.tipo)}</span></td><td>${escapeHtml(m.produtoNome)}</td><td>${m.quantidade}</td><td>${escapeHtml(m.descricao)}</td><td>${escapeHtml(m.executorNome)}</td></tr>`).join("")}
        </tbody>
      </table>
      </div>
    </div>
  `;
}

async function renderRequisicoes(container) {
  const [reqs, produtos] = await Promise.all([
    api.get(currentUser.cargo === "FINANCEIRO" ? "/api/v1/requisicoes/minhas" : "/api/v1/requisicoes"),
    api.get("/api/v1/produtos")
  ]);

  const canCreate = currentUser.cargo === "FINANCEIRO" || currentUser.cargo === "GERENTE";
  const canApprove = currentUser.cargo === "GERENTE";
  const canWithdraw = currentUser.cargo === "ALMOXARIFADO" || currentUser.cargo === "GERENTE";

  const total = reqs.length;
  const pendentes = reqs.filter((r) => r.status === "PENDENTE").length;
  const aprovadas = reqs.filter((r) => r.status === "APROVADO").length;
  const rejeitadas = reqs.filter((r) => r.status === "NEGADO").length;
  const setoresUnicos = [...new Set(reqs.map((r) => r.setorNome).filter(Boolean))].sort((a, b) => a.localeCompare(b, "pt-BR"));
  if (reqFilterSetor !== "TODOS" && !setoresUnicos.includes(reqFilterSetor)) {
    reqFilterSetor = "TODOS";
  }
  const showSetorFilter = setoresUnicos.length > 0 && currentUser.cargo !== "FINANCEIRO";

  container.innerHTML = `
    <h2>Requisições de Materiais</h2>
    ${canCreate ? `
    <div class="card">
      <h3>Nova Requisição</h3>
      <form id="formReq" class="form-grid">
        <div><label>Produto</label><select name="produtoId">${produtos.map((p) => `<option value="${p.idProduto}">${escapeHtml(p.nome)}</option>`).join("")}</select></div>
        <div><label>Quantidade</label><input name="quantidade" type="number" min="1" value="1" required /></div>
        <div class="field-wide"><label>Motivo</label><input name="motivo" required placeholder="Justificativa da solicitação" /></div>
        <div class="form-actions"><button type="submit" class="btn btn-primary">Solicitar</button></div>
      </form>
    </div>` : ""}
    ${canWithdraw ? `
    <div class="card">
      <h3>Validar Retirada por Código</h3>
      <form id="formRetirar" class="form-grid">
        <div><label>Código de Retirada</label><input name="codigo" placeholder="RET-XXXXXX" required /></div>
        <div class="form-actions"><button type="submit" class="btn btn-success">Confirmar Retirada</button></div>
      </form>
    </div>` : ""}
    <div class="card">
      <div class="req-card-header">
        <h3>Lista de Requisições</h3>
        <div class="req-header-meta">
          <span id="reqCountLabel" class="count-pill"></span>
          <button type="button" id="btnLimparFiltrosReq" class="btn-link hidden">Limpar filtros</button>
        </div>
      </div>
      <div class="req-filter-panel">
        <div class="status-tabs" id="reqStatusTabs">
          <button type="button" class="status-tab ${reqFilterStatus === "TODOS" ? "active" : ""}" data-status="TODOS"><span class="status-dot dot-all"></span>Todas <span class="tab-count">${total}</span></button>
          <button type="button" class="status-tab ${reqFilterStatus === "PENDENTE" ? "active" : ""}" data-status="PENDENTE"><span class="status-dot dot-pendente"></span>Pendentes <span class="tab-count">${pendentes}</span></button>
          <button type="button" class="status-tab ${reqFilterStatus === "APROVADO" ? "active" : ""}" data-status="APROVADO"><span class="status-dot dot-aprovado"></span>Aprovadas <span class="tab-count">${aprovadas}</span></button>
          <button type="button" class="status-tab ${reqFilterStatus === "NEGADO" ? "active" : ""}" data-status="NEGADO"><span class="status-dot dot-negado"></span>Rejeitadas <span class="tab-count">${rejeitadas}</span></button>
        </div>
        <div class="req-filter-fields ${showSetorFilter ? "" : "single-col"}">
          <div class="filter-field">
            <label for="reqFilterSearch">Buscar requisição</label>
            <div class="search-input-wrap">
              <svg class="search-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                <circle cx="11" cy="11" r="8"></circle>
                <line x1="21" y1="21" x2="16.65" y2="16.65"></line>
              </svg>
              <input id="reqFilterSearch" type="search" value="${escapeHtml(reqFilterQuery)}" placeholder="ID, produto, solicitante, motivo ou código..." />
            </div>
          </div>
          ${showSetorFilter ? `
          <div class="filter-field">
            <label for="reqFilterSetor">Setor</label>
            <select id="reqFilterSetor">
              <option value="TODOS" ${reqFilterSetor === "TODOS" ? "selected" : ""}>Todos os setores</option>
              ${setoresUnicos.map((s) => `<option value="${escapeHtml(s)}" ${reqFilterSetor === s ? "selected" : ""}>${escapeHtml(s)}</option>`).join("")}
            </select>
          </div>` : ""}
        </div>
      </div>
      <div class="table-wrap">
      <table>
        <thead><tr><th>ID</th><th>Data</th><th>Status</th><th>Produto (Qtd)</th><th>Setor</th><th>Solicitante</th><th>Motivo</th><th>Código</th><th>Ações</th></tr></thead>
        <tbody id="reqTableBody"></tbody>
      </table>
      </div>
    </div>
  `;

  const renderRows = () => {
    const filtered = filterRequisicoesList(reqs, reqFilterStatus, reqFilterQuery, reqFilterSetor);
    const countLabel = container.querySelector("#reqCountLabel");
    if (countLabel) {
      countLabel.textContent = filtered.length === reqs.length
        ? `${reqs.length} ${reqs.length === 1 ? "requisição" : "requisições"}`
        : `${filtered.length} de ${reqs.length}`;
    }
    const clearBtn = container.querySelector("#btnLimparFiltrosReq");
    if (clearBtn) {
      const hasActiveFilter = reqFilterStatus !== "TODOS" || reqFilterSetor !== "TODOS" || reqFilterQuery.trim() !== "";
      clearBtn.classList.toggle("hidden", !hasActiveFilter);
    }
    const tbody = container.querySelector("#reqTableBody");
    if (filtered.length === 0) {
      tbody.innerHTML = `<tr><td colspan="9" class="muted">Nenhuma requisição encontrada para o filtro selecionado.</td></tr>`;
      return;
    }
    tbody.innerHTML = filtered.map((r) => `
      <tr>
        <td class="col-nowrap">#${r.idRequisicao}</td>
        <td class="col-nowrap">${r.dataRequisicao}</td>
        <td class="col-nowrap">${formatRequisicaoStatus(r.status)}</td>
        <td>${formatRequisicaoItens(r)}</td>
        <td>${escapeHtml(r.setorNome)}</td>
        <td>${escapeHtml(r.funcionarioNome)}</td>
        <td>${escapeHtml(r.motivo)}</td>
        <td class="col-nowrap">${escapeHtml(r.codigoRetirada || "-")} ${r.codigoUtilizado ? "(Usado)" : ""}</td>
        <td class="actions-cell">
          ${canApprove && r.status === "PENDENTE"
            ? `<button class="btn btn-success btn-sm btn-apr" data-id="${r.idRequisicao}">Aprovar</button>
               <button class="btn btn-danger btn-sm btn-rej" data-id="${r.idRequisicao}">Rejeitar</button>`
            : "-"}
        </td>
      </tr>`).join("");

    tbody.querySelectorAll(".btn-apr").forEach((b) => b.addEventListener("click", async () => {
      try { await api.post(`/api/v1/requisicoes/${b.dataset.id}/aprovar`); showToast("Requisição aprovada."); renderRequisicoes(container); }
      catch (err) { showToast(err.message, true); }
    }));
    tbody.querySelectorAll(".btn-rej").forEach((b) => b.addEventListener("click", async () => {
      try { await api.post(`/api/v1/requisicoes/${b.dataset.id}/rejeitar`); showToast("Requisição rejeitada."); renderRequisicoes(container); }
      catch (err) { showToast(err.message, true); }
    }));
  };

  const syncFilterControls = () => {
    container.querySelectorAll("#reqStatusTabs .status-tab").forEach((btn) => {
      btn.classList.toggle("active", btn.dataset.status === reqFilterStatus);
    });
    const selSetor = container.querySelector("#reqFilterSetor");
    if (selSetor) selSetor.value = reqFilterSetor;
    const inp = container.querySelector("#reqFilterSearch");
    if (inp && inp.value !== reqFilterQuery) inp.value = reqFilterQuery;
  };

  container.querySelectorAll("#reqStatusTabs .status-tab").forEach((btn) => {
    btn.addEventListener("click", () => {
      reqFilterStatus = btn.dataset.status;
      syncFilterControls();
      renderRows();
    });
  });
  const selSetor = container.querySelector("#reqFilterSetor");
  if (selSetor) {
    selSetor.addEventListener("change", (e) => {
      reqFilterSetor = e.target.value;
      renderRows();
    });
  }
  container.querySelector("#reqFilterSearch").addEventListener("input", (e) => {
    reqFilterQuery = e.target.value;
    renderRows();
  });
  container.querySelector("#btnLimparFiltrosReq").addEventListener("click", () => {
    reqFilterStatus = "TODOS";
    reqFilterSetor = "TODOS";
    reqFilterQuery = "";
    syncFilterControls();
    renderRows();
  });

  renderRows();

  const formReq = container.querySelector("#formReq");
  if (formReq) {
    formReq.addEventListener("submit", async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      try {
        await api.post("/api/v1/requisicoes", {
          motivo: fd.get("motivo"),
          itens: [{ produtoId: Number(fd.get("produtoId")), quantidadeSolicitada: Number(fd.get("quantidade")) }]
        });
        showToast("Requisição enviada.");
        renderRequisicoes(container);
      } catch (err) { showToast(err.message, true); }
    });
  }
  const formRet = container.querySelector("#formRetirar");
  if (formRet) {
    formRet.addEventListener("submit", async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      try {
        await api.post("/api/v1/requisicoes/retirar", { codigoRetirada: fd.get("codigo") });
        showToast("Retirada confirmada.");
        renderRequisicoes(container);
      } catch (err) { showToast(err.message, true); }
    });
  }
}

async function renderFornecedores(container) {
  const lista = await api.get("/api/v1/fornecedores");
  container.innerHTML = `
    <h2>Fornecedores</h2>
    <div class="card">
      <form id="formForn" class="form-grid">
        <div><label>CNPJ</label><input name="cnpj" required /></div>
        <div class="field-wide"><label>Razão Social</label><input name="razaoSocial" required /></div>
        <div><label>E-mail</label><input name="email" type="email" required /></div>
        <div><label>Telefone (11 dígitos)</label><input name="telefone" required /></div>
        <div><label>CEP</label><input name="cep" required /></div>
        <div class="field-wide"><label>Rua</label><input name="rua" required /></div>
        <div><label>Número</label><input name="numero" maxlength="20" placeholder="Opcional" /></div>
        <div><label>Bairro</label><input name="bairro" required /></div>
        <div><label>Cidade</label><input name="cidade" required /></div>
        <div><label>UF</label><input name="estado" maxlength="2" required /></div>
        <div class="form-actions"><button type="submit" class="btn btn-primary">Cadastrar</button></div>
      </form>
    </div>
    <div class="card">
      <div class="table-wrap">
      <table>
        <thead><tr><th>CNPJ</th><th>Razão Social</th><th>E-mail</th><th>Cidade/UF</th><th>Ações</th></tr></thead>
        <tbody>${lista.map((f) => `<tr><td>${escapeHtml(f.cnpj)}</td><td>${escapeHtml(f.razaoSocial)}</td><td>${escapeHtml(f.email)}</td><td>${escapeHtml(f.cidade)}/${escapeHtml(f.estado)}</td><td><button class="btn btn-danger btn-sm btn-del-forn" data-cnpj="${escapeHtml(f.cnpj)}">Excluir</button></td></tr>`).join("")}</tbody>
      </table>
      </div>
    </div>
  `;
  container.querySelector("#formForn").addEventListener("submit", async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target);
    try {
      await api.post("/api/v1/fornecedores", {
        cnpj: fd.get("cnpj"), razaoSocial: fd.get("razaoSocial"), email: fd.get("email"), telefone: fd.get("telefone"),
        endereco: { cep: fd.get("cep"), rua: fd.get("rua"), numero: fd.get("numero") || "S/N", bairro: fd.get("bairro"), cidade: fd.get("cidade"), estado: fd.get("estado") }
      });
      showToast("Fornecedor cadastrado.");
      renderFornecedores(container);
    } catch (err) { showToast(err.message, true); }
  });
  container.querySelectorAll(".btn-del-forn").forEach((b) => b.addEventListener("click", async () => {
    try { await api.delete(`/api/v1/fornecedores/${b.dataset.cnpj}`); showToast("Removido."); renderFornecedores(container); }
    catch (err) { showToast(err.message, true); }
  }));
}

async function renderFuncionarios(container) {
  const [lista, setores] = await Promise.all([api.get("/api/v1/funcionarios"), api.get("/api/v1/setores")]);
  container.innerHTML = `
    <h2>Funcionários</h2>
    <div class="card">
      <form id="formFunc" class="form-grid">
        <div class="field-wide"><label>Nome</label><input name="nome" required /></div>
        <div><label>CPF</label><input name="cpf" required /></div>
        <div><label>E-mail</label><input name="email" type="email" required /></div>
        <div><label>Senha</label><input name="senha" type="password" required /></div>
        <div><label>Cargo</label><select name="cargo"><option value="FINANCEIRO">FINANCEIRO</option><option value="ALMOXARIFADO">ALMOXARIFADO</option><option value="GERENTE">GERENTE</option></select></div>
        <div><label>Setor</label><select name="setorId">${setores.map((s) => `<option value="${s.idSetor}">${escapeHtml(s.nomeSetor)}</option>`).join("")}</select></div>
        <div><label>Telefone</label><input name="telefone" required /></div>
        <div><label>CEP</label><input name="cep" required /></div>
        <div class="field-wide"><label>Rua</label><input name="rua" required /></div>
        <div><label>Número</label><input name="numero" maxlength="20" placeholder="Opcional" /></div>
        <div><label>Bairro</label><input name="bairro" required /></div>
        <div><label>Cidade</label><input name="cidade" required /></div>
        <div><label>UF</label><input name="estado" maxlength="2" required /></div>
        <div class="form-actions"><button type="submit" class="btn btn-primary">Cadastrar</button></div>
      </form>
    </div>
    <div class="card">
      <div class="table-wrap">
      <table>
        <thead><tr><th>Nome</th><th>CPF</th><th>Cargo</th><th>Status</th><th>Ação</th></tr></thead>
        <tbody>${lista.map((f) => `<tr><td>${escapeHtml(f.nome)}</td><td>${escapeHtml(f.cpf)}</td><td>${escapeHtml(f.cargo)}</td><td><span class="badge ${f.ativo ? "badge-aprovado" : "badge-negado"}">${f.ativo ? "Ativo" : "Inativo"}</span></td><td><button class="btn btn-secondary btn-sm btn-toggle-func" data-id="${f.idFuncionario}">${f.ativo ? "Desativar" : "Ativar"}</button></td></tr>`).join("")}</tbody>
      </table>
      </div>
    </div>
  `;
  container.querySelector("#formFunc").addEventListener("submit", async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target);
    try {
      await api.post("/api/v1/funcionarios", {
        nome: fd.get("nome"), cpf: fd.get("cpf"), email: fd.get("email"), senha: fd.get("senha"),
        cargo: fd.get("cargo"), setorId: Number(fd.get("setorId")), telefone: fd.get("telefone"),
        endereco: { cep: fd.get("cep"), rua: fd.get("rua"), numero: fd.get("numero") || "S/N", bairro: fd.get("bairro"), cidade: fd.get("cidade"), estado: fd.get("estado") }
      });
      showToast("Funcionário cadastrado.");
      renderFuncionarios(container);
    } catch (err) { showToast(err.message, true); }
  });
  container.querySelectorAll(".btn-toggle-func").forEach((b) => b.addEventListener("click", async () => {
    try { await api.patch(`/api/v1/funcionarios/${b.dataset.id}/status`); showToast("Status alterado."); renderFuncionarios(container); }
    catch (err) { showToast(err.message, true); }
  }));
}

async function renderSetores(container) {
  const lista = await api.get("/api/v1/setores");
  container.innerHTML = `
    <h2>Setores</h2>
    <div class="card">
      <h3>Cadastrar Novo Setor</h3>
      <form id="formSetor" class="form-grid">
        <div class="field-wide"><label>Nome do Setor</label><input name="nomeSetor" maxlength="45" placeholder="Ex.: Almoxarifado Central" required /></div>
        <div><label>Tipo do Setor (opcional)</label>
          <select name="tipoSetor">
            <option value="SETOR_GERAL" selected>Geral / Padrão</option>
            <option value="SETOR_OPERACIONAL">Operacional</option>
            <option value="SETOR_ADMINISTRATIVO">Administrativo</option>
            <option value="SETOR_GERENCIA">Gerência</option>
            <option value="SETOR_ALMOXARIFE">Almoxarifado</option>
            <option value="SETOR_FINANCEIRO">Financeiro</option>
          </select>
        </div>
        <div><label>Capacidade</label><input name="capacidade" type="number" min="0" value="50" required /></div>
        <div><label>CEP</label><input name="cep" maxlength="9" placeholder="50000-000" required /></div>
        <div class="field-wide"><label>Rua</label><input name="rua" maxlength="45" required /></div>
        <div><label>Número</label><input name="numero" maxlength="20" placeholder="Opcional" /></div>
        <div><label>Bairro</label><input name="bairro" maxlength="45" required /></div>
        <div><label>Cidade</label><input name="cidade" maxlength="45" required /></div>
        <div><label>UF</label><input name="estado" maxlength="2" placeholder="PE" required /></div>
        <div class="form-actions"><button type="submit" class="btn btn-primary">Cadastrar Setor</button></div>
      </form>
    </div>
    <div class="card">
      <button id="btnSetoresPadrao" class="btn btn-success">Gerar Setores Padrão (Gerência, Almoxarifado, Financeiro)</button>
    </div>
    <div class="card">
      <div class="table-wrap">
      <table>
        <thead><tr><th>ID</th><th>Nome</th><th>Tipo</th><th>Capacidade</th><th>Cidade/UF</th><th>Ação</th></tr></thead>
        <tbody>${lista.map((s) => `<tr><td>${s.idSetor}</td><td>${escapeHtml(s.nomeSetor)}</td><td>${escapeHtml(s.tipoSetorDescricao || s.tipoSetor)}</td><td>${s.capacidade}</td><td>${escapeHtml(s.cidade)}/${escapeHtml(s.estado)}</td><td><button class="btn btn-danger btn-sm btn-del-setor" data-id="${s.idSetor}">Excluir</button></td></tr>`).join("")}</tbody>
      </table>
      </div>
    </div>
  `;
  container.querySelector("#formSetor").addEventListener("submit", async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target);
    const nomeSetor = String(fd.get("nomeSetor") || "").trim().replace(/\s+/g, " ");
    const duplicado = lista.some((s) => normalizarChaveTexto(s.nomeSetor) === normalizarChaveTexto(nomeSetor));
    if (duplicado) {
      showToast("Já existe um setor cadastrado com esse nome.", true);
      e.target.querySelector('input[name="nomeSetor"]')?.focus();
      return;
    }
    try {
      await api.post("/api/v1/setores", {
        nomeSetor,
        tipoSetor: fd.get("tipoSetor"),
        capacidade: Number(fd.get("capacidade")),
        endereco: {
          cep: fd.get("cep"),
          rua: fd.get("rua"),
          numero: fd.get("numero") || "S/N",
          bairro: fd.get("bairro"),
          cidade: fd.get("cidade"),
          estado: String(fd.get("estado") || "").toUpperCase()
        }
      });
      showToast("Setor cadastrado com sucesso.");
      renderSetores(container);
    } catch (err) { showToast(err.message, true); }
  });
  container.querySelector("#btnSetoresPadrao").addEventListener("click", async () => {
    try { await api.post("/api/v1/setores/padrao"); showToast("Setores padrão verificados/criados."); renderSetores(container); }
    catch (err) { showToast(err.message, true); }
  });
  container.querySelectorAll(".btn-del-setor").forEach((b) => b.addEventListener("click", async () => {
    try { await api.delete(`/api/v1/setores/${b.dataset.id}`); showToast("Setor removido."); renderSetores(container); }
    catch (err) { showToast(err.message, true); }
  }));
}

async function renderRelatorios(container) {
  const lista = await api.get("/api/v1/relatorios");
  container.innerHTML = `
    <h2>Relatórios Financeiros</h2>
    <div class="card">
      <form id="formRel" class="form-grid">
        <div class="field-wide"><label>Descrição</label><input name="descricao" required placeholder="Fechamento mensal" /></div>
        <div><label>Início</label><input name="dataInicio" type="date" required /></div>
        <div><label>Fim</label><input name="dataFim" type="date" required /></div>
        <div class="form-actions"><button type="submit" class="btn btn-primary">Gerar Relatório</button></div>
      </form>
    </div>
    <div class="card">
      <div class="table-wrap">
      <table>
        <thead><tr><th>ID</th><th>Emissão</th><th>Descrição</th><th>Entradas</th><th>Saídas</th><th>Ações</th></tr></thead>
        <tbody>${lista.map((r) => `<tr><td>${r.idRelatorio}</td><td>${r.dataEmissao}</td><td>${escapeHtml(r.descricao)}</td><td>R$ ${r.valorTotalEntrada}</td><td>R$ ${r.valorTotalSaida}</td><td class="actions-cell"><button class="btn btn-secondary btn-sm btn-pdf" data-id="${r.idRelatorio}">PDF</button> <button class="btn btn-danger btn-sm btn-del-rel" data-id="${r.idRelatorio}">Excluir</button></td></tr>`).join("")}</tbody>
      </table>
      </div>
    </div>
  `;
  container.querySelector("#formRel").addEventListener("submit", async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target);
    try {
      await api.post("/api/v1/relatorios", {
        descricao: fd.get("descricao"), dataInicio: fd.get("dataInicio"), dataFim: fd.get("dataFim")
      });
      showToast("Relatório emitido.");
      renderRelatorios(container);
    } catch (err) { showToast(err.message, true); }
  });
  container.querySelectorAll(".btn-pdf").forEach((b) => b.addEventListener("click", async () => {
    try {
      const resp = await api.request(`/api/v1/relatorios/${b.dataset.id}/pdf`, { method: "GET", rawResponse: true });
      const blob = await resp.blob();
      const url = URL.createObjectURL(blob);
      window.open(url, "_blank");
    } catch (err) { showToast(err.message, true); }
  }));
  container.querySelectorAll(".btn-del-rel").forEach((b) => b.addEventListener("click", async () => {
    try { await api.delete(`/api/v1/relatorios/${b.dataset.id}`); showToast("Relatório excluído."); renderRelatorios(container); }
    catch (err) { showToast(err.message, true); }
  }));
}

async function restoreSession() {
  if (!api.getToken()) return;
  try {
    currentUser = await api.get("/api/auth/me");
    enterAuthenticatedApp();
  } catch (_) {
    api.setToken("");
  }
}

function enterAuthenticatedApp() {
  el("loginView").classList.add("hidden");
  el("appShell").classList.remove("hidden");
  el("btnLogout").classList.remove("hidden");
  el("userName").textContent = currentUser.nome;
  el("userCargo").textContent = currentUser.cargo;
  currentView = "dashboard";
  renderSidebar();
  loadCurrentView();
}

el("loginForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  el("loginError").classList.add("hidden");
  try {
    const resp = await api.post("/api/auth/login", {
      cpf: el("loginCpf").value,
      senha: el("loginSenha").value
    });
    api.setToken(resp.token);
    currentUser = resp.user;
    enterAuthenticatedApp();
  } catch (err) {
    el("loginError").textContent = err.message;
    el("loginError").classList.remove("hidden");
  }
});

el("btnLogout").addEventListener("click", async () => {
  try { await api.post("/api/auth/logout"); } catch (_) {}
  api.setToken("");
  currentUser = null;
  el("appShell").classList.add("hidden");
  el("btnLogout").classList.add("hidden");
  el("loginView").classList.remove("hidden");
});

(async function init() {
  await api.loadExternalConfigJson();
  api.subscribe(renderClusterBar);
  api.startHealthPolling();
  await restoreSession();
})();
