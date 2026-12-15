package com.EstoqueFacil.EstoqueFacil.service;

import com.EstoqueFacil.EstoqueFacil.model.Endereco;
import com.EstoqueFacil.EstoqueFacil.model.Setor;
import com.EstoqueFacil.EstoqueFacil.model.TipoSetor;
import com.EstoqueFacil.EstoqueFacil.repository.SetorRepository;
import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetorServiceTest {

    private List<Setor> armazenados;
    private SetorService setorService;

    @BeforeEach
    void setUp() {
        armazenados = new ArrayList<>();
        AtomicInteger sequencia = new AtomicInteger(1);

        SetorRepository fakeRepository = (SetorRepository) Proxy.newProxyInstance(
                SetorRepository.class.getClassLoader(),
                new Class<?>[]{SetorRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        Setor setor = (Setor) args[0];
                        if (setor.getIdSetor() == null) {
                            setor.setIdSetor(sequencia.getAndIncrement());
                        }
                        armazenados.removeIf(s -> s.getIdSetor().equals(setor.getIdSetor()));
                        armazenados.add(setor);
                        yield setor;
                    }
                    case "existsByTipoSetor" -> {
                        TipoSetor tipo = (TipoSetor) args[0];
                        yield armazenados.stream().anyMatch(s -> s.getTipoSetor() == tipo);
                    }
                    case "findAll" -> new ArrayList<>(armazenados);
                    case "findById" -> {
                        Integer id = ((Number) args[0]).intValue();
                        yield armazenados.stream()
                                .filter(s -> s.getIdSetor().equals(id))
                                .findFirst();
                    }
                    case "existsById" -> {
                        Integer id = ((Number) args[0]).intValue();
                        yield armazenados.stream().anyMatch(s -> s.getIdSetor().equals(id));
                    }
                    case "deleteById" -> {
                        Integer id = ((Number) args[0]).intValue();
                        Optional<Setor> removido = armazenados.stream()
                                .filter(s -> s.getIdSetor().equals(id))
                                .findFirst();
                        armazenados.removeIf(s -> s.getIdSetor().equals(id));
                        yield method.getReturnType().equals(void.class) ? null : removido.orElse(null);
                    }
                    default -> throw new UnsupportedOperationException("Método não simulado: " + method.getName());
                }
        );

        setorService = new SetorService(fakeRepository);
    }

    @Test
    void deveCriarTresSetoresPadraoComEnderecosIndependentesQuandoNenhumExistir() {
        Endereco base = new Endereco();
        base.setRua("Av. Central");
        base.setNumeroCasa("100");
        base.setBairro("Centro");
        base.setCidade("Recife");
        base.setEstado("PE");
        base.setCep("50000-000");

        List<Setor> criados = setorService.criarSetoresPadrao(base);

        assertEquals(3, criados.size());
        assertEquals(TipoSetor.SETOR_GERENCIA, criados.get(0).getTipoSetor());
        assertEquals(TipoSetor.SETOR_ALMOXARIFE, criados.get(1).getTipoSetor());
        assertEquals(TipoSetor.SETOR_FINANCEIRO, criados.get(2).getTipoSetor());

        // Cada setor precisa de sua própria instância de Endereco por causa da constraint UNIQUE
        assertNotSame(criados.get(0).getEndereco(), criados.get(1).getEndereco());
        assertNotSame(criados.get(1).getEndereco(), criados.get(2).getEndereco());
        assertEquals("Av. Central", criados.get(0).getEndereco().getRua());
        assertEquals("50000000", criados.get(0).getEndereco().getCep());
        assertFalse(setorService.faltamSetoresPadrao());
    }

    @Test
    void deveCriarApenasSetoresPadraoFaltantesDeFormaIdempotente() {
        Setor gerencia = new Setor();
        gerencia.setNomeSetor("Gerência Custom");
        gerencia.setCapacidade(15);
        gerencia.setTipoSetor(TipoSetor.SETOR_GERENCIA);
        gerencia.setEndereco(new Endereco());
        setorService.cadastrarSetor(gerencia);

        Setor financeiro = new Setor();
        financeiro.setNomeSetor("Financeiro Custom");
        financeiro.setCapacidade(30);
        financeiro.setTipoSetor(TipoSetor.SETOR_FINANCEIRO);
        financeiro.setEndereco(new Endereco());
        setorService.cadastrarSetor(financeiro);

        assertTrue(setorService.faltamSetoresPadrao());

        List<Setor> criados = setorService.criarSetoresPadrao(null);

        assertEquals(1, criados.size());
        assertEquals(TipoSetor.SETOR_ALMOXARIFE, criados.get(0).getTipoSetor());
        assertEquals("Almoxarifado", criados.get(0).getNomeSetor());
        assertFalse(setorService.faltamSetoresPadrao());

        // Segunda chamada deve ser 100% idempotente
        assertEquals(0, setorService.criarSetoresPadrao(null).size());
    }

    @Test
    void deveValidarCamposObrigatoriosAoCadastrarSetor() {
        Setor invalido = new Setor();
        invalido.setNomeSetor("   ");
        invalido.setCapacidade(10);
        invalido.setTipoSetor(TipoSetor.SETOR_GERENCIA);
        invalido.setEndereco(new Endereco());

        assertThrows(ErroDePreenchimentoInvalidoException.class, () -> setorService.cadastrarSetor(invalido));

        invalido.setNomeSetor("Gerência");
        invalido.setCapacidade(-1);
        assertThrows(ErroDePreenchimentoInvalidoException.class, () -> setorService.cadastrarSetor(invalido));
    }

    @Test
    void deveLancarExcecaoAoDeletarSetorInexistente() {
        assertThrows(NoSuchElementException.class, () -> setorService.deletarSetorPorId(99));
    }
}
