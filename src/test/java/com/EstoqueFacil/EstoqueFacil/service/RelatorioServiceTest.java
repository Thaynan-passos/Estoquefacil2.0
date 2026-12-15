package com.EstoqueFacil.EstoqueFacil.service;

import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import com.EstoqueFacil.EstoqueFacil.model.Movimentacao;
import com.EstoqueFacil.EstoqueFacil.model.Produto;
import com.EstoqueFacil.EstoqueFacil.model.Relatorio;
import com.EstoqueFacil.EstoqueFacil.model.Status;
import com.EstoqueFacil.EstoqueFacil.model.TipoMovimentacao;
import com.EstoqueFacil.EstoqueFacil.repository.MovimentacaoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.RelatorioRepository;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RelatorioServiceTest {

    private List<Movimentacao> movimentacoes;
    private List<Relatorio> relatorios;
    private RelatorioService relatorioService;

    @BeforeEach
    void setUp() {
        movimentacoes = new ArrayList<>();
        relatorios = new ArrayList<>();

        RelatorioRepository fakeRelatorioRepo = (RelatorioRepository) Proxy.newProxyInstance(
                RelatorioRepository.class.getClassLoader(),
                new Class<?>[]{RelatorioRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findAll" -> new ArrayList<>(relatorios);
                    case "save" -> {
                        Relatorio relatorio = (Relatorio) args[0];
                        relatorios.add(relatorio);
                        yield relatorio;
                    }
                    default -> throw new UnsupportedOperationException("Método não simulado: " + method.getName());
                }
        );

        MovimentacaoRepository fakeMovRepo = (MovimentacaoRepository) Proxy.newProxyInstance(
                MovimentacaoRepository.class.getClassLoader(),
                new Class<?>[]{MovimentacaoRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findByDataMovimentacaoBetweenOrderByDataMovimentacaoDescIdMovimentacaoDesc" -> {
                        LocalDate inicio = (LocalDate) args[0];
                        LocalDate fim = (LocalDate) args[1];
                        yield movimentacoes.stream()
                                .filter(m -> !m.getDataMovimentacao().isBefore(inicio) && !m.getDataMovimentacao().isAfter(fim))
                                .toList();
                    }
                    case "findByDataMovimentacaoGreaterThanEqualOrderByDataMovimentacaoDescIdMovimentacaoDesc" -> {
                        LocalDate inicio = (LocalDate) args[0];
                        yield movimentacoes.stream()
                                .filter(m -> !m.getDataMovimentacao().isBefore(inicio))
                                .toList();
                    }
                    case "findByDataMovimentacaoLessThanEqualOrderByDataMovimentacaoDescIdMovimentacaoDesc" -> {
                        LocalDate fim = (LocalDate) args[0];
                        yield movimentacoes.stream()
                                .filter(m -> !m.getDataMovimentacao().isAfter(fim))
                                .toList();
                    }
                    case "findAllByOrderByDataMovimentacaoDescIdMovimentacaoDesc" -> new ArrayList<>(movimentacoes);
                    default -> throw new UnsupportedOperationException("Método não simulado: " + method.getName());
                }
        );

        relatorioService = new RelatorioService(fakeRelatorioRepo, fakeMovRepo);
    }

    @Test
    void deveFormatarValoresMonetariosEmPtBr() {
        assertEquals("R$ 1.234,56", relatorioService.formatarMoeda(new BigDecimal("1234.56")));
        assertEquals("R$ 0,00", relatorioService.formatarMoeda(BigDecimal.ZERO));
    }

    @Test
    void deveSalvarTotaisCalculadosPelasMovimentacoesDoPeriodo() {
        LocalDate inicio = LocalDate.now().minusDays(7);
        LocalDate fim = LocalDate.now();
        Produto produto = new Produto("Papel", "333", new BigDecimal("12.50"));

        Movimentacao entrada = new Movimentacao();
        entrada.setDataMovimentacao(inicio.plusDays(2));
        entrada.setTipo(TipoMovimentacao.ENTRADA);
        entrada.setStatus(Status.APROVADO);
        entrada.setProduto(produto);
        entrada.setQuantidade(10);
        movimentacoes.add(entrada);

        Movimentacao saida = new Movimentacao();
        saida.setDataMovimentacao(inicio.plusDays(3));
        saida.setTipo(TipoMovimentacao.SAIDA);
        saida.setStatus(Status.APROVADO);
        saida.setProduto(produto);
        saida.setQuantidade(2);
        movimentacoes.add(saida);

        Movimentacao negada = new Movimentacao();
        negada.setDataMovimentacao(inicio.plusDays(4));
        negada.setTipo(TipoMovimentacao.ENTRADA);
        negada.setStatus(Status.NEGADO);
        negada.setProduto(produto);
        negada.setQuantidade(100);
        movimentacoes.add(negada);

        Relatorio relatorio = new Relatorio();
        relatorio.setDataEmissao(LocalDate.now());
        relatorio.setDataInicio(inicio);
        relatorio.setDataFim(fim);
        relatorio.setDescricao("Movimentações da semana");
        relatorio.setValorTotalEntrada(new BigDecimal("999999.99"));
        relatorio.setValorTotalSaida(new BigDecimal("999999.99"));

        relatorioService.cadastrarRelatorio(relatorio);

        assertEquals(new BigDecimal("125.00"), relatorio.getValorTotalEntrada());
        assertEquals(new BigDecimal("25.00"), relatorio.getValorTotalSaida());
    }

    @Test
    void deveGerarPdfComCabecalhoTabelaETotaisDasMovimentacoesDoPeriodo() throws Exception {
        Produto notebook = new Produto("Notebook Pro", "111", new BigDecimal("1234.56"));
        Produto mouse = new Produto("Mouse USB", "222", new BigDecimal("50.00"));

        Movimentacao entradaPeriodo = new Movimentacao();
        entradaPeriodo.setDataMovimentacao(LocalDate.of(2026, 12, 3));
        entradaPeriodo.setTipo(TipoMovimentacao.ENTRADA);
        entradaPeriodo.setStatus(Status.APROVADO);
        entradaPeriodo.setProduto(notebook);
        entradaPeriodo.setQuantidade(1);
        entradaPeriodo.setDescricao("Compra de estoque");

        Movimentacao saidaPeriodo = new Movimentacao();
        saidaPeriodo.setDataMovimentacao(LocalDate.of(2026, 12, 5));
        saidaPeriodo.setTipo(TipoMovimentacao.SAIDA);
        saidaPeriodo.setStatus(Status.APROVADO);
        saidaPeriodo.setProduto(mouse);
        saidaPeriodo.setQuantidade(4);
        saidaPeriodo.setDescricao("Entrega para TI");

        Movimentacao foraDoPeriodo = new Movimentacao();
        foraDoPeriodo.setDataMovimentacao(LocalDate.of(2026, 11, 10));
        foraDoPeriodo.setTipo(TipoMovimentacao.ENTRADA);
        foraDoPeriodo.setStatus(Status.APROVADO);
        foraDoPeriodo.setProduto(mouse);
        foraDoPeriodo.setQuantidade(100);
        foraDoPeriodo.setDescricao("Movimentação antiga");

        movimentacoes.add(entradaPeriodo);
        movimentacoes.add(saidaPeriodo);
        movimentacoes.add(foraDoPeriodo);

        Relatorio antigo = new Relatorio();
        antigo.setDescricao("Relatório de outro período");
        relatorios.add(antigo);

        byte[] pdfBytes = relatorioService.gerarPdf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7));
        assertTrue(pdfBytes.length > 0);

        try (PdfReader reader = new PdfReader(pdfBytes)) {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            String texto = extractor.getTextFromPage(1);

            assertTrue(texto.contains("ESTOQUE FÁCIL"));
            assertTrue(texto.contains("RELATÓRIO FINANCEIRO"));
            assertTrue(texto.contains("01/12/2026 até 07/12/2026"));
            assertTrue(texto.contains("R$ 1.234,56"));
            assertTrue(texto.contains("R$ 200,00"));
            assertTrue(texto.contains("R$ 1.034,56"));
            assertTrue(texto.contains("Notebook Pro"));
            assertTrue(texto.contains("Mouse USB"));
            assertFalse(texto.contains("Movimentação antiga"));
            assertFalse(texto.contains("Lançamentos de Relatórios Registrados"));
            assertFalse(texto.contains("Relatório de outro período"));
        }
    }

    @Test
    void deveGerarPdfSeparadoComSomenteMovimentacoesDoRelatorio() throws Exception {
        Produto produto = new Produto("Teclado", "444", new BigDecimal("80.00"));
        LocalDate inicio = LocalDate.of(2026, 12, 1);
        LocalDate fim = LocalDate.of(2026, 12, 7);

        Movimentacao dentroPeriodo = new Movimentacao();
        dentroPeriodo.setDataMovimentacao(LocalDate.of(2026, 12, 3));
        dentroPeriodo.setTipo(TipoMovimentacao.ENTRADA);
        dentroPeriodo.setStatus(Status.APROVADO);
        dentroPeriodo.setProduto(produto);
        dentroPeriodo.setQuantidade(2);
        dentroPeriodo.setDescricao("Reposição semanal");
        movimentacoes.add(dentroPeriodo);

        Movimentacao foraPeriodo = new Movimentacao();
        foraPeriodo.setDataMovimentacao(LocalDate.of(2026, 11, 30));
        foraPeriodo.setTipo(TipoMovimentacao.ENTRADA);
        foraPeriodo.setStatus(Status.APROVADO);
        foraPeriodo.setProduto(produto);
        foraPeriodo.setQuantidade(20);
        foraPeriodo.setDescricao("Reposição anterior");
        movimentacoes.add(foraPeriodo);

        Relatorio relatorio = new Relatorio();
        relatorio.setDescricao("Fechamento semanal");
        relatorio.setDataEmissao(LocalDate.of(2026, 12, 8));
        relatorio.setDataInicio(inicio);
        relatorio.setDataFim(fim);

        byte[] pdfBytes = relatorioService.gerarPdf(relatorio);

        try (PdfReader reader = new PdfReader(pdfBytes)) {
            String texto = new PdfTextExtractor(reader).getTextFromPage(1);
            assertTrue(texto.contains("Fechamento semanal"));
            assertTrue(texto.contains("Data de geração:"));
            assertFalse(texto.contains("Relatório emitido em"));
            assertTrue(texto.contains("Teclado"));
            assertTrue(texto.contains("R$ 160,00"));
            assertFalse(texto.contains("Reposição anterior"));
        }
    }

    @Test
    void deveRejeitarPeriodoComDataFimAnteriorAoInicio() {
        assertThrows(
                ErroDePreenchimentoInvalidoException.class,
                () -> relatorioService.gerarPdf(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 1))
        );
    }
}
