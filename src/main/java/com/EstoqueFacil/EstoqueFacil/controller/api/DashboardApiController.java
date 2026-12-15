package com.EstoqueFacil.EstoqueFacil.controller.api;

import com.EstoqueFacil.EstoqueFacil.model.Funcionario;
import com.EstoqueFacil.EstoqueFacil.model.Status;
import com.EstoqueFacil.EstoqueFacil.model.TipoMovimentacao;
import com.EstoqueFacil.EstoqueFacil.repository.FornecedorRepository;
import com.EstoqueFacil.EstoqueFacil.repository.FuncionarioRepository;
import com.EstoqueFacil.EstoqueFacil.repository.MovimentacaoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.ProdutoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.RequisicaoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.SetorRepository;
import com.EstoqueFacil.EstoqueFacil.service.ProdutoService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Resumo operacional do dashboard para todos os perfis na API stateless.
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardApiController {

    private final ProdutoRepository produtoRepository;
    private final RequisicaoRepository requisicaoRepository;
    private final FuncionarioRepository funcionarioRepository;
    private final FornecedorRepository fornecedorRepository;
    private final SetorRepository setorRepository;
    private final MovimentacaoRepository movimentacaoRepository;

    public DashboardApiController(
            ProdutoRepository produtoRepository,
            RequisicaoRepository requisicaoRepository,
            FuncionarioRepository funcionarioRepository,
            FornecedorRepository fornecedorRepository,
            SetorRepository setorRepository,
            MovimentacaoRepository movimentacaoRepository
    ) {
        this.produtoRepository = produtoRepository;
        this.requisicaoRepository = requisicaoRepository;
        this.funcionarioRepository = funcionarioRepository;
        this.fornecedorRepository = fornecedorRepository;
        this.setorRepository = setorRepository;
        this.movimentacaoRepository = movimentacaoRepository;
    }

    @GetMapping("/summary")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> summary(Authentication authentication) {
        Funcionario usuario = funcionarioRepository.findByCpf(authentication.getName()).orElse(null);

        List<Map.Entry<LocalDate, String>> atividadesRecentes = new ArrayList<>();
        movimentacaoRepository.findTop5ByOrderByDataMovimentacaoDescIdMovimentacaoDesc().forEach(mov -> {
            String tipo = mov.getTipo() == TipoMovimentacao.SAIDA ? "Saída" : "Entrada";
            String nomeProduto = mov.getProduto() != null ? mov.getProduto().getNome() : "Produto";
            atividadesRecentes.add(new AbstractMap.SimpleEntry<>(
                    mov.getDataMovimentacao(),
                    tipo + ": " + nomeProduto + " (" + mov.getQuantidade() + " un.)"
            ));
        });
        requisicaoRepository.findTop5ByOrderByDataRequisicaoDescIdRequisicaoDesc().forEach(req -> {
            String setor = req.getSetor() != null ? req.getSetor().getNomeSetor() : "Setor não informado";
            atividadesRecentes.add(new AbstractMap.SimpleEntry<>(
                    req.getDataRequisicao(),
                    "Requisição #" + req.getIdRequisicao() + " (" + req.getStatus() + ") - " + setor
            ));
        });

        List<String> atividades = atividadesRecentes.stream()
                .sorted(Map.Entry.<LocalDate, String>comparingByKey(Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(8)
                .map(Map.Entry::getValue)
                .toList();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("totalProdutos", produtoRepository.count());
        body.put("totalRequisicoes", requisicaoRepository.count());
        body.put("totalFuncionarios", funcionarioRepository.count());
        body.put("totalFornecedores", fornecedorRepository.count());
        body.put("totalSetores", setorRepository.count());
        body.put("estoqueBaixo", produtoRepository.countProdutosComEstoqueBaixo(ProdutoService.LIMITE_ESTOQUE_BAIXO));
        body.put("requisicoesPendentes", requisicaoRepository.countByStatus(Status.PENDENTE));
        body.put("requisicoesAprovadas", requisicaoRepository.countByStatus(Status.APROVADO));
        body.put("requisicoesNegadas", requisicaoRepository.countByStatus(Status.NEGADO));
        body.put("atividades", atividades);
        if (usuario != null) {
            body.put("user", Map.of(
                    "id", usuario.getIdFuncionario(),
                    "nome", usuario.getNome(),
                    "cargo", usuario.getCargo().name()
            ));
        }
        return ResponseEntity.ok(body);
    }
}
