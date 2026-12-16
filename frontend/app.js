import { ClusterApiClient } from "./api-client.js";

const api = new ClusterApiClient(window.ESTOQUE_CONFIG);
let currentUser = null;
let currentView = "dashboard";
let monitorTimer = null;

const el = (id) => document.getElementById(id);

function escapeHtml(val) {
  return String(val ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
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
  const leaderEl = el("leaderIndicator");
  const activeEl = el("activeNodeIndicator");
  const degradedBanner = el("degradedBanner");

  if (snap.reconnecting) {
    pill.textContent = `Reconectando (0/${snap.totalCount} nós)`;
    pill.className = "status-pill status-err";
    degradedBanner.classList.add("hidden");
  } else if (snap.degradedReadOnly) {
    pill.textContent = `Degradado Somente Leitura (${snap.healthyCount}/${snap.totalCount})`;
    pill.className = "status-pill status-warn";
    degradedBanner.classList.remove("hidden");
  } else if (snap.healthyCount === snap.totalCount) {
    pill.textContent = `Online (${snap.healthyCount}/${snap.totalCount} nós)`;
    pill.className = "status-pill status-ok";
    degradedBanner.classList.add("hidden");
  } else {
    pill.textContent = `Online com Quórum (${snap.healthyCount}/${snap.totalCount} nós)`;
    pill.className = "status-pill status-ok";
    degradedBanner.classList.add("hidden");
  }

  leaderEl.textContent = `Líder: ${snap.leaderId || "Eleição em curso"}`;
  activeEl.textContent = `Último nó: ${snap.lastActiveNode || "-"}`;

  const preview = el("loginNodesPreview");
  if (preview) {
    preview.innerHTML = snap.nodes
      .map((n) => `<div>${escapeHtml(n.id)} (${escapeHtml(n.url)}): <strong>${n.healthy ? `${escapeHtml(n.role)} • ${n.latencyMs}ms` : escapeHtml(n.lastError || "Offline")}</strong></div>`)
      .join("");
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
      { id: "relatorios", label: "Relatórios" },
      { id: "cluster", label: "Monitoramento Cluster" }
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
  if (monitorTimer) {
    clearInterval(monitorTimer);
    monitorTimer = null;
  }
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
      case "cluster":
        await renderClusterMonitor(container);
        monitorTimer = setInterval(() => {
          if (currentView === "cluster" && currentUser) renderClusterMonitor(container);
        }, 4000);
        break;
      default: container.innerHTML = `<div class="card">Seção desconhecida.</div>`;
    }
  } catch (err) {
    container.innerHTML = `<div class="alert alert-error">${escapeHtml(err.message)}</div>`;
  }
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
        <div><label>Nome</label><input name="nome" required /></div>
        <div><label>Código de Barras</label><input name="codigoBarras" required /></div>
        <div><label>Valor Unitário (R$)</label><input name="valorUnitario" type="number" step="0.01" required /></div>
        <div><label>Garantia (dias)</label><input name="garantia" type="number" value="0" /></div>
        <div><label>Classificação</label>
          <select name="classificacao">
            <option value="CONSUMO">CONSUMO</option>
            <option value="LIMPEZA">LIMPEZA</option>
            <option value="REPARO">REPARO</option>
          </select>
        </div>
        <div><button type="submit" class="btn btn-primary">Cadastrar</button></div>
      </form>
    </div>
    <div class="card">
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
      showToast("Produto cadastrado e replicado por quórum.");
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
        <div><button type="submit" class="btn btn-primary">Criar Lote</button></div>
      </form>
    </div>
    <div class="card">
      <h3>Movimentar Lote (Entrada / Saída)</h3>
      <form id="formMov" class="form-grid">
        <div><label>Lote</label><select name="loteId">${lotes.map((l) => `<option value="${l.idLote}">#${l.numeroLote} - ${escapeHtml(l.produtoNome)} (${l.quantidade})</option>`).join("")}</select></div>
        <div><label>Tipo</label><select name="tipo"><option value="entrada">Entrada</option><option value="saida">Saída</option></select></div>
        <div><label>Quantidade</label><input name="quantidade" type="number" min="1" required /></div>
        <div><label>Setor (Saída)</label><select name="setorId">${setores.map((s) => `<option value="${s.idSetor}">${escapeHtml(s.nomeSetor)}</option>`).join("")}</select></div>
        <div><label>Descrição</label><input name="descricao" value="Movimentação de estoque" /></div>
        <div><button type="submit" class="btn btn-success">Registrar</button></div>
      </form>
    </div>
    <div class="card">
      <table>
        <thead><tr><th>Lote</th><th>Produto</th><th>Fornecedor</th><th>Validade</th><th>Quantidade</th></tr></thead>
        <tbody>
          ${lotes.map((l) => `<tr><td>${l.numeroLote}</td><td>${escapeHtml(l.produtoNome)}</td><td>${escapeHtml(l.fornecedorNome)}</td><td>${l.dataValidade}</td><td>${l.quantidade}</td></tr>`).join("")}
        </tbody>
      </table>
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
      <table>
        <thead><tr><th>ID</th><th>Data</th><th>Tipo</th><th>Produto</th><th>Qtd</th><th>Descrição</th><th>Executor</th></tr></thead>
        <tbody>
          ${movs.map((m) => `<tr><td>${m.idMovimentacao}</td><td>${m.dataMovimentacao}</td><td>${escapeHtml(m.tipo)}</td><td>${escapeHtml(m.produtoNome)}</td><td>${m.quantidade}</td><td>${escapeHtml(m.descricao)}</td><td>${escapeHtml(m.executorNome)}</td></tr>`).join("")}
        </tbody>
      </table>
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

  container.innerHTML = `
    <h2>Requisições de Materiais</h2>
    ${canCreate ? `
    <div class="card">
      <h3>Nova Requisição</h3>
      <form id="formReq" class="form-grid">
        <div><label>Produto</label><select name="produtoId">${produtos.map((p) => `<option value="${p.idProduto}">${escapeHtml(p.nome)}</option>`).join("")}</select></div>
        <div><label>Quantidade</label><input name="quantidade" type="number" min="1" value="1" required /></div>
        <div><label>Motivo</label><input name="motivo" required placeholder="Justificativa" /></div>
        <div><button type="submit" class="btn btn-primary">Solicitar</button></div>
      </form>
    </div>` : ""}
    ${canWithdraw ? `
    <div class="card">
      <h3>Validar Retirada por Código</h3>
      <form id="formRetirar" class="form-grid">
        <div><label>Código de Retirada</label><input name="codigo" placeholder="RET-XXXXXX" required /></div>
        <div><button type="submit" class="btn btn-success">Confirmar Retirada</button></div>
      </form>
    </div>` : ""}
    <div class="card">
      <table>
        <thead><tr><th>ID</th><th>Data</th><th>Status</th><th>Setor</th><th>Solicitante</th><th>Motivo</th><th>Código</th><th>Ações</th></tr></thead>
        <tbody>
          ${reqs.map((r) => `
            <tr>
              <td>#${r.idRequisicao}</td>
              <td>${r.dataRequisicao}</td>
              <td>${escapeHtml(r.status)}</td>
              <td>${escapeHtml(r.setorNome)}</td>
              <td>${escapeHtml(r.funcionarioNome)}</td>
              <td>${escapeHtml(r.motivo)}</td>
              <td>${escapeHtml(r.codigoRetirada || "-")} ${r.codigoUtilizado ? "(Usado)" : ""}</td>
              <td>
                ${canApprove && r.status === "PENDENTE"
                  ? `<button class="btn btn-success btn-sm btn-apr" data-id="${r.idRequisicao}">Aprovar</button>
                     <button class="btn btn-danger btn-sm btn-rej" data-id="${r.idRequisicao}">Rejeitar</button>`
                  : "-"}
              </td>
            </tr>`).join("")}
        </tbody>
      </table>
    </div>
  `;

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
  container.querySelectorAll(".btn-apr").forEach((b) => b.addEventListener("click", async () => {
    try { await api.post(`/api/v1/requisicoes/${b.dataset.id}/aprovar`); showToast("Aprovada."); renderRequisicoes(container); }
    catch (err) { showToast(err.message, true); }
  }));
  container.querySelectorAll(".btn-rej").forEach((b) => b.addEventListener("click", async () => {
    try { await api.post(`/api/v1/requisicoes/${b.dataset.id}/rejeitar`); showToast("Rejeitada."); renderRequisicoes(container); }
    catch (err) { showToast(err.message, true); }
  }));
}

async function renderFornecedores(container) {
  const lista = await api.get("/api/v1/fornecedores");
  container.innerHTML = `
    <h2>Fornecedores</h2>
    <div class="card">
      <form id="formForn" class="form-grid">
        <div><label>CNPJ</label><input name="cnpj" required /></div>
        <div><label>Razão Social</label><input name="razaoSocial" required /></div>
        <div><label>E-mail</label><input name="email" type="email" required /></div>
        <div><label>Telefone (11 dígitos)</label><input name="telefone" required /></div>
        <div><label>CEP</label><input name="cep" required /></div>
        <div><label>Rua</label><input name="rua" required /></div>
        <div><label>Bairro</label><input name="bairro" required /></div>
        <div><label>Cidade</label><input name="cidade" required /></div>
        <div><label>UF</label><input name="estado" maxlength="2" required /></div>
        <div><button type="submit" class="btn btn-primary">Cadastrar</button></div>
      </form>
    </div>
    <div class="card">
      <table>
        <thead><tr><th>CNPJ</th><th>Razão Social</th><th>E-mail</th><th>Cidade/UF</th><th>Ações</th></tr></thead>
        <tbody>${lista.map((f) => `<tr><td>${escapeHtml(f.cnpj)}</td><td>${escapeHtml(f.razaoSocial)}</td><td>${escapeHtml(f.email)}</td><td>${escapeHtml(f.cidade)}/${escapeHtml(f.estado)}</td><td><button class="btn btn-danger btn-sm btn-del-forn" data-cnpj="${escapeHtml(f.cnpj)}">Excluir</button></td></tr>`).join("")}</tbody>
      </table>
    </div>
  `;
  container.querySelector("#formForn").addEventListener("submit", async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target);
    try {
      await api.post("/api/v1/fornecedores", {
        cnpj: fd.get("cnpj"), razaoSocial: fd.get("razaoSocial"), email: fd.get("email"), telefone: fd.get("telefone"),
        endereco: { cep: fd.get("cep"), rua: fd.get("rua"), numero: "S/N", bairro: fd.get("bairro"), cidade: fd.get("cidade"), estado: fd.get("estado") }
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
        <div><label>Nome</label><input name="nome" required /></div>
        <div><label>CPF</label><input name="cpf" required /></div>
        <div><label>E-mail</label><input name="email" type="email" required /></div>
        <div><label>Senha</label><input name="senha" type="password" required /></div>
        <div><label>Cargo</label><select name="cargo"><option value="FINANCEIRO">FINANCEIRO</option><option value="ALMOXARIFADO">ALMOXARIFADO</option><option value="GERENTE">GERENTE</option></select></div>
        <div><label>Setor</label><select name="setorId">${setores.map((s) => `<option value="${s.idSetor}">${escapeHtml(s.nomeSetor)}</option>`).join("")}</select></div>
        <div><label>Telefone</label><input name="telefone" required /></div>
        <div><label>CEP</label><input name="cep" required /></div>
        <div><label>Rua</label><input name="rua" required /></div>
        <div><label>Bairro</label><input name="bairro" required /></div>
        <div><label>Cidade</label><input name="cidade" required /></div>
        <div><label>UF</label><input name="estado" maxlength="2" required /></div>
        <div><button type="submit" class="btn btn-primary">Cadastrar</button></div>
      </form>
    </div>
    <div class="card">
      <table>
        <thead><tr><th>Nome</th><th>CPF</th><th>Cargo</th><th>Status</th><th>Ação</th></tr></thead>
        <tbody>${lista.map((f) => `<tr><td>${escapeHtml(f.nome)}</td><td>${escapeHtml(f.cpf)}</td><td>${escapeHtml(f.cargo)}</td><td>${f.ativo ? "Ativo" : "Inativo"}</td><td><button class="btn btn-secondary btn-sm btn-toggle-func" data-id="${f.idFuncionario}">${f.ativo ? "Desativar" : "Ativar"}</button></td></tr>`).join("")}</tbody>
      </table>
    </div>
  `;
  container.querySelector("#formFunc").addEventListener("submit", async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target);
    try {
      await api.post("/api/v1/funcionarios", {
        nome: fd.get("nome"), cpf: fd.get("cpf"), email: fd.get("email"), senha: fd.get("senha"),
        cargo: fd.get("cargo"), setorId: Number(fd.get("setorId")), telefone: fd.get("telefone"),
        endereco: { cep: fd.get("cep"), rua: fd.get("rua"), numero: "S/N", bairro: fd.get("bairro"), cidade: fd.get("cidade"), estado: fd.get("estado") }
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
        <div><label>Nome do Setor</label><input name="nomeSetor" maxlength="45" placeholder="Ex.: Almoxarifado Central" required /></div>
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
        <div><label>Rua</label><input name="rua" maxlength="45" required /></div>
        <div><label>Número</label><input name="numero" maxlength="20" placeholder="Opcional" /></div>
        <div><label>Bairro</label><input name="bairro" maxlength="45" required /></div>
        <div><label>Cidade</label><input name="cidade" maxlength="45" required /></div>
        <div><label>UF</label><input name="estado" maxlength="2" placeholder="PE" required /></div>
        <div><button type="submit" class="btn btn-primary">Cadastrar Setor</button></div>
      </form>
    </div>
    <div class="card">
      <button id="btnSetoresPadrao" class="btn btn-success">Gerar Setores Padrão (Gerência, Almoxarifado, Financeiro)</button>
    </div>
    <div class="card">
      <table>
        <thead><tr><th>ID</th><th>Nome</th><th>Tipo</th><th>Capacidade</th><th>Cidade/UF</th><th>Ação</th></tr></thead>
        <tbody>${lista.map((s) => `<tr><td>${s.idSetor}</td><td>${escapeHtml(s.nomeSetor)}</td><td>${escapeHtml(s.tipoSetorDescricao || s.tipoSetor)}</td><td>${s.capacidade}</td><td>${escapeHtml(s.cidade)}/${escapeHtml(s.estado)}</td><td><button class="btn btn-danger btn-sm btn-del-setor" data-id="${s.idSetor}">Excluir</button></td></tr>`).join("")}</tbody>
      </table>
    </div>
  `;
  container.querySelector("#formSetor").addEventListener("submit", async (e) => {
    e.preventDefault();
    const fd = new FormData(e.target);
    try {
      await api.post("/api/v1/setores", {
        nomeSetor: fd.get("nomeSetor"),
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
        <div><label>Descrição</label><input name="descricao" required placeholder="Fechamento mensal" /></div>
        <div><label>Início</label><input name="dataInicio" type="date" required /></div>
        <div><label>Fim</label><input name="dataFim" type="date" required /></div>
        <div><button type="submit" class="btn btn-primary">Gerar Relatório</button></div>
      </form>
    </div>
    <div class="card">
      <table>
        <thead><tr><th>ID</th><th>Emissão</th><th>Descrição</th><th>Entradas</th><th>Saídas</th><th>Ações</th></tr></thead>
        <tbody>${lista.map((r) => `<tr><td>${r.idRelatorio}</td><td>${r.dataEmissao}</td><td>${escapeHtml(r.descricao)}</td><td>R$ ${r.valorTotalEntrada}</td><td>R$ ${r.valorTotalSaida}</td><td><button class="btn btn-secondary btn-sm btn-pdf" data-id="${r.idRelatorio}">PDF</button> <button class="btn btn-danger btn-sm btn-del-rel" data-id="${r.idRelatorio}">Excluir</button></td></tr>`).join("")}</tbody>
      </table>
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

async function renderClusterMonitor(container) {
  const m = await api.get("/api/cluster/metrics");
  const snap = api.getSnapshot();
  const raft = m.raft || {};
  const sys = m.system || {};
  const req = m.requests || {};
  const sync = m.sync || {};
  const lastBackup = m.lastSuccessfulBackup;

  container.innerHTML = `
    <h2>Monitoramento Administrativo do Cluster (3 Nós)</h2>
    <div class="grid-cards">
      <div class="card"><div class="kpi-label">Nó Consultado / Papel</div><div class="kpi-value">${escapeHtml(raft.nodeName)} (${escapeHtml(raft.role)})</div></div>
      <div class="card"><div class="kpi-label">Líder Atual (Termo ${raft.currentTerm})</div><div class="kpi-value">${raft.leaderId ? `NODE-0${raft.leaderId}` : "Sem Líder"}</div></div>
      <div class="card"><div class="kpi-label">Nós Ativos / Quórum</div><div class="kpi-value">${raft.activeNodes}/${raft.totalNodes} (${raft.quorumActive ? "OK" : "BLOQUEADO"})</div></div>
      <div class="card"><div class="kpi-label">Lag de Replicação</div><div class="kpi-value">${raft.lastReplicationLagMs ?? 0} ms</div></div>
    </div>

    <div class="grid-cards">
      <div class="card"><div class="kpi-label">Banco PostgreSQL Local</div><div class="kpi-value">${m.dbHealthy ? "SAUDÁVEL" : "FALHA"}</div></div>
      <div class="card"><div class="kpi-label">JVM RAM Usada / Máx</div><div class="kpi-value">${sys.jvmUsedMemoryMb ?? "-"} / ${sys.jvmMaxMemoryMb ?? "-"} MB</div></div>
      <div class="card"><div class="kpi-label">CPU Sistema / Disco Livre</div><div class="kpi-value">${sys.systemCpuPercent >= 0 ? sys.systemCpuPercent + "%" : "N/A"} • ${sys.diskFreeMb ?? "-"} MB</div></div>
      <div class="card"><div class="kpi-label">Requisições (L/E/Erro/Média)</div><div class="kpi-value" style="font-size:1.1rem">${req.readRequests ?? 0}L / ${req.writeRequests ?? 0}E / ${req.serverErrors ?? 0}Err / ${req.avgResponseTimeMs ?? 0}ms</div></div>
    </div>

    <div class="card">
      <h3>Visão do Balanceador Frontend (Nós Configurados)</h3>
      <table>
        <thead><tr><th>Nó</th><th>URL</th><th>Status</th><th>Papel</th><th>Banco</th><th>Latência</th><th>Detalhe</th></tr></thead>
        <tbody>
          ${snap.nodes.map((n) => `<tr><td>${escapeHtml(n.id)}</td><td>${escapeHtml(n.url)}</td><td>${n.healthy ? "ONLINE" : "OFFLINE"}</td><td>${escapeHtml(n.role)}</td><td>${n.dbHealthy ? "UP" : "DOWN"}</td><td>${n.latencyMs ?? "-"} ms</td><td>${escapeHtml(n.lastError || "OK")}</td></tr>`).join("")}
        </tbody>
      </table>
    </div>

    <div class="card">
      <h3>Sincronização & Cursores (${sync.totalConflicts ?? 0} conflitos registrados)</h3>
      <p class="muted">Cursores por nó de origem: ${escapeHtml(JSON.stringify(sync.cursors || {}))}</p>
      <table>
        <thead><tr><th>Peer</th><th>Online</th><th>Eventos Puxados</th><th>Último Sucesso</th><th>Último Erro</th></tr></thead>
        <tbody>
          ${(sync.peers || []).map((p) => `<tr><td>${escapeHtml(p.peerUrl)}</td><td>${p.online ? "Sim" : "Não"}</td><td>${p.totalEventsPulled}</td><td>${escapeHtml(p.lastSuccessAt || "-")}</td><td>${escapeHtml(p.lastError || "-")}</td></tr>`).join("")}
        </tbody>
      </table>
    </div>

    <div class="card">
      <h3>Último Backup Bem-Sucedido</h3>
      <p>${lastBackup ? `${escapeHtml(lastBackup.backup_file)} (${lastBackup.size_bytes} bytes) em ${escapeHtml(lastBackup.created_at)} • SHA-256: ${escapeHtml(lastBackup.sha256 || "-")}` : "Nenhum backup registrado ainda."}</p>
    </div>

    <div class="card">
      <h3>Histórico de Falhas, Eleições e Recuperação</h3>
      <table>
        <thead><tr><th>Horário</th><th>Categoria</th><th>Severidade</th><th>Mensagem</th></tr></thead>
        <tbody>
          ${(raft.failureHistory || []).slice(0, 15).map((e) => `<tr><td>${escapeHtml(e.timestamp)}</td><td>${escapeHtml(e.category)}</td><td>${escapeHtml(e.severity)}</td><td>${escapeHtml(e.message)}</td></tr>`).join("") || "<tr><td colspan='4'>Nenhum evento registrado.</td></tr>"}
        </tbody>
      </table>
    </div>
  `;
}

function setupModal() {
  const modal = el("nodesModal");
  const container = el("nodesInputs");
  el("btnConfigNodes").addEventListener("click", () => {
    const nodes = api.getSnapshot().nodes;
    container.innerHTML = nodes.map((n, i) => `
      <label>${escapeHtml(n.id)} URL</label>
      <input type="text" placeholder="http://192.168.0.11:8080 ou /" data-id="${escapeHtml(n.id)}" value="${escapeHtml(n.url)}" required />
    `).join("");
    modal.showModal();
  });
  el("btnCancelNodes").addEventListener("click", () => modal.close());
  el("nodesForm").addEventListener("submit", (e) => {
    e.preventDefault();
    const updated = Array.from(container.querySelectorAll("input")).map((inp) => ({
      id: inp.dataset.id,
      url: inp.value.trim()
    }));
    api.setNodes(updated, true);
    api.checkAllNodes();
    modal.close();
    showToast("Lista de nós atualizada.");
  });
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
  if (monitorTimer) clearInterval(monitorTimer);
  el("appShell").classList.add("hidden");
  el("btnLogout").classList.add("hidden");
  el("loginView").classList.remove("hidden");
});

(async function init() {
  await api.loadExternalConfigJson();
  api.subscribe(renderClusterBar);
  api.startHealthPolling();
  setupModal();
  await restoreSession();
})();
