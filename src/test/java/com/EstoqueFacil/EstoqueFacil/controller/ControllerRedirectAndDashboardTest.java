package com.EstoqueFacil.EstoqueFacil.controller;

import com.EstoqueFacil.EstoqueFacil.model.Movimentacao;
import com.EstoqueFacil.EstoqueFacil.model.Produto;
import com.EstoqueFacil.EstoqueFacil.model.Requisicao;
import com.EstoqueFacil.EstoqueFacil.model.Setor;
import com.EstoqueFacil.EstoqueFacil.model.Status;
import com.EstoqueFacil.EstoqueFacil.model.TipoMovimentacao;
import com.EstoqueFacil.EstoqueFacil.repository.FuncionarioRepository;
import com.EstoqueFacil.EstoqueFacil.repository.MovimentacaoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.ProdutoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.RequisicaoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.SetorRepository;
import com.EstoqueFacil.EstoqueFacil.service.FuncionarioService;
import com.EstoqueFacil.EstoqueFacil.service.ProdutoService;
import com.EstoqueFacil.EstoqueFacil.service.RelatorioService;
import com.EstoqueFacil.EstoqueFacil.service.RequisicaoService;
import com.EstoqueFacil.EstoqueFacil.service.SetorService;
import com.EstoqueFacil.EstoqueFacil.utils.AuthUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ControllerRedirectAndDashboardTest {

    private final AuthUtil authUtil = new AuthUtil();

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    private void autenticar(String role) {
        var auth = new UsernamePasswordAuthenticationToken(
                "12345678900",
                "senha",
                List.of(new SimpleGrantedAuthority(role))
        );
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    void authUtilDeveRedirecionarParaDashboardDoCargoReal() {
        assertEquals("redirect:/login", authUtil.getDashboardRedirect());

        autenticar("ROLE_GERENTE");
        assertEquals("redirect:/dashboard-gerente", authUtil.getDashboardRedirect());

        autenticar("ROLE_ALMOXARIFADO");
        assertEquals("redirect:/dashboard-almoxarife", authUtil.getDashboardRedirect());

        autenticar("ROLE_FINANCEIRO");
        assertEquals("redirect:/dashboard-funcionario", authUtil.getDashboardRedirect());
    }

    @Test
    void redirectsDeAcessoNegadoDevemLevarAoDashboardDoCargoReal() {
        NavegadorGerenteController gerenteController = new NavegadorGerenteController();
        ReflectionTestUtils.setField(gerenteController, "authUtil", authUtil);

        CadastroSetorController setorController = new CadastroSetorController(
                new SetorService(null),
                null,
                authUtil
        );

        NavegadorAlmoxarifeController almoxarifeController = new NavegadorAlmoxarifeController();
        ReflectionTestUtils.setField(almoxarifeController, "authUtil", authUtil);

        ControleEstoqueController estoqueController = new ControleEstoqueController();
        ReflectionTestUtils.setField(estoqueController, "authUtil", authUtil);

        NavegadorFinanceiroController financeiroController = new NavegadorFinanceiroController();
        ReflectionTestUtils.setField(financeiroController, "authUtil", authUtil);

        Model model = new ExtendedModelMap();

        // Almoxarife tentando rotas de gerente ou financeiro
        autenticar("ROLE_ALMOXARIFADO");
        assertEquals("redirect:/dashboard-almoxarife", gerenteController.relatorioFinanceiro(model));
        assertEquals("redirect:/dashboard-almoxarife", gerenteController.alterarStatus(2));
        assertEquals("redirect:/dashboard-almoxarife", setorController.telaSetores(model));
        assertEquals("redirect:/dashboard-almoxarife", financeiroController.requisicoes(model));

        // Financeiro tentando rotas de gerente ou almoxarife
        autenticar("ROLE_FINANCEIRO");
        assertEquals("redirect:/dashboard-funcionario", gerenteController.analiseGerente(model));
        assertEquals("redirect:/dashboard-funcionario", almoxarifeController.inventario(model));
        assertEquals("redirect:/dashboard-funcionario", estoqueController.controleEstoque(model));

        // Gerente tentando rotas de almoxarife ou financeiro
        autenticar("ROLE_GERENTE");
        assertEquals("redirect:/dashboard-gerente", almoxarifeController.entradaMateriais(model));
        assertEquals("redirect:/dashboard-gerente", estoqueController.controleEstoque(model));
        assertEquals("redirect:/dashboard-gerente", financeiroController.minhasSolicitacoes());
    }

    @Test
    void dashboardGerenteDeveConsultarEstoqueBaixoEAtividadesDoBanco() {
        autenticar("ROLE_GERENTE");

        ProdutoRepository produtoRepo = (ProdutoRepository) Proxy.newProxyInstance(
                ProdutoRepository.class.getClassLoader(),
                new Class<?>[]{ProdutoRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findAll" -> List.of(new Produto("Resma", "111", BigDecimal.TEN));
                    case "count" -> 1L;
                    case "countProdutosComEstoqueBaixo" -> 4L;
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        Movimentacao mov = new Movimentacao();
        mov.setDataMovimentacao(LocalDate.of(2026, 12, 7));
        mov.setTipo(TipoMovimentacao.ENTRADA);
        mov.setProduto(new Produto("Resma", "111", BigDecimal.TEN));
        mov.setQuantidade(12);
        mov.setDescricao("Reposição");

        MovimentacaoRepository movRepo = (MovimentacaoRepository) Proxy.newProxyInstance(
                MovimentacaoRepository.class.getClassLoader(),
                new Class<?>[]{MovimentacaoRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findTop5ByOrderByDataMovimentacaoDescIdMovimentacaoDesc" -> List.of(mov);
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        Setor setor = new Setor();
        setor.setNomeSetor("Financeiro");
        Requisicao req = new Requisicao();
        req.setIdRequisicao(7);
        req.setDataRequisicao(LocalDate.of(2026, 12, 6));
        req.setStatus(Status.PENDENTE);
        req.setSetor(setor);

        RequisicaoRepository reqRepo = (RequisicaoRepository) Proxy.newProxyInstance(
                RequisicaoRepository.class.getClassLoader(),
                new Class<?>[]{RequisicaoRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findAll" -> List.of(req);
                    case "count" -> 1L;
                    case "findTop5ByOrderByDataRequisicaoDescIdRequisicaoDesc" -> List.of(req);
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        FuncionarioRepository funcRepo = (FuncionarioRepository) Proxy.newProxyInstance(
                FuncionarioRepository.class.getClassLoader(),
                new Class<?>[]{FuncionarioRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findAll" -> List.of();
                    case "count" -> 0L;
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        NavegadorGerenteController controller = new NavegadorGerenteController();
        ReflectionTestUtils.setField(controller, "authUtil", authUtil);
        ReflectionTestUtils.setField(controller, "produtoRepository", produtoRepo);
        ReflectionTestUtils.setField(controller, "funcionarioRepository", funcRepo);
        ReflectionTestUtils.setField(controller, "movimentacaoRepository", movRepo);
        ReflectionTestUtils.setField(controller, "requisicaoRepository", reqRepo);

        ExtendedModelMap model = new ExtendedModelMap();
        String view = controller.dashboardGerente(model);

        assertEquals("telas-gerente/dashboard-gerente", view);
        assertEquals(4L, model.getAttribute("estoqueBaixo"));

        @SuppressWarnings("unchecked")
        List<String> atividades = (List<String>) model.getAttribute("atividades");
        assertEquals(2, atividades.size());
        assertTrue(atividades.get(0).contains("Entrada: Resma (12 un.)"));
        assertTrue(atividades.get(1).contains("Requisição #7 (PENDENTE) - Financeiro"));
        assertFalse(atividades.contains("Sistema iniciado"));
    }
}
