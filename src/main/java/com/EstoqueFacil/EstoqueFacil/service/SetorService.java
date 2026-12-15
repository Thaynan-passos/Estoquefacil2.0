package com.EstoqueFacil.EstoqueFacil.service;

import com.EstoqueFacil.EstoqueFacil.exception.ObjetoNaoEncontrado;
import com.EstoqueFacil.EstoqueFacil.model.Endereco;
import com.EstoqueFacil.EstoqueFacil.model.Setor;
import com.EstoqueFacil.EstoqueFacil.model.TipoSetor;
import com.EstoqueFacil.EstoqueFacil.repository.SetorRepository;
import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;


@Service
public class SetorService {

    public static final String DEFAULT_GERENCIA_NAME = "Gerência";
    public static final int DEFAULT_GERENCIA_CAPACITY = 20;

    public static final String DEFAULT_ALMOXARIFADO_NAME = "Almoxarifado";
    public static final int DEFAULT_ALMOXARIFADO_CAPACITY = 1000;

    public static final String DEFAULT_FINANCEIRO_NAME = "Financeiro";
    public static final int DEFAULT_FINANCEIRO_CAPACITY = 50;

    private static final String DEFAULT_ADDRESS_STREET = "Sede Principal";
    private static final String DEFAULT_ADDRESS_NUMBER = "S/N";
    private static final String DEFAULT_ADDRESS_NEIGHBORHOOD = "Centro";
    private static final String DEFAULT_ADDRESS_CITY = "Recife";
    private static final String DEFAULT_ADDRESS_STATE = "PE";
    private static final String DEFAULT_ADDRESS_CEP = "50000000";

    private final SetorRepository setorRepository;

    public SetorService(SetorRepository setorRepository) {
        this.setorRepository = setorRepository;
    }

    public Setor cadastrarSetor(Setor setor) {
        if (setor == null) {
            throw new ErroDePreenchimentoInvalidoException("Os dados do setor são obrigatórios.");
        }
        if (setor.getNomeSetor() == null || setor.getNomeSetor().isBlank()) {
            throw new ErroDePreenchimentoInvalidoException("O nome do setor é obrigatório.");
        }
        if (setor.getCapacidade() < 0) {
            throw new ErroDePreenchimentoInvalidoException("A capacidade do setor não pode ser negativa.");
        }
        if (setor.getTipoSetor() == null) {
            throw new ErroDePreenchimentoInvalidoException("O tipo do setor é obrigatório.");
        }
        if (setor.getEndereco() == null) {
            throw new ErroDePreenchimentoInvalidoException("O endereço do setor é obrigatório.");
        }

        setor.setNomeSetor(setor.getNomeSetor().trim());
        return setorRepository.save(setor);
    }

    /**
     * Cria automaticamente os setores padrão (Gerência, Almoxarifado e Financeiro) que ainda não existam.
     * Operação idempotente: preserva setores já cadastrados e gera um endereço independente para cada setor criado.
     */
    public List<Setor> criarSetoresPadrao(Endereco enderecoBase) {
        List<Setor> criados = new ArrayList<>();

        criarPadraoSeAusente(TipoSetor.SETOR_GERENCIA, DEFAULT_GERENCIA_NAME, DEFAULT_GERENCIA_CAPACITY, enderecoBase, criados);
        criarPadraoSeAusente(TipoSetor.SETOR_ALMOXARIFE, DEFAULT_ALMOXARIFADO_NAME, DEFAULT_ALMOXARIFADO_CAPACITY, enderecoBase, criados);
        criarPadraoSeAusente(TipoSetor.SETOR_FINANCEIRO, DEFAULT_FINANCEIRO_NAME, DEFAULT_FINANCEIRO_CAPACITY, enderecoBase, criados);

        return criados;
    }

    /**
     * Indica se ainda falta criar algum dos tipos padrão de setor.
     */
    public boolean faltamSetoresPadrao() {
        return !setorRepository.existsByTipoSetor(TipoSetor.SETOR_GERENCIA)
                || !setorRepository.existsByTipoSetor(TipoSetor.SETOR_ALMOXARIFE)
                || !setorRepository.existsByTipoSetor(TipoSetor.SETOR_FINANCEIRO);
    }

    public Setor buscarPorId(int id) {
        return setorRepository.findById(id)
                .orElseThrow(() ->
                        new NoSuchElementException("Nenhum setor foi encontrado com ID: " + id)
                );
    }

    public List<Setor> buscarTodosSetores() {
        return setorRepository.findAll();
    }

    public Setor atualizarSetorPorId(int id, Setor dadosAtualizado) {
        Setor setor = buscarPorId(id);

        setor.setCapacidade(dadosAtualizado.getCapacidade());
        setor.setNomeSetor(dadosAtualizado.getNomeSetor());
        if (dadosAtualizado.getTipoSetor() != null) {
            setor.setTipoSetor(dadosAtualizado.getTipoSetor());
        }

        return setorRepository.save(setor);
    }

    public void deletarSetorPorId(int id) {
        if (!setorRepository.existsById(id)) {
            throw new NoSuchElementException("Não foi encontrado nenhum setor com ID: " + id);
        }

        setorRepository.deleteById(id);
    }

    private void criarPadraoSeAusente(TipoSetor tipo,
                                      String nome,
                                      int capacidade,
                                      Endereco enderecoBase,
                                      List<Setor> criados) {
        if (setorRepository.existsByTipoSetor(tipo)) {
            return;
        }

        Setor setor = new Setor();
        setor.setNomeSetor(nome);
        setor.setCapacidade(capacidade);
        setor.setTipoSetor(tipo);
        setor.setEndereco(clonarOuCriarEnderecoPadrao(enderecoBase));

        criados.add(setorRepository.save(setor));
    }

    private Endereco clonarOuCriarEnderecoPadrao(Endereco origem) {
        Endereco copia = new Endereco();
        if (origem != null) {
            copia.setRua(valorOuPadrao(origem.getRua(), DEFAULT_ADDRESS_STREET));
            copia.setNumeroCasa(valorOuPadrao(origem.getNumeroCasa(), DEFAULT_ADDRESS_NUMBER));
            copia.setBairro(valorOuPadrao(origem.getBairro(), DEFAULT_ADDRESS_NEIGHBORHOOD));
            copia.setCidade(valorOuPadrao(origem.getCidade(), DEFAULT_ADDRESS_CITY));
            copia.setEstado(valorOuPadrao(origem.getEstado(), DEFAULT_ADDRESS_STATE));
            copia.setCep(valorOuPadrao(origem.getCep(), DEFAULT_ADDRESS_CEP));
        } else {
            copia.setRua(DEFAULT_ADDRESS_STREET);
            copia.setNumeroCasa(DEFAULT_ADDRESS_NUMBER);
            copia.setBairro(DEFAULT_ADDRESS_NEIGHBORHOOD);
            copia.setCidade(DEFAULT_ADDRESS_CITY);
            copia.setEstado(DEFAULT_ADDRESS_STATE);
            copia.setCep(DEFAULT_ADDRESS_CEP);
        }
        return copia;
    }

    private String valorOuPadrao(String valor, String padrao) {
        return (valor == null || valor.isBlank()) ? padrao : valor;
    }
}
