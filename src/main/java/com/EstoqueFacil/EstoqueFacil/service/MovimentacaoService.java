package com.EstoqueFacil.EstoqueFacil.service;

import com.EstoqueFacil.EstoqueFacil.exception.ObjetoNaoEncontrado;
import com.EstoqueFacil.EstoqueFacil.model.Funcionario;
import com.EstoqueFacil.EstoqueFacil.model.Lote;
import com.EstoqueFacil.EstoqueFacil.model.TipoMovimentacao;
import com.EstoqueFacil.EstoqueFacil.repository.LoteRepository;
import com.EstoqueFacil.EstoqueFacil.repository.MovimentacaoRepository;
import com.EstoqueFacil.EstoqueFacil.utils.AuthUtil;
import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import com.EstoqueFacil.EstoqueFacil.model.Movimentacao;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

@Service
public class MovimentacaoService {

    private final MovimentacaoRepository movimentacaoRepository;
    private final FuncionarioService funcionarioService;
    private final AuthUtil authUtil;
    private final LoteRepository loteRepository;

    public MovimentacaoService(MovimentacaoRepository movimentacaoRepository,
                                LoteRepository loteRepository,
                                FuncionarioService funcionarioService,
                                AuthUtil authUtil) {
        this.movimentacaoRepository = movimentacaoRepository;
        this.loteRepository = loteRepository;
        this.funcionarioService = funcionarioService;
        this.authUtil = authUtil;
    }


    public void registrarSaida(Integer loteId,
                               Integer quantidade,
                                Integer funcionarioId,
                                Integer setorId,
                               String observacoes) {

        Lote lote = loteRepository.findById(loteId)
                .orElseThrow(() -> new ObjetoNaoEncontrado("Lote não encontrado"));

        if (quantidade <= 0) {
            throw new  ErroDePreenchimentoInvalidoException("Quantidade inválida");
        }

        if (lote.getQuantidade() < quantidade) {
            throw new  ErroDePreenchimentoInvalidoException("Estoque insuficiente no lote");
        }

        lote.setQuantidade(
                lote.getQuantidade() - quantidade
        );

        loteRepository.save(lote);
        
        // Registrar movimentação de saída
        Movimentacao mov = new Movimentacao();
        mov.setDataMovimentacao(LocalDate.now());
        mov.setDescricao(observacoes == null || observacoes.isEmpty() ? "Saída de material" : observacoes);
        mov.setStatus(com.EstoqueFacil.EstoqueFacil.model.Status.APROVADO);
        mov.setTipo(TipoMovimentacao.SAIDA);
        mov.setProduto(lote.getProduto());
        mov.setQuantidade(quantidade);
        mov.setFuncionarioExecutor(getFuncionarioLogado());
        mov.setFuncionarioAprovador(getFuncionarioLogado());
        movimentacaoRepository.save(mov);
    }

    private Funcionario getFuncionarioLogado() {
        String cpf = authUtil.getCpfLogado();
        if (cpf == null || cpf.isBlank()) {
            throw new IllegalStateException("Nenhum usuário autenticado para registrar movimentação");
        }
        return funcionarioService.buscarPorCpf(cpf);
    }


    public void validarDataMovimentacao(LocalDate dataMovimentacao) {
        if (dataMovimentacao.isAfter(LocalDate.now())) {
            throw new ErroDePreenchimentoInvalidoException("A data de movimentação não pode ser uma data futura.");
        }
    }

    public Movimentacao cadastrarMovimentacao(Movimentacao movimentacaoModel) {
        validarMovimentacao(movimentacaoModel);
        return movimentacaoRepository.save(movimentacaoModel);
    }

    public void registrarEntrada(Integer loteId, Integer quantidade, Movimentacao movimentacao) {

        if (movimentacao == null) {
            throw new IllegalArgumentException("Movimentação inválida");
        }

        Lote lote = loteRepository.findById(loteId)
            .orElseThrow(() -> new ObjetoNaoEncontrado("Lote não encontrado"));

        if (quantidade == null || quantidade <= 0) {
            throw new IllegalArgumentException("Quantidade inválida");
        }

        validarMovimentacao(movimentacao);

        lote.setQuantidade(lote.getQuantidade() + quantidade);
        loteRepository.save(lote);

        movimentacao.setStatus(com.EstoqueFacil.EstoqueFacil.model.Status.APROVADO);
        movimentacao.setTipo(TipoMovimentacao.ENTRADA);
        movimentacao.setDescricao(movimentacao.getDescricao() == null || movimentacao.getDescricao().isBlank() ? "Entrada de material" : movimentacao.getDescricao());
        movimentacao.setProduto(lote.getProduto());
        movimentacao.setQuantidade(quantidade);
        movimentacao.setFuncionarioExecutor(getFuncionarioLogado());
        movimentacao.setFuncionarioAprovador(getFuncionarioLogado());
        movimentacaoRepository.save(movimentacao);
    }


    public Movimentacao buscarPorId(Integer id){
        return movimentacaoRepository.findById(id).orElseThrow(() -> new ObjetoNaoEncontrado("Nenhum movimento foi encontrado"));
    }

    public Movimentacao buscarPorDataMovimentacao(LocalDate dataMovimentacao){
        validarDataMovimentacao(dataMovimentacao);
        return  movimentacaoRepository.findByDataMovimentacao(dataMovimentacao).orElseThrow(() -> new ObjetoNaoEncontrado("Nenhuma movimentação foi encontrada."));
    }

    public List<Movimentacao> buscarTodasMovimentacoes() {
        return movimentacaoRepository.findAll();
    }

    
    public Movimentacao atualizarPorId(int id, Movimentacao dadosAtualizados) {

      Movimentacao movimentacaoNova = buscarPorId(id);

      movimentacaoNova.setDataMovimentacao(dadosAtualizados.getDataMovimentacao());
      movimentacaoNova.setDescricao(dadosAtualizados.getDescricao());
      movimentacaoNova.setStatus(dadosAtualizados.getStatus());

      return movimentacaoRepository.save(movimentacaoNova);
    }

    public Movimentacao atualizarPorData(LocalDate dataMovimentacao, Movimentacao dadosAtualizados) {

        Movimentacao movimentacaoNova = buscarPorDataMovimentacao(dataMovimentacao);

        movimentacaoNova.setDataMovimentacao(dataMovimentacao);
        movimentacaoNova.setDescricao(dadosAtualizados.getDescricao());
        movimentacaoNova.setStatus(dadosAtualizados.getStatus());

        return movimentacaoRepository.save(movimentacaoNova);


    }

    public Movimentacao deletarMovimentacaoPorId(int id){
        if(!movimentacaoRepository.existsById(id)) {
            throw new ObjetoNaoEncontrado("Não existe nenhuma movimentação com o id " + id);
        }
       return movimentacaoRepository.deleteById(id);
    }

    public void validarMovimentacao(Movimentacao movimentacao) {

        validarDataMovimentacao(movimentacao.getDataMovimentacao());
    }

}
