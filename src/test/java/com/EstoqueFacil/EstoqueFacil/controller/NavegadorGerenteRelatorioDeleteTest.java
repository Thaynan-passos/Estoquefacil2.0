package com.EstoqueFacil.EstoqueFacil.controller;

import com.EstoqueFacil.EstoqueFacil.model.Relatorio;
import com.EstoqueFacil.EstoqueFacil.service.RelatorioService;
import com.EstoqueFacil.EstoqueFacil.utils.AuthUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NavegadorGerenteRelatorioDeleteTest {

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void gerentePodeApagarRelatorioPorId() {
        autenticar("ROLE_GERENTE");
        RelatorioService relatorioService = mock(RelatorioService.class);
        Relatorio relatorio = new Relatorio();
        relatorio.setDescricao("Fechamento mensal");
        when(relatorioService.deletarRelatorioPorId(17)).thenReturn(relatorio);

        NavegadorGerenteController controller = criarController(relatorioService);
        RedirectAttributes redirectAttributes = new RedirectAttributesModelMap();

        String resultado = controller.deletarRelatorio(17, redirectAttributes);

        assertEquals("redirect:/relatorio-financeiro", resultado);
        assertEquals("Relatório 'Fechamento mensal' apagado com sucesso.",
                redirectAttributes.getFlashAttributes().get("sucesso"));
        verify(relatorioService).deletarRelatorioPorId(17);
    }

    @Test
    void usuarioSemPermissaoNaoPodeApagarRelatorio() {
        autenticar("ROLE_FINANCEIRO");
        RelatorioService relatorioService = mock(RelatorioService.class);
        NavegadorGerenteController controller = criarController(relatorioService);

        String resultado = controller.deletarRelatorio(17, new RedirectAttributesModelMap());

        assertEquals("redirect:/dashboard-funcionario", resultado);
        verifyNoInteractions(relatorioService);
    }

    private NavegadorGerenteController criarController(RelatorioService relatorioService) {
        NavegadorGerenteController controller = new NavegadorGerenteController();
        ReflectionTestUtils.setField(controller, "authUtil", new AuthUtil());
        ReflectionTestUtils.setField(controller, "relatorioService", relatorioService);
        return controller;
    }

    private void autenticar(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "12345678900", "senha", List.of(new SimpleGrantedAuthority(role))));
    }
}
