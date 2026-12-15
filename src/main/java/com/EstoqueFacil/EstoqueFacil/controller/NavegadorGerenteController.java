package com.EstoqueFacil.EstoqueFacil.controller;

import com.EstoqueFacil.EstoqueFacil.model.Funcionario;
import com.EstoqueFacil.EstoqueFacil.model.Relatorio;
import com.EstoqueFacil.EstoqueFacil.model.Status;
import com.EstoqueFacil.EstoqueFacil.repository.FuncionarioRepository;
import com.EstoqueFacil.EstoqueFacil.repository.MovimentacaoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.ProdutoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.RequisicaoRepository;
import com.EstoqueFacil.EstoqueFacil.service.RelatorioService;
import com.EstoqueFacil.EstoqueFacil.service.RequisicaoService;
import com.EstoqueFacil.EstoqueFacil.utils.AuthUtil;
import org.springframework.beans.factory.annotation.Autowired;
import com.EstoqueFacil.EstoqueFacil.repository.SetorRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import com.EstoqueFacil.EstoqueFacil.exception.ObjetoNaoEncontrado;

@Controller
public class NavegadorGerenteController {

    @Autowired
    RelatorioService relatorioService;

    @Autowired
    RequisicaoService requisicaoService;

    @Autowired
    private AuthUtil authUtil;

    @Autowired
    private ProdutoRepository produtoRepository;

    @Autowired
    private RequisicaoRepository requisicaoRepository;

    @Autowired
    private SetorRepository setorRepository;

    @Autowired
    private FuncionarioRepository funcionarioRepository;

    @Autowired
    private MovimentacaoRepository movimentacaoRepository;

    @GetMapping("/dashboard-gerente")
    public String dashboardGerente(Model model) {
        if (!authUtil.isLogado()) return "redirect:/login";

        model.addAttribute("totalProdutos", produtoRepository.count());

        model.addAttribute("totalRequisicoes", requisicaoRepository.count());

        model.addAttribute("totalFuncionarios", funcionarioRepository.count());
        model.addAttribute("estoqueBaixo",
            produtoRepository.countProdutosComEstoqueBaixo(
                com.EstoqueFacil.EstoqueFacil.service.ProdutoService.LIMITE_ESTOQUE_BAIXO));

        List<Map.Entry<LocalDate, String>> atividadesRecentes = new ArrayList<>();
        movimentacaoRepository.findTop5ByOrderByDataMovimentacaoDescIdMovimentacaoDesc().forEach(mov -> {
            String tipo = mov.getTipo() == com.EstoqueFacil.EstoqueFacil.model.TipoMovimentacao.SAIDA
                ? "Saída" : "Entrada";
            String nomeProduto = mov.getProduto() != null ? mov.getProduto().getNome() : "Produto";
            atividadesRecentes.add(new AbstractMap.SimpleEntry<>(mov.getDataMovimentacao(),
                tipo + ": " + nomeProduto + " (" + mov.getQuantidade() + " un.)"));
        });
        requisicaoRepository.findTop5ByOrderByDataRequisicaoDescIdRequisicaoDesc().forEach(req -> {
            String setor = req.getSetor() != null ? req.getSetor().getNomeSetor() : "Setor não informado";
            atividadesRecentes.add(new AbstractMap.SimpleEntry<>(req.getDataRequisicao(),
                "Requisição #" + req.getIdRequisicao() + " (" + req.getStatus() + ") - " + setor));
        });
        model.addAttribute("atividades", atividadesRecentes.stream()
            .sorted(Map.Entry.<LocalDate, String>comparingByKey(
                Comparator.nullsLast(Comparator.reverseOrder())))
            .limit(5)
            .map(atividade -> atividade.getValue())
            .toList());

        return "telas-gerente/dashboard-gerente";
    }

    @GetMapping("/cadastro-funcionario")
    public String cadastroFuncionario(Model model) {

        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();

        model.addAttribute("setores", setorRepository.findAll());

        return "telas-gerente/cadastro-funcionario";
    }


    @GetMapping("/relatorio-financeiro")
    public String relatorioFinanceiro(Model model) {

        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();

        model.addAttribute("relatorios", relatorioService.buscarTodosRelatorios());
        return "telas-gerente/relatorio-financeiro";
    }

    @PostMapping("/relatorio-financeiro")
    public String criarRelatorio(@ModelAttribute Relatorio relatorio,
                                 RedirectAttributes redirectAttributes) {

        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();

        try {
            String cpfLogado = authUtil.getCpfLogado();
            Funcionario gerente = funcionarioRepository.findByCpf(cpfLogado)
                    .orElseThrow(() -> new NoSuchElementException("Funcionário logado não foi encontrado."));

            // A emissão é sempre "hoje" (é o que o RelatorioService exige) e o
            // emissor é sempre o gerente logado — nada disso vem do formulário.
            relatorio.setDataEmissao(LocalDate.now());
            relatorio.setFuncionario(gerente);

            relatorioService.cadastrarRelatorio(relatorio);

            redirectAttributes.addFlashAttribute("sucesso", "Relatório salvo com sucesso.");
        } catch (ErroDePreenchimentoInvalidoException e) {
            redirectAttributes.addFlashAttribute("erro", e.getMessage());
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("erro",
                    "Não foi possível salvar o relatório. Confira as datas e os valores informados.");
        }

        return "redirect:/relatorio-financeiro";
    }

    @PostMapping("/relatorio-financeiro/{id}/deletar")
    public String deletarRelatorio(@PathVariable int id, RedirectAttributes redirectAttributes) {
        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();

        try {
            Relatorio removido = relatorioService.deletarRelatorioPorId(id);
            redirectAttributes.addFlashAttribute("sucesso",
                    "Relatório '" + removido.getDescricao() + "' apagado com sucesso.");
        } catch (ObjetoNaoEncontrado e) {
            redirectAttributes.addFlashAttribute("erro", e.getMessage());
        }

        return "redirect:/relatorio-financeiro";
    }

    @GetMapping("/analise-gerente")
    public String analiseGerente(Model model) {

        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();

        model.addAttribute("pendentes", requisicaoService.buscarPendentes());
        model.addAttribute("historico", requisicaoService.buscarHistorico());
        model.addAttribute("setores", setorRepository.findAll());

        return "telas-gerente/analise-gerente";
    }

    @PostMapping("/requisicao/aprovar/{id}")
    public String aprovarRequisicao(@PathVariable int id) {
        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();
        requisicaoService.atualizarStatus(id, Status.APROVADO);
        return "redirect:/analise-gerente";
    }

    @PostMapping("/requisicao/rejeitar/{id}")
    public String rejeitarRequisicao(@PathVariable int id) {
        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();
        requisicaoService.atualizarStatus(id, Status.NEGADO);
        return "redirect:/analise-gerente";
    }

    @GetMapping("/desativar-funcionario")
    public String telaDesativarFuncionario(Model model) {

        if (!authUtil.isLogado())
            return "redirect:/login";

        if (!authUtil.hasRole("ROLE_GERENTE"))
            return authUtil.getDashboardRedirect();

        model.addAttribute("funcionarios", funcionarioRepository.findAll());

        return "telas-gerente/desativar-funcionario";
    }

    @PostMapping("/desativar-funcionario/{id}")
    public String alterarStatus(@PathVariable Integer id){
        if (!authUtil.isLogado()) return "redirect:/login";
        if (!authUtil.hasRole("ROLE_GERENTE")) return authUtil.getDashboardRedirect();

        if (id == 1) {
            throw new RuntimeException("O gerente administrador não pode ser desativado.");
        }

        Funcionario funcionario = funcionarioRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Funcionário não encontrado."));

        funcionario.setAtivo(!funcionario.isAtivo());

        funcionarioRepository.save(funcionario);

        return "redirect:/desativar-funcionario";
    }
}