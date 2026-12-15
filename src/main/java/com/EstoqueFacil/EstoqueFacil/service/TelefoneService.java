package com.EstoqueFacil.EstoqueFacil.service;

import com.EstoqueFacil.EstoqueFacil.exception.ObjetoNaoEncontrado;
import com.EstoqueFacil.EstoqueFacil.repository.TelefoneRepository;
import com.EstoqueFacil.EstoqueFacil.model.Telefone;
import com.EstoqueFacil.EstoqueFacil.exception.CampoPreenchimento;
import com.EstoqueFacil.EstoqueFacil.exception.TelefoneInvalidoException;
import org.springframework.stereotype.Service;

import java.util.List;


@Service
public class TelefoneService {

    private final TelefoneRepository telefoneRepository;

    public TelefoneService(TelefoneRepository telefoneRepository) {
        this.telefoneRepository = telefoneRepository;
    }

    public static void numeroTelefoneValidar(String numerotelefone) {

        String numeroLimpo = numerotelefone.replaceAll("[^0-9]", "");

        if (!numeroLimpo.matches("^\\d{10,11}$")) {
            throw new TelefoneInvalidoException("Atenção: O telefone deve contar 10 ou 11 dígitos (DDD + número)!");
        }

        int ddd = Integer.parseInt(numeroLimpo.substring(0, 2));
        if (ddd < 11 || ddd > 99) {
            throw new TelefoneInvalidoException("Atenção: DDD inválido. Deve estar entre 11 e 99.");
        }
    }

    public Telefone cadastrarTelefone(Telefone telefoneModel){

        validarTelefone(telefoneModel);

        return telefoneRepository.save(telefoneModel);
    }

    public Telefone buscarTelefonePorId(int id) {

        return telefoneRepository.findById(id).orElseThrow(() -> new ObjetoNaoEncontrado("Nenhum telefone foi encontrado"));
    }

    public List<Telefone> buscarTodosTelefones() {

        return this.telefoneRepository.findAll();
    }

    public Telefone atualizarTelefonePorId(int id, Telefone dadosAtualizado) {

        Telefone telefoneNovo = buscarTelefonePorId(id);

        if(!telefoneNovo.getTelefone().equals(dadosAtualizado.getTelefone()) && telefoneRepository.existsByTelefone(dadosAtualizado.getTelefone())) {
            throw new CampoPreenchimento("Já existe telefone!");
        }

        telefoneNovo.setTelefone(dadosAtualizado.getTelefone());
        telefoneNovo.setTipoTelefone(dadosAtualizado.getTipoTelefone());

        return telefoneRepository.save(telefoneNovo);
    }

    public Telefone deletarTelefonePorId(int id) {

        if(!telefoneRepository.existsById(id)){
            throw new ObjetoNaoEncontrado("Não foi encontrado nenhum telefone");
        }

        return telefoneRepository.deleteById(id);
    }

    public void validarTelefone(Telefone telefone) {

        numeroTelefoneValidar(telefone.getTelefone());
    }

}


