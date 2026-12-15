package com.EstoqueFacil.EstoqueFacil.controller.api;

import com.EstoqueFacil.EstoqueFacil.model.*;
import com.EstoqueFacil.EstoqueFacil.repository.*;
import com.EstoqueFacil.EstoqueFacil.service.*;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API REST unificada (/api/v1) consumida pelo frontend independente com suporte a balanceamento e failover.
 * Preserva integralmente as regras de negócio dos serviços existentes.
 */
@RestController
@RequestMapping("/api/v1")
public class EstoqueApiController {

    private final ProdutoService produtoService;
    private final ProdutoRepository produtoRepository;
    private final LoteService loteService;
    private final LoteRepository loteRepository;
    private final MovimentacaoService movimentacaoService;
    private final MovimentacaoRepository movimentacaoRepository;
    private final RequisicaoService requisicaoService;
    private final FornecedorService fornecedorService;
    private final FuncionarioService funcionarioService;
    private final FuncionarioRepository funcionarioRepository;
    private final SetorService setorService;
    private final SetorRepository setorRepository;
    private final FuncionarioSetorRepository funcionarioSetorRepository;
    private final RelatorioService relatorioService;

    public EstoqueApiController(
            ProdutoService produtoService,
            ProdutoRepository produtoRepository,
            LoteService loteService,
            LoteRepository loteRepository,
            MovimentacaoService movimentacaoService,
            MovimentacaoRepository movimentacaoRepository,
            RequisicaoService requisicaoService,
            FornecedorService fornecedorService,
            FuncionarioService funcionarioService,
            FuncionarioRepository funcionarioRepository,
            SetorService setorService,
            SetorRepository setorRepository,
            FuncionarioSetorRepository funcionarioSetorRepository,
            RelatorioService relatorioService
    ) {
        this.produtoService = produtoService;
        this.produtoRepository = produtoRepository;
        this.loteService = loteService;
        this.loteRepository = loteRepository;
        this.movimentacaoService = movimentacaoService;
        this.movimentacaoRepository = movimentacaoRepository;
        this.requisicaoService = requisicaoService;
        this.fornecedorService = fornecedorService;
        this.funcionarioService = funcionarioService;
        this.funcionarioRepository = funcionarioRepository;
        this.setorService = setorService;
        this.setorRepository = setorRepository;
        this.funcionarioSetorRepository = funcionarioSetorRepository;
        this.relatorioService = relatorioService;
    }

    // ==================== PRODUTOS ====================

    @GetMapping("/produtos")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarProdutos() {
        return loteRepository.resumirEstoquePorProduto().stream()
                .map(resumo -> toProdutoDto(resumo.produto(), resumo.quantidadeTotal()))
                .toList();
    }

    public record ProdutoRequest(
            String nome,
            String codigoBarras,
            int garantia,
            BigDecimal valorUnitario,
            ClassificacaoProduto classificacao,
            LocalDate dataCadastro
    ) {
    }

    @PostMapping("/produtos")
    public ResponseEntity<Map<String, Object>> criarProduto(@RequestBody ProdutoRequest req) {
        Produto p = new Produto();
        p.setNome(req.nome());
        p.setCodigoBarras(req.codigoBarras());
        p.setGarantia(req.garantia());
        p.setValorUnitario(req.valorUnitario());
        p.setClassificacao(req.classificacao());
        p.setDataCadastro(req.dataCadastro() != null ? req.dataCadastro() : LocalDate.now());
        Produto salvo = produtoService.cadastrarProduto(p);
        return ResponseEntity.status(HttpStatus.CREATED).body(toProdutoDto(salvo, 0L));
    }

    @PutMapping("/produtos/{id}")
    public ResponseEntity<Map<String, Object>> atualizarProduto(@PathVariable int id, @RequestBody ProdutoRequest req) {
        Produto existente = produtoRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Produto não encontrado."));
        Produto dados = new Produto();
        dados.setNome(req.nome() != null ? req.nome() : existente.getNome());
        dados.setCodigoBarras(req.codigoBarras() != null ? req.codigoBarras() : existente.getCodigoBarras());
        dados.setGarantia(req.garantia());
        dados.setValorUnitario(req.valorUnitario() != null ? req.valorUnitario() : existente.getValorUnitario());
        dados.setClassificacao(req.classificacao() != null ? req.classificacao() : existente.getClassificacao());
        Produto atualizado = produtoService.atualizarProdutosPorNome(existente.getNome(), dados);
        return ResponseEntity.ok(toProdutoDto(atualizado, 0L));
    }

    @DeleteMapping("/produtos/{id}")
    @Transactional
    public ResponseEntity<Map<String, Object>> deletarProduto(@PathVariable int id) {
        Produto existente = produtoRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Produto não encontrado."));
        produtoService.deletarProdutoPorNome(existente.getNome());
        return ResponseEntity.ok(Map.of("deleted", true, "id", id));
    }

    // ==================== LOTES & INVENTÁRIO ====================

    @GetMapping({"/lotes", "/inventario"})
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarLotes() {
        return loteService.buscarTodosLotes().stream()
                .map(this::toLoteDto)
                .toList();
    }

    public record LoteRequest(
            long numeroLote,
            LocalDate dataFabricacao,
            LocalDate dataValidade,
            int quantidade,
            LocalDate dataFornecimento,
            int produtoId,
            int fornecedorId
    ) {
    }

    @PostMapping("/lotes")
    @Transactional
    public ResponseEntity<Map<String, Object>> criarLote(@RequestBody LoteRequest req) {
        Produto produto = produtoRepository.findById(req.produtoId())
                .orElseThrow(() -> new IllegalArgumentException("Produto não encontrado."));
        Fornecedor fornecedor = fornecedorService.buscarTodosFornecedores().stream()
                .filter(f -> f.getIdFornecedor() == req.fornecedorId())
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Fornecedor não encontrado."));

        Lote lote = new Lote();
        lote.setNumeroLote(req.numeroLote());
        lote.setDataFabricacao(req.dataFabricacao());
        lote.setDataValidade(req.dataValidade());
        lote.setQuantidade(req.quantidade());
        lote.setDataFornecimento(req.dataFornecimento() != null ? req.dataFornecimento() : LocalDate.now());
        lote.setProduto(produto);
        lote.setFornecedor(fornecedor);

        Lote salvo = loteService.cadastrarLote(lote);
        return ResponseEntity.status(HttpStatus.CREATED).body(toLoteDto(salvo));
    }

    // ==================== MOVIMENTAÇÕES ====================

    @GetMapping("/movimentacoes")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarMovimentacoes() {
        return movimentacaoRepository.findAllByOrderByDataMovimentacaoDescIdMovimentacaoDesc().stream()
                .map(this::toMovimentacaoDto)
                .toList();
    }

    public record EntradaMaterialRequest(Integer loteId, Integer quantidade, String descricao) {
    }

    @PostMapping("/movimentacoes/entrada")
    @Transactional
    public ResponseEntity<Map<String, Object>> registrarEntrada(@RequestBody EntradaMaterialRequest req) {
        Movimentacao mov = new Movimentacao();
        mov.setDataMovimentacao(LocalDate.now());
        mov.setDescricao(req.descricao() == null || req.descricao().isBlank() ? "Entrada de material" : req.descricao());
        movimentacaoService.registrarEntrada(req.loteId(), req.quantidade(), mov);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("status", "ENTRADA_REGISTRADA", "loteId", req.loteId(), "quantidade", req.quantidade()));
    }

    public record SaidaMaterialRequest(Integer loteId, Integer quantidade, Integer setorId, String observacoes) {
    }

    @PostMapping("/movimentacoes/saida")
    @Transactional
    public ResponseEntity<Map<String, Object>> registrarSaida(@RequestBody SaidaMaterialRequest req, Authentication auth) {
        Funcionario executor = funcionarioService.buscarPorCpf(auth.getName());
        movimentacaoService.registrarSaida(req.loteId(), req.quantidade(), executor.getIdFuncionario(), req.setorId(), req.observacoes());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("status", "SAIDA_REGISTRADA", "loteId", req.loteId(), "quantidade", req.quantidade()));
    }

    // ==================== REQUISIÇÕES ====================

    @GetMapping("/requisicoes")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarRequisicoes(Authentication auth) {
        boolean isPrivileged = auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_GERENTE") || a.getAuthority().equals("ROLE_ALMOXARIFADO"));
        if (!isPrivileged) {
            return listarMinhasRequisicoes(auth);
        }
        return requisicaoService.buscarTodasRequisicoes().stream()
                .map(this::toRequisicaoDto)
                .toList();
    }

    @GetMapping("/requisicoes/minhas")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarMinhasRequisicoes(Authentication auth) {
        Funcionario funcionario = funcionarioService.buscarPorCpf(auth.getName());
        return requisicaoService.buscarPorFuncionario(funcionario).stream()
                .map(this::toRequisicaoDto)
                .toList();
    }

    public record ItemRequisicaoRequest(int produtoId, int quantidadeSolicitada) {
    }

    public record NovaRequisicaoRequest(String motivo, List<ItemRequisicaoRequest> itens) {
    }

    @PostMapping("/requisicoes")
    @Transactional
    public ResponseEntity<Map<String, Object>> criarRequisicao(@RequestBody NovaRequisicaoRequest req, Authentication auth) {
        Funcionario funcionario = funcionarioService.buscarPorCpf(auth.getName());
        Requisicao requisicao = new Requisicao();
        requisicao.setDataRequisicao(LocalDate.now());
        requisicao.setMotivo(req.motivo());
        requisicao.setStatus(Status.PENDENTE);

        // Setor placeholder validado antes do RequisicaoService substituir pelo setor do funcionário
        Setor placeholder = new Setor();
        requisicao.setSetor(placeholder);

        List<RequisicaoProduto> itens = new ArrayList<>();
        if (req.itens() != null) {
            for (ItemRequisicaoRequest item : req.itens()) {
                RequisicaoProduto rp = new RequisicaoProduto();
                Produto p = new Produto();
                p.setIdProduto(item.produtoId());
                rp.setProduto(p);
                rp.setQuantidadeSolicitada(item.quantidadeSolicitada());
                itens.add(rp);
            }
        }
        requisicao.setProdutos(itens);
        Requisicao salva = requisicaoService.cadastrarRequisicao(requisicao, funcionario);
        return ResponseEntity.status(HttpStatus.CREATED).body(toRequisicaoDto(salva));
    }

    @PostMapping("/requisicoes/{id}/aprovar")
    @Transactional
    public ResponseEntity<Map<String, Object>> aprovarRequisicao(@PathVariable int id) {
        requisicaoService.atualizarStatus(id, Status.APROVADO);
        return ResponseEntity.ok(toRequisicaoDto(requisicaoService.buscarPorId(id)));
    }

    @PostMapping("/requisicoes/{id}/rejeitar")
    @Transactional
    public ResponseEntity<Map<String, Object>> rejeitarRequisicao(@PathVariable int id) {
        requisicaoService.atualizarStatus(id, Status.NEGADO);
        return ResponseEntity.ok(toRequisicaoDto(requisicaoService.buscarPorId(id)));
    }

    public record RetiradaCodigoRequest(String codigoRetirada) {
    }

    @PostMapping("/requisicoes/retirar")
    @Transactional
    public ResponseEntity<Map<String, Object>> confirmarRetirada(@RequestBody RetiradaCodigoRequest req) {
        Requisicao requisicao = requisicaoService.buscarParaRetiradaPorCodigo(req.codigoRetirada());
        requisicaoService.marcarCodigoUtilizado(requisicao);
        return ResponseEntity.ok(toRequisicaoDto(requisicao));
    }

    // ==================== FORNECEDORES ====================

    @GetMapping("/fornecedores")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarFornecedores() {
        return fornecedorService.buscarTodosFornecedores().stream()
                .map(this::toFornecedorDto)
                .toList();
    }

    public record EnderecoRequest(String cep, String rua, String numero, String bairro, String cidade, String estado) {
    }

    public record FornecedorRequest(String cnpj, String razaoSocial, String email, String telefone, EnderecoRequest endereco) {
    }

    @PostMapping("/fornecedores")
    @Transactional
    public ResponseEntity<Map<String, Object>> criarFornecedor(@RequestBody FornecedorRequest req) {
        Fornecedor f = new Fornecedor();
        f.setCnpj(req.cnpj() == null ? "" : req.cnpj());
        f.setRazaoSocial(req.razaoSocial());
        f.setEmail(req.email());
        f.setEndereco(toEnderecoEntity(req.endereco()));

        Telefone tel = new Telefone();
        tel.setTelefone(req.telefone() == null ? "" : req.telefone());
        tel.setTipoTelefone("COMERCIAL");
        f.setTelefone(List.of(tel));

        Fornecedor salvo = fornecedorService.cadastrarFornecedor(f);
        return ResponseEntity.status(HttpStatus.CREATED).body(toFornecedorDto(salvo));
    }

    @DeleteMapping("/fornecedores/{cnpj}")
    @Transactional
    public ResponseEntity<Map<String, Object>> deletarFornecedor(@PathVariable String cnpj) {
        fornecedorService.deletarPorCnpj(cnpj.replaceAll("\\D", ""));
        return ResponseEntity.ok(Map.of("deleted", true, "cnpj", cnpj));
    }

    // ==================== FUNCIONÁRIOS ====================

    @GetMapping("/funcionarios")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarFuncionarios() {
        return funcionarioService.buscarTodosFuncionarios().stream()
                .map(this::toFuncionarioDto)
                .toList();
    }

    public record FuncionarioRequest(
            String nome,
            String cpf,
            String email,
            String senha,
            Cargo cargo,
            String telefone,
            Integer setorId,
            EnderecoRequest endereco
    ) {
    }

    @PostMapping("/funcionarios")
    @Transactional
    public ResponseEntity<Map<String, Object>> criarFuncionario(@RequestBody FuncionarioRequest req) {
        Funcionario f = new Funcionario();
        f.setNome(req.nome());
        f.setCpf(req.cpf() == null ? "" : req.cpf());
        f.setEmail(req.email());
        f.setSenhaHash(req.senha());
        f.setCargo(req.cargo());
        f.setAtivo(true);
        f.setEndereco(toEnderecoEntity(req.endereco()));

        Telefone tel = new Telefone();
        tel.setTelefone(req.telefone() == null ? "" : req.telefone());
        tel.setTipoTelefone("PRINCIPAL");
        f.setTelefone(List.of(tel));

        Funcionario salvo = funcionarioService.cadastrarFuncionario(f, req.senha());

        if (req.setorId() != null) {
            Setor setor = setorRepository.findById(req.setorId())
                    .orElseThrow(() -> new IllegalArgumentException("Setor não encontrado."));
            FuncionarioSetor fs = new FuncionarioSetor();
            fs.setFuncionario(salvo);
            fs.setSetor(setor);
            fs.setId(new FuncionarioSetorId(salvo.getIdFuncionario(), setor.getIdSetor(), LocalDate.now()));
            funcionarioSetorRepository.save(fs);
        }

        return ResponseEntity.status(HttpStatus.CREATED).body(toFuncionarioDto(salvo));
    }

    @PatchMapping("/funcionarios/{id}/status")
    @Transactional
    public ResponseEntity<Map<String, Object>> alternarStatusFuncionario(@PathVariable int id) {
        Funcionario f = funcionarioService.buscarPorId(id);
        f.setAtivo(!f.isAtivo());
        Funcionario atualizado = funcionarioRepository.save(f);
        return ResponseEntity.ok(toFuncionarioDto(atualizado));
    }

    // ==================== SETORES ====================

    @GetMapping("/setores")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarSetores() {
        return setorService.buscarTodosSetores().stream()
                .map(this::toSetorDto)
                .toList();
    }

    public record SetorRequest(String nomeSetor, int capacidade, TipoSetor tipoSetor, EnderecoRequest endereco) {
    }

    @PostMapping("/setores")
    @Transactional
    public ResponseEntity<Map<String, Object>> criarSetor(@RequestBody SetorRequest req) {
        Setor s = new Setor();
        s.setNomeSetor(req.nomeSetor());
        s.setCapacidade(req.capacidade());
        s.setTipoSetor(req.tipoSetor() != null ? req.tipoSetor() : TipoSetor.SETOR_GERAL);
        s.setEndereco(toEnderecoEntity(req.endereco()));
        Setor salvo = setorService.cadastrarSetor(s);
        return ResponseEntity.status(HttpStatus.CREATED).body(toSetorDto(salvo));
    }

    @PostMapping("/setores/padrao")
    @Transactional
    public ResponseEntity<List<Map<String, Object>>> criarSetoresPadrao() {
        Endereco base = new Endereco();
        base.setRua("Sede Principal");
        base.setNumeroCasa("S/N");
        base.setBairro("Centro");
        base.setCidade("Recife");
        base.setEstado("PE");
        base.setCep("50000000");
        List<Setor> criados = setorService.criarSetoresPadrao(base);
        return ResponseEntity.ok(criados.stream().map(this::toSetorDto).toList());
    }

    @DeleteMapping("/setores/{id}")
    @Transactional
    public ResponseEntity<Map<String, Object>> deletarSetor(@PathVariable int id) {
        setorService.deletarSetorPorId(id);
        return ResponseEntity.ok(Map.of("deleted", true, "id", id));
    }

    // ==================== RELATÓRIOS ====================

    @GetMapping("/relatorios")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listarRelatorios() {
        return relatorioService.buscarTodosRelatorios().stream()
                .map(this::toRelatorioDto)
                .toList();
    }

    public record RelatorioRequest(String descricao, LocalDate dataInicio, LocalDate dataFim) {
    }

    @PostMapping("/relatorios")
    @Transactional
    public ResponseEntity<Map<String, Object>> criarRelatorio(@RequestBody RelatorioRequest req, Authentication auth) {
        Funcionario emissor = funcionarioService.buscarPorCpf(auth.getName());
        Relatorio r = new Relatorio();
        r.setDataEmissao(LocalDate.now());
        r.setDescricao(req.descricao());
        r.setDataInicio(req.dataInicio() != null ? req.dataInicio() : LocalDate.now().minusDays(30));
        r.setDataFim(req.dataFim() != null ? req.dataFim() : LocalDate.now());
        r.setFuncionario(emissor);
        r.setValorTotalEntrada(BigDecimal.ZERO);
        r.setValorTotalSaida(BigDecimal.ZERO);
        Relatorio salvo = relatorioService.cadastrarRelatorio(r);
        return ResponseEntity.status(HttpStatus.CREATED).body(toRelatorioDto(salvo));
    }

    @GetMapping("/relatorios/{id}/pdf")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> baixarRelatorioPdf(@PathVariable int id) {
        Relatorio r = relatorioService.buscarPorId(id);
        byte[] pdf = relatorioService.gerarPdf(r);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(ContentDisposition.attachment().filename("relatorio-" + id + ".pdf").build());
        return ResponseEntity.ok().headers(headers).body(pdf);
    }

    @DeleteMapping("/relatorios/{id}")
    @Transactional
    public ResponseEntity<Map<String, Object>> deletarRelatorio(@PathVariable int id) {
        relatorioService.deletarRelatorioPorId(id);
        return ResponseEntity.ok(Map.of("deleted", true, "id", id));
    }

    // ==================== MAPEADORES DTO ====================

    private Endereco toEnderecoEntity(EnderecoRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Endereço é obrigatório.");
        }
        Endereco e = new Endereco();
        e.setCep(req.cep() == null ? "" : req.cep());
        e.setRua(req.rua() == null ? "" : req.rua());
        e.setNumeroCasa(req.numero());
        e.setBairro(req.bairro() == null ? "" : req.bairro());
        e.setCidade(req.cidade() == null ? "" : req.cidade());
        e.setEstado(req.estado() == null ? "" : req.estado());
        return e;
    }

    private Map<String, Object> toProdutoDto(Produto p, Long quantidadeTotal) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("idProduto", p.getIdProduto());
        m.put("nome", p.getNome());
        m.put("codigoBarras", p.getCodigoBarras());
        m.put("garantia", p.getGarantia());
        m.put("dataCadastro", p.getDataCadastro());
        m.put("valorUnitario", p.getValorUnitario());
        m.put("classificacao", p.getClassificacao() != null ? p.getClassificacao().name() : null);
        m.put("quantidadeTotal", quantidadeTotal == null ? 0L : quantidadeTotal);
        return m;
    }

    private Map<String, Object> toLoteDto(Lote l) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("idLote", l.getIdLote());
        m.put("numeroLote", l.getNumeroLote());
        m.put("dataFabricacao", l.getDataFabricacao());
        m.put("dataValidade", l.getDataValidade());
        m.put("quantidade", l.getQuantidade());
        m.put("dataFornecimento", l.getDataFornecimento());
        m.put("produtoId", l.getProduto() != null ? l.getProduto().getIdProduto() : null);
        m.put("produtoNome", l.getProduto() != null ? l.getProduto().getNome() : null);
        m.put("fornecedorId", l.getFornecedor() != null ? l.getFornecedor().getIdFornecedor() : null);
        m.put("fornecedorNome", l.getFornecedor() != null ? l.getFornecedor().getRazaoSocial() : null);
        return m;
    }

    private Map<String, Object> toMovimentacaoDto(Movimentacao mov) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("idMovimentacao", mov.getIdMovimentacao());
        m.put("status", mov.getStatus() != null ? mov.getStatus().name() : null);
        m.put("tipo", mov.getTipo() != null ? mov.getTipo().name() : null);
        m.put("dataMovimentacao", mov.getDataMovimentacao());
        m.put("descricao", mov.getDescricao());
        m.put("quantidade", mov.getQuantidade());
        m.put("produtoNome", mov.getProduto() != null ? mov.getProduto().getNome() : null);
        m.put("executorNome", mov.getFuncionarioExecutor() != null ? mov.getFuncionarioExecutor().getNome() : null);
        return m;
    }

    private Map<String, Object> toRequisicaoDto(Requisicao r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("idRequisicao", r.getIdRequisicao());
        m.put("dataRequisicao", r.getDataRequisicao());
        m.put("status", r.getStatus() != null ? r.getStatus().name() : null);
        m.put("motivo", r.getMotivo());
        m.put("codigoRetirada", r.getCodigoRetirada());
        m.put("codigoUtilizado", r.isCodigoUtilizado());
        m.put("dataRetirada", r.getDataRetirada());
        m.put("setorNome", r.getSetor() != null ? r.getSetor().getNomeSetor() : null);
        m.put("funcionarioNome", r.getFuncionario() != null ? r.getFuncionario().getNome() : null);
        List<Map<String, Object>> itens = r.getProdutos() == null ? List.of() : r.getProdutos().stream()
                .map(rp -> Map.<String, Object>of(
                        "produtoId", rp.getProduto() != null ? rp.getProduto().getIdProduto() : 0,
                        "produtoNome", rp.getProduto() != null ? rp.getProduto().getNome() : "",
                        "quantidadeSolicitada", rp.getQuantidadeSolicitada()
                ))
                .toList();
        m.put("itens", itens);
        return m;
    }

    private Map<String, Object> toFornecedorDto(Fornecedor f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("idFornecedor", f.getIdFornecedor());
        m.put("cnpj", f.getCnpj());
        m.put("razaoSocial", f.getRazaoSocial());
        m.put("email", f.getEmail());
        if (f.getEndereco() != null) {
            m.put("cidade", f.getEndereco().getCidade());
            m.put("estado", f.getEndereco().getEstado());
        }
        return m;
    }

    private Map<String, Object> toFuncionarioDto(Funcionario f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("idFuncionario", f.getIdFuncionario());
        m.put("nome", f.getNome());
        m.put("cpf", f.getCpf());
        m.put("email", f.getEmail());
        m.put("cargo", f.getCargo() != null ? f.getCargo().name() : null);
        m.put("ativo", f.isAtivo());
        return m;
    }

    private Map<String, Object> toSetorDto(Setor s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("idSetor", s.getIdSetor());
        m.put("nomeSetor", s.getNomeSetor());
        m.put("capacidade", s.getCapacidade());
        m.put("tipoSetor", s.getTipoSetor() != null ? s.getTipoSetor().name() : null);
        m.put("tipoSetorDescricao", s.getTipoSetor() != null ? s.getTipoSetor().getDescricao() : null);
        if (s.getEndereco() != null) {
            m.put("cidade", s.getEndereco().getCidade());
            m.put("estado", s.getEndereco().getEstado());
        }
        return m;
    }

    private Map<String, Object> toRelatorioDto(Relatorio r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("idRelatorio", r.getIdRelatorio());
        m.put("dataEmissao", r.getDataEmissao());
        m.put("descricao", r.getDescricao());
        m.put("valorTotalEntrada", r.getValorTotalEntrada());
        m.put("valorTotalSaida", r.getValorTotalSaida());
        m.put("dataInicio", r.getDataInicio());
        m.put("dataFim", r.getDataFim());
        m.put("funcionarioNome", r.getFuncionario() != null ? r.getFuncionario().getNome() : null);
        return m;
    }
}
