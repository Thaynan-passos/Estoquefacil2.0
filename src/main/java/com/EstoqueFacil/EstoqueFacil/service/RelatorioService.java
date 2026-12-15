package com.EstoqueFacil.EstoqueFacil.service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;


import com.EstoqueFacil.EstoqueFacil.exception.ObjetoNaoEncontrado;
import org.springframework.stereotype.Service;

import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import com.EstoqueFacil.EstoqueFacil.model.Movimentacao;
import com.EstoqueFacil.EstoqueFacil.model.Relatorio;
import com.EstoqueFacil.EstoqueFacil.model.Status;
import com.EstoqueFacil.EstoqueFacil.model.TipoMovimentacao;
import com.EstoqueFacil.EstoqueFacil.repository.MovimentacaoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.RelatorioRepository;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.HeaderFooter;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

@Service
public class RelatorioService {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Locale LOCALE_PT_BR = Locale.forLanguageTag("pt-BR");

    private static final Color COR_PRIMARIA = new Color(30, 58, 138);
    private static final Color COR_SECUNDARIA = new Color(239, 246, 255);
    private static final Color COR_ZEBRA = new Color(248, 250, 252);
    private static final Color COR_BORDA = new Color(203, 213, 225);

    private final RelatorioRepository relatorioRepository;
    private final MovimentacaoRepository movimentacaoRepository;

    public RelatorioService(RelatorioRepository relatorioRepository,
                            MovimentacaoRepository movimentacaoRepository) {
        this.relatorioRepository = relatorioRepository;
        this.movimentacaoRepository = movimentacaoRepository;
    }

    public void validarDataEmissao(LocalDate dataEmissao) {

        if (!dataEmissao.isEqual(LocalDate.now())){
            throw new ErroDePreenchimentoInvalidoException("A data da emissão deve se referir apenas a hoje");
        }
    }

    public void validarDataCriacao(LocalDate dataInicio) {

        if(dataInicio.isAfter(LocalDate.now())){
            throw new ErroDePreenchimentoInvalidoException("A data de início não pode ser futura");
        }
    }

    public void validarDataFim(LocalDate dataFim, LocalDate dataInicio) {

        if(dataFim.isBefore(dataInicio)) throw new ErroDePreenchimentoInvalidoException("O fim não pode ser antes do início");
    }

    public Relatorio cadastrarRelatorio(Relatorio relatorioModel) {
        validarRelatorio(relatorioModel);
        TotaisMovimentacoes totais = calcularTotais(buscarMovimentacoesPorPeriodo(
            relatorioModel.getDataInicio(), relatorioModel.getDataFim()));
        relatorioModel.setValorTotalEntrada(totais.entradas());
        relatorioModel.setValorTotalSaida(totais.saidas());
        return relatorioRepository.save(relatorioModel);
    }

    public byte[] gerarPdf() {
        return gerarPdf(null, null);
    }

    public byte[] gerarPdf(LocalDate dataInicio, LocalDate dataFim) {
        if (dataInicio != null && dataFim != null && dataFim.isBefore(dataInicio)) {
            throw new ErroDePreenchimentoInvalidoException("O fim não pode ser antes do início");
        }

        List<Movimentacao> movimentacoes = buscarMovimentacoesPorPeriodo(dataInicio, dataFim).stream()
                .filter(m -> m != null && m.getStatus() != Status.NEGADO)
                .toList();
        return gerarPdf(dataInicio, dataFim, null, movimentacoes);
    }

    public byte[] gerarPdf(Relatorio relatorio) {
        if (relatorio == null) {
            throw new ObjetoNaoEncontrado("Relatório não encontrado.");
        }

        List<Movimentacao> movimentacoes = buscarMovimentacoesPorPeriodo(
                relatorio.getDataInicio(), relatorio.getDataFim()).stream()
                .filter(m -> m != null && m.getStatus() != Status.NEGADO)
                .toList();
        return gerarPdf(relatorio.getDataInicio(), relatorio.getDataFim(), relatorio, movimentacoes);
    }

    private byte[] gerarPdf(LocalDate dataInicio, LocalDate dataFim, Relatorio relatorio,
                            List<Movimentacao> movimentacoes) {
        TotaisMovimentacoes totais = calcularTotais(movimentacoes);
        BigDecimal saldo = totais.entradas().subtract(totais.saidas());

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 36, 36, 40, 40);
            try {
                PdfWriter.getInstance(doc, out);

                HeaderFooter footer = new HeaderFooter(
                        new Phrase("Estoque Fácil — Relatório Financeiro | Página ",
                                FontFactory.getFont(FontFactory.HELVETICA, 8, Color.GRAY)),
                        true);
                footer.setAlignment(Element.ALIGN_CENTER);
                footer.setBorder(PdfPCell.TOP);
                footer.setBorderColor(COR_BORDA);
                doc.setFooter(footer);

                doc.open();

                adicionarCabecalho(doc, dataInicio, dataFim);
                if (relatorio != null) {
                    adicionarIdentificacaoRelatorio(doc, relatorio);
                }
                adicionarTabelaResumo(doc, totais.entradas(), totais.saidas(), saldo);
                adicionarTabelaMovimentacoes(doc, movimentacoes);

            } catch (Exception e) {
                throw new RuntimeException("Erro ao gerar PDF", e);
            } finally {
                if (doc.isOpen()) {
                    doc.close();
                }
            }

            return out.toByteArray();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new ErroDePreenchimentoInvalidoException("Erro ao gerar PDF");
        }
    }

    private List<Movimentacao> buscarMovimentacoesPorPeriodo(LocalDate dataInicio, LocalDate dataFim) {
        if (dataInicio != null && dataFim != null) {
            return movimentacaoRepository.findByDataMovimentacaoBetweenOrderByDataMovimentacaoDescIdMovimentacaoDesc(dataInicio, dataFim);
        }
        if (dataInicio != null) {
            return movimentacaoRepository.findByDataMovimentacaoGreaterThanEqualOrderByDataMovimentacaoDescIdMovimentacaoDesc(dataInicio);
        }
        if (dataFim != null) {
            return movimentacaoRepository.findByDataMovimentacaoLessThanEqualOrderByDataMovimentacaoDescIdMovimentacaoDesc(dataFim);
        }
        return movimentacaoRepository.findAllByOrderByDataMovimentacaoDescIdMovimentacaoDesc();
    }

    private TotaisMovimentacoes calcularTotais(List<Movimentacao> movimentacoes) {
        BigDecimal entradas = BigDecimal.ZERO;
        BigDecimal saidas = BigDecimal.ZERO;

        for (Movimentacao movimentacao : movimentacoes) {
            if (movimentacao == null || movimentacao.getStatus() == Status.NEGADO) {
                continue;
            }

            BigDecimal valor = calcularValorMovimentacao(movimentacao);
            if (resolverTipoMovimentacao(movimentacao) == TipoMovimentacao.SAIDA) {
                saidas = saidas.add(valor);
            } else {
                entradas = entradas.add(valor);
            }
        }
        return new TotaisMovimentacoes(entradas, saidas);
    }

    private record TotaisMovimentacoes(BigDecimal entradas, BigDecimal saidas) {
    }

    private void adicionarCabecalho(Document doc, LocalDate dataInicio, LocalDate dataFim) {
        Font fontMarca = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, Color.WHITE);
        Font fontSubtitulo = FontFactory.getFont(FontFactory.HELVETICA, 11, new Color(219, 234, 254));
        Font fontMetaLabel = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, COR_PRIMARIA);
        Font fontMetaValor = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.DARK_GRAY);

        PdfPTable banner = new PdfPTable(1);
        banner.setWidthPercentage(100);

        PdfPCell cellTitulo = new PdfPCell();
        cellTitulo.setBackgroundColor(COR_PRIMARIA);
        cellTitulo.setBorder(PdfPCell.NO_BORDER);
        cellTitulo.setPadding(14);
        Paragraph pMarca = new Paragraph("ESTOQUE FÁCIL", fontMarca);
        Paragraph pSub = new Paragraph("RELATÓRIO FINANCEIRO DE ENTRADAS E SAÍDAS", fontSubtitulo);
        pSub.setSpacingBefore(3);
        cellTitulo.addElement(pMarca);
        cellTitulo.addElement(pSub);
        banner.addCell(cellTitulo);

        PdfPTable meta = new PdfPTable(2);
        meta.setWidthPercentage(100);
        meta.setSpacingAfter(14);

        PdfPCell cellPeriodo = new PdfPCell();
        cellPeriodo.setBackgroundColor(COR_SECUNDARIA);
        cellPeriodo.setBorderColor(COR_BORDA);
        cellPeriodo.setPadding(8);
        Phrase frasePeriodo = new Phrase();
        frasePeriodo.add(new Phrase("Período selecionado: ", fontMetaLabel));
        frasePeriodo.add(new Phrase(formatarPeriodo(dataInicio, dataFim), fontMetaValor));
        cellPeriodo.setPhrase(frasePeriodo);

        PdfPCell cellEmissao = new PdfPCell();
        cellEmissao.setBackgroundColor(COR_SECUNDARIA);
        cellEmissao.setBorderColor(COR_BORDA);
        cellEmissao.setHorizontalAlignment(Element.ALIGN_RIGHT);
        cellEmissao.setPadding(8);
        Phrase fraseEmissao = new Phrase();
        fraseEmissao.add(new Phrase("Data de geração: ", fontMetaLabel));
        fraseEmissao.add(new Phrase(LocalDate.now().format(DATE_FORMATTER), fontMetaValor));
        cellEmissao.setPhrase(fraseEmissao);

        meta.addCell(cellPeriodo);
        meta.addCell(cellEmissao);

        doc.add(banner);
        doc.add(meta);
    }

    private void adicionarIdentificacaoRelatorio(Document doc, Relatorio relatorio) throws Exception {
        Font fontDescricao = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, COR_PRIMARIA);
        Paragraph identificacao = new Paragraph(relatorio.getDescricao(), fontDescricao);
        identificacao.setSpacingAfter(12);
        doc.add(identificacao);
    }

    private void adicionarTabelaResumo(Document doc,
                                       BigDecimal totalEntradas,
                                       BigDecimal totalSaidas,
                                       BigDecimal saldo) {
        Font fontSecao = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, COR_PRIMARIA);
        Paragraph titulo = new Paragraph("Resumo Financeiro das Movimentações", fontSecao);
        titulo.setSpacingAfter(6);
        doc.add(titulo);

        PdfPTable tabela = new PdfPTable(3);
        tabela.setWidthPercentage(100);
        tabela.setSpacingAfter(16);

        adicionarCabecalhoCelula(tabela, "Total de Entradas", Element.ALIGN_CENTER);
        adicionarCabecalhoCelula(tabela, "Total de Saídas", Element.ALIGN_CENTER);
        adicionarCabecalhoCelula(tabela, "Saldo do Período", Element.ALIGN_CENTER);

        Font fontValor = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, Color.DARK_GRAY);
        adicionarCelulaValor(tabela, formatarMoeda(totalEntradas), fontValor, Element.ALIGN_CENTER, Color.WHITE);
        adicionarCelulaValor(tabela, formatarMoeda(totalSaidas), fontValor, Element.ALIGN_CENTER, Color.WHITE);
        adicionarCelulaValor(tabela, formatarMoeda(saldo), fontValor, Element.ALIGN_CENTER, Color.WHITE);

        doc.add(tabela);
    }

    private void adicionarTabelaMovimentacoes(Document doc, List<Movimentacao> movimentacoes) {
        Font fontSecao = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, COR_PRIMARIA);
        Paragraph titulo = new Paragraph("Movimentações no Período", fontSecao);
        titulo.setSpacingAfter(6);
        doc.add(titulo);

        PdfPTable tabela = new PdfPTable(new float[]{1.3f, 1.1f, 2.0f, 2.5f, 0.8f, 1.5f, 1.6f});
        tabela.setWidthPercentage(100);
        tabela.setHeaderRows(1);
        tabela.setSpacingAfter(16);

        adicionarCabecalhoCelula(tabela, "Data", Element.ALIGN_CENTER);
        adicionarCabecalhoCelula(tabela, "Tipo", Element.ALIGN_CENTER);
        adicionarCabecalhoCelula(tabela, "Produto", Element.ALIGN_LEFT);
        adicionarCabecalhoCelula(tabela, "Descrição", Element.ALIGN_LEFT);
        adicionarCabecalhoCelula(tabela, "Qtd", Element.ALIGN_RIGHT);
        adicionarCabecalhoCelula(tabela, "Valor Unit.", Element.ALIGN_RIGHT);
        adicionarCabecalhoCelula(tabela, "Valor Total", Element.ALIGN_RIGHT);

        Font fontCelula = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.DARK_GRAY);

        if (movimentacoes.isEmpty()) {
            PdfPCell vazia = new PdfPCell(new Phrase("Nenhuma movimentação registrada no período selecionado.", fontCelula));
            vazia.setColspan(7);
            vazia.setHorizontalAlignment(Element.ALIGN_CENTER);
            vazia.setPadding(10);
            vazia.setBorderColor(COR_BORDA);
            tabela.addCell(vazia);
        } else {
            boolean zebra = false;
            for (Movimentacao mov : movimentacoes) {
                Color fundo = zebra ? COR_ZEBRA : Color.WHITE;
                zebra = !zebra;

                String data = mov.getDataMovimentacao() != null
                        ? mov.getDataMovimentacao().format(DATE_FORMATTER)
                        : "-";
                String tipo = resolverTipoMovimentacao(mov) == TipoMovimentacao.SAIDA ? "Saída" : "Entrada";
                String produto = mov.getProduto() != null && mov.getProduto().getNome() != null
                        ? mov.getProduto().getNome()
                        : "-";
                String descricao = mov.getDescricao() != null ? mov.getDescricao() : "-";
                BigDecimal valorUnitario = (mov.getProduto() != null && mov.getProduto().getValorUnitario() != null)
                        ? mov.getProduto().getValorUnitario()
                        : BigDecimal.ZERO;
                BigDecimal valorTotal = valorUnitario.multiply(BigDecimal.valueOf(mov.getQuantidade()));

                adicionarCelulaValor(tabela, data, fontCelula, Element.ALIGN_CENTER, fundo);
                adicionarCelulaValor(tabela, tipo, fontCelula, Element.ALIGN_CENTER, fundo);
                adicionarCelulaValor(tabela, produto, fontCelula, Element.ALIGN_LEFT, fundo);
                adicionarCelulaValor(tabela, descricao, fontCelula, Element.ALIGN_LEFT, fundo);
                adicionarCelulaValor(tabela, String.valueOf(mov.getQuantidade()), fontCelula, Element.ALIGN_RIGHT, fundo);
                adicionarCelulaValor(tabela, formatarMoeda(valorUnitario), fontCelula, Element.ALIGN_RIGHT, fundo);
                adicionarCelulaValor(tabela, formatarMoeda(valorTotal), fontCelula, Element.ALIGN_RIGHT, fundo);
            }
        }

        doc.add(tabela);
    }

    private void adicionarCabecalhoCelula(PdfPTable tabela, String texto, int alinhamento) {
        Font fontHeader = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
        PdfPCell cell = new PdfPCell(new Phrase(texto, fontHeader));
        cell.setBackgroundColor(COR_PRIMARIA);
        cell.setHorizontalAlignment(alinhamento);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPadding(6);
        cell.setBorderColor(COR_BORDA);
        tabela.addCell(cell);
    }

    private void adicionarCelulaValor(PdfPTable tabela, String texto, Font font, int alinhamento, Color fundo) {
        PdfPCell cell = new PdfPCell(new Phrase(texto, font));
        cell.setBackgroundColor(fundo);
        cell.setHorizontalAlignment(alinhamento);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPadding(6);
        cell.setBorderColor(COR_BORDA);
        tabela.addCell(cell);
    }

    private BigDecimal calcularValorMovimentacao(Movimentacao mov) {
        if (mov.getProduto() == null || mov.getProduto().getValorUnitario() == null) {
            return BigDecimal.ZERO;
        }
        return mov.getProduto().getValorUnitario().multiply(BigDecimal.valueOf(mov.getQuantidade()));
    }

    private TipoMovimentacao resolverTipoMovimentacao(Movimentacao mov) {
        if (mov.getTipo() != null) {
            return mov.getTipo();
        }
        String desc = mov.getDescricao() != null ? mov.getDescricao().toLowerCase(LOCALE_PT_BR) : "";
        if (desc.contains("saída") || desc.contains("saida")) {
            return TipoMovimentacao.SAIDA;
        }
        return TipoMovimentacao.ENTRADA;
    }

    private String formatarPeriodo(LocalDate dataInicio, LocalDate dataFim) {
        if (dataInicio != null && dataFim != null) {
            return dataInicio.format(DATE_FORMATTER) + " até " + dataFim.format(DATE_FORMATTER);
        }
        if (dataInicio != null) {
            return "A partir de " + dataInicio.format(DATE_FORMATTER);
        }
        if (dataFim != null) {
            return "Até " + dataFim.format(DATE_FORMATTER);
        }
        return "Todo o período";
    }

    public String formatarMoeda(BigDecimal valor) {
        BigDecimal valorSeguro = valor != null ? valor : BigDecimal.ZERO;
        NumberFormat formatador = NumberFormat.getCurrencyInstance(LOCALE_PT_BR);
        return formatador.format(valorSeguro).replace('\u00A0', ' ');
    }

    public Relatorio buscarPorId(Integer id){
        return relatorioRepository.findById(id).orElseThrow(() -> new ObjetoNaoEncontrado("Nenhum relatório foi encontrado"));
    }

    public Relatorio buscarPorDataEmissao(LocalDate dataEmissao){

         return relatorioRepository.findByDataEmissao(dataEmissao).orElseThrow(() -> new ObjetoNaoEncontrado("Nenhum relatório foi encontrado."));
    }

    public List<Relatorio> buscarTodosRelatorios() {
        return relatorioRepository.findAll();
    }


    public Relatorio atualizarPorDataEmitida(LocalDate dataEmissao, Relatorio dadosAtualizados) {

        Relatorio relatorioNovo = buscarPorDataEmissao(dataEmissao);

        relatorioNovo.setDataFim(dadosAtualizados.getDataFim());
        relatorioNovo.setDescricao(dadosAtualizados.getDescricao());

        return relatorioRepository.save(relatorioNovo);
    }

    public Relatorio deletarRelatorioPorId(int id){
        if(!relatorioRepository.existsById(id)) {
            throw new ObjetoNaoEncontrado("Não existe nenhum relatório com o id " + id);
        }

        Relatorio relatorio = relatorioRepository.findById(id).orElseThrow(() -> new ObjetoNaoEncontrado("Não existe nenhum relatório com o id " + id));

        relatorioRepository.deleteById(id);

        return relatorio;
    }

    public void validarRelatorio(Relatorio relatorio){
        validarDataEmissao(relatorio.getDataEmissao());
        validarDataCriacao(relatorio.getDataInicio());
        validarDataFim(relatorio.getDataFim(), relatorio.getDataInicio());
    }

}
