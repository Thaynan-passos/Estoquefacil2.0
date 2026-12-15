package com.EstoqueFacil.EstoqueFacil.service;

import com.EstoqueFacil.EstoqueFacil.exception.ObjetoNaoEncontrado;
import com.EstoqueFacil.EstoqueFacil.model.*;
import com.EstoqueFacil.EstoqueFacil.repository.FuncionarioSetorRepository;
import com.EstoqueFacil.EstoqueFacil.repository.ProdutoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.RequisicaoRepository;
import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class RequisicaoService {

    private static final String CODIGO_ALFABETO = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RequisicaoRepository requisicaoRepository;
    private final ProdutoRepository produtoRepository;
    private final FuncionarioSetorRepository funcionarioSetorRepository;

    public RequisicaoService(RequisicaoRepository requisicaoRepository,
                             ProdutoRepository produtoRepository, FuncionarioSetorRepository funcionarioSetorRepository) {
        this.requisicaoRepository = requisicaoRepository;
        this.produtoRepository = produtoRepository;
        this.funcionarioSetorRepository = funcionarioSetorRepository;
    }

    public void validarDataRequisicao(LocalDate data) {

        if (data == null) {
            throw new ErroDePreenchimentoInvalidoException(
                    "A data da requisição é obrigatória.");
        }

        if (data.isAfter(LocalDate.now())) {
            throw new ErroDePreenchimentoInvalidoException(
                    "A data não pode ser futura.");
        }
    }

    public void validarRequisicao(Requisicao requisicao) {

        if (requisicao == null) {
            throw new ErroDePreenchimentoInvalidoException(
                    "Requisição inválida.");
        }

        validarDataRequisicao(requisicao.getDataRequisicao());

        if (requisicao.getSetor() == null) {
            throw new ErroDePreenchimentoInvalidoException(
                    "O setor é obrigatório.");
        }
    }

    public Requisicao cadastrarRequisicao(Requisicao requisicao,
                                          Funcionario funcionario) {

        validarRequisicao(requisicao);

        if (funcionario == null) {
            throw new ErroDePreenchimentoInvalidoException(
                    "Funcionário inválido.");
        }

        requisicao.setStatus(Status.PENDENTE);

        requisicao.setFuncionario(funcionario);

        FuncionarioSetor funcionarioSetor = funcionarioSetorRepository
                .findByFuncionario(funcionario)
                .orElseThrow(() ->
                        new ObjetoNaoEncontrado("Funcionário não possui um setor cadastrado."));


        // Associa o setor automaticamente
        requisicao.setSetor(funcionarioSetor.getSetor());

        if (requisicao.getProdutos() == null ||
                requisicao.getProdutos().isEmpty()) {

            throw new ErroDePreenchimentoInvalidoException(
                    "A requisição deve possuir pelo menos um produto.");
        }

        Set<Integer> produtosAdicionados = new HashSet<>();

        for (RequisicaoProduto rp : requisicao.getProdutos()) {

            if (rp == null) {
                throw new ErroDePreenchimentoInvalidoException("Item da requisição inválido.");
            }

            if (rp.getQuantidadeSolicitada() <= 0) {
                throw new ErroDePreenchimentoInvalidoException(
                        "A quantidade deve ser maior que zero.");
            }

            if (rp.getProduto() == null) {
                throw new ObjetoNaoEncontrado(
                        "Produto inválido na requisição.");
            }

            Integer produtoId = rp.getProduto().getIdProduto();

            if (produtoId == null || produtoId <= 0) {
                throw new ObjetoNaoEncontrado(
                        "Produto inválido na requisição.");
            }

            if (!produtosAdicionados.add(produtoId)) {
                throw new ErroDePreenchimentoInvalidoException(
                        "Existem produtos repetidos na requisição.");
            }

            Produto produto = produtoRepository.findById(produtoId)
                    .orElseThrow(() ->
                            new ObjetoNaoEncontrado(
                                    "Produto não encontrado."));

            rp.setProduto(produto);
            rp.setRequisicao(requisicao);
        }

        return requisicaoRepository.save(requisicao);
    }

    public Requisicao buscarPorId(Integer id) {
        return requisicaoRepository.findById(id)
                .orElseThrow(() ->
                        new ObjetoNaoEncontrado(
                                "Nenhuma requisição foi encontrada."));
    }

    public Requisicao buscarPorDataRequisicao(LocalDate dataRequisicao) {

        return requisicaoRepository.findByDataRequisicao(dataRequisicao)
                .orElseThrow(() ->
                        new ObjetoNaoEncontrado(
                                "Nenhuma requisição foi encontrada."));
    }

    public List<Requisicao> buscarTodasRequisicoes() {
        return requisicaoRepository.findAll();
    }

    public List<Requisicao> buscarPorFuncionario(Funcionario funcionario) {
        return requisicaoRepository.findByFuncionarioWithProdutos(funcionario);
    }

    public long totalRequisicoes() {
        return requisicaoRepository.count();
    }

    public long totalPorStatus(Status status) {
        return requisicaoRepository.countByStatus(status);
    }

    public List<Requisicao> buscarPendentes() {
        return requisicaoRepository.findByStatus(Status.PENDENTE);
    }

    public List<Requisicao> buscarAprovadas() {
        return requisicaoRepository.findByStatus(Status.APROVADO);
    }

    public List<Requisicao> buscarRejeitadas() {
        return requisicaoRepository.findByStatus(Status.NEGADO);
    }

    public List<Requisicao> buscarHistorico() {
        return requisicaoRepository.findByStatusNot(Status.PENDENTE);
    }

    public List<Requisicao> buscarHistoricoPorFuncionario(Funcionario funcionario) {
        return requisicaoRepository.findHistoricoByFuncionarioWithProdutos(funcionario);
    }

    public List<Requisicao> buscarUltimas() {
        return requisicaoRepository.findTop5ByOrderByDataRequisicaoDesc();
    }

    public Requisicao atualizarPorId(int id,
                                     Requisicao dadosAtualizados) {

        Requisicao requisicao = buscarPorId(id);

        validarDataRequisicao(dadosAtualizados.getDataRequisicao());

        requisicao.setDataRequisicao(dadosAtualizados.getDataRequisicao());
        requisicao.setMotivo(dadosAtualizados.getMotivo());
        requisicao.setStatus(dadosAtualizados.getStatus());

        return requisicaoRepository.save(requisicao);
    }
    public void atualizarStatus(int id, Status status) {

        Requisicao requisicao = buscarPorId(id);

        requisicao.setStatus(status);
        if (status == Status.APROVADO && (requisicao.getCodigoRetirada() == null || requisicao.getCodigoRetirada().isBlank())) {
            requisicao.setCodigoRetirada(gerarCodigoUnico());
            requisicao.setCodigoUtilizado(false);
            requisicao.setDataRetirada(null);
        }

        requisicaoRepository.save(requisicao);
    }

    public Requisicao buscarParaRetiradaPorCodigo(String codigo) {
        if (codigo == null || codigo.isBlank()) {
            throw new ErroDePreenchimentoInvalidoException("Informe o código de retirada.");
        }

        Requisicao requisicao = requisicaoRepository.findByCodigoRetiradaWithDetails(codigo.trim())
                .orElseThrow(() -> new ObjetoNaoEncontrado("Código de retirada não encontrado."));

        if (requisicao.getStatus() != Status.APROVADO) {
            throw new ErroDePreenchimentoInvalidoException("Esta requisição não está aprovada para retirada.");
        }

        if (requisicao.isCodigoUtilizado()) {
            throw new ErroDePreenchimentoInvalidoException("Este código de retirada já foi utilizado.");
        }

        return requisicao;
    }

    public void marcarCodigoUtilizado(Requisicao requisicao) {
        if (requisicao.isCodigoUtilizado()) {
            throw new ErroDePreenchimentoInvalidoException("Este código de retirada já foi utilizado.");
        }
        requisicao.setCodigoUtilizado(true);
        requisicao.setDataRetirada(LocalDateTime.now());
        requisicaoRepository.save(requisicao);
    }

    private String gerarCodigoUnico() {
        for (int tentativa = 0; tentativa < 20; tentativa++) {
            StringBuilder sb = new StringBuilder("RET-");
            for (int i = 0; i < 6; i++) {
                sb.append(CODIGO_ALFABETO.charAt(RANDOM.nextInt(CODIGO_ALFABETO.length())));
            }
            String candidato = sb.toString();
            if (!requisicaoRepository.existsByCodigoRetirada(candidato)) {
                return candidato;
            }
        }
        throw new IllegalStateException("Não foi possível gerar um código de retirada único.");
    }

    public Requisicao deletarRequisicaoPorId(int id) {
        Requisicao requisicao = buscarPorId(id); // já lança exceção se não existir
        requisicaoRepository.deleteById(id);
        return requisicao;
    }

    public Requisicao deletarRequisicaoPorData(LocalDate dataRequisicao) {
        Requisicao requisicao = buscarPorDataRequisicao(dataRequisicao); // já lança exceção se não existir
        requisicaoRepository.delete(requisicao);
        return requisicao;
    }

}