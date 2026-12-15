package com.EstoqueFacil.EstoqueFacil.service;

import java.time.LocalDate;
import java.util.List;

import java.util.Optional;

import com.EstoqueFacil.EstoqueFacil.exception.ObjetoNaoEncontrado;
import org.springframework.stereotype.Service;

import com.EstoqueFacil.EstoqueFacil.model.Lote;
import com.EstoqueFacil.EstoqueFacil.repository.LoteRepository;

import com.EstoqueFacil.EstoqueFacil.exception.CampoPreenchimento;
import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import jakarta.transaction.Transactional;

@Service
public class LoteService {

    private final LoteRepository loteRepository;
    public LoteService(LoteRepository loteRepository) {
       this.loteRepository = loteRepository;
    }

    public void validarDataValida(LocalDate data){
          if (data.isBefore(LocalDate.now())) {

            throw new ErroDePreenchimentoInvalidoException("Error: Não tem como o produto já estar vencido!");
        }
    }

    public void validarDataFabricacao(LocalDate dataFabricacao) {

        if (dataFabricacao.isAfter(LocalDate.now())) {
            throw new ErroDePreenchimentoInvalidoException("A data de fabricação não pode ser uma data futura.");
        }
    }

    public void validarDataFornecimento(LocalDate dataFornecimento, LocalDate dataFabricacao) {

        if (dataFornecimento.isBefore(dataFabricacao)) {
            throw new ErroDePreenchimentoInvalidoException("A data de fornecimento não pode ser anterior à data de fabricação.");
        }
    }

    public Lote cadastrarLote(Lote loteModel) {

        if (loteModel == null) {
            throw new ErroDePreenchimentoInvalidoException("Lote inválido.");
        }

        validarLote(loteModel);
        return loteRepository.save(loteModel);
    }

    public Optional<Lote> buscarPorId(Integer id){
        if (!loteRepository.existsById(id)) {
            throw new ObjetoNaoEncontrado("Não foi possível encontrar nenhum lote");
        }
        return loteRepository.findById(id);
    }
    public List<Lote> buscarTodosLotes() {
        return loteRepository.findAll();
    }

    public Lote buscarPorNumeroLote(long numeroLote) {
        if (numeroLote <= 0) {
            throw new ObjetoNaoEncontrado("Não foi possível encontrar nenhum lote");
        }
        return loteRepository.findByNumeroLote(numeroLote).orElseThrow(() -> new ObjetoNaoEncontrado("Não foi possível encontrar nenhum lote"));
    }

    public Lote atualizarLotePorNumero(long numero, Lote dadosAtualizados) {

        Lote loteNovo = buscarPorNumeroLote(numero);

        loteNovo.setDataFornecimento(dadosAtualizados.getDataFornecimento());
        loteNovo.setQuantidade(dadosAtualizados.getQuantidade());

        return  loteRepository.save(loteNovo);
    }

    @Transactional
    public Lote deletarLotePorNumero(long numeroLote){
        if(!loteRepository.existsByNumeroLote(numeroLote)) {
            throw new ObjetoNaoEncontrado("Não existe nenhum Lote com esse numero");
        }

        Lote lote = loteRepository.findByNumeroLote(numeroLote).orElseThrow(() -> new ObjetoNaoEncontrado("Não existe nenhum Lote com esse numero"));

        loteRepository.deleteByNumeroLote(numeroLote);

        return lote;
    }

    public void validarLote(Lote lote) {

        validarDataValida(lote.getDataValidade());
        validarDataFabricacao(lote.getDataFabricacao());
        validarDataFornecimento(lote.getDataFornecimento(), lote.getDataFabricacao());

        if (loteRepository.existsByNumeroLote(lote.getNumeroLote())){
            throw new CampoPreenchimento("Esse número já existe");
        }
    }

}
