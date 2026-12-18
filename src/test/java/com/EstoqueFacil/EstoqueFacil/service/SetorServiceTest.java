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
                    case "existsByNomeSetorIgnoreCase" -> {
                        String nome = args[0] == null ? "" : (String) args[0];
                        yield armazenados.stream().anyMatch(s -> s.getNomeSetor() != null && s.getNomeSetor().equalsIgnoreCase(nome));
                    }
                    case "findByNomeSetorIgnoreCase" -> {
                        String nome = args[0] == null ? "" : (String) args[0];
                        yield armazenados.stream()
                                .filter(s -> s.getNomeSetor() != null && s.getNomeSetor().equalsIgnoreCase(nome))
                                .findFirst();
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

    @Test
    void deveBloquearCadastroDeSetorDuplicadoIgnorandoMaiusculasEspacosEAcentos() {
        Setor base = new Setor();
        base.setNomeSetor("Almoxarifado   Central");
        base.setCapacidade(100);
        base.setTipoSetor(TipoSetor.SETOR_ALMOXARIFE);
        base.setEndereco(new Endereco());
        Setor salvo = setorService.cadastrarSetor(base);
        assertEquals("Almoxarifado Central", salvo.getNomeSetor());

        Setor gerencia = new Setor();
        gerencia.setNomeSetor("Gerência");
        gerencia.setCapacidade(20);
        gerencia.setTipoSetor(TipoSetor.SETOR_GERENCIA);
        gerencia.setEndereco(new Endereco());
        setorService.cadastrarSetor(gerencia);

        for (String duplicado : List.of("almoxarifado central", "  ALMOXARIFADO CENTRAL  ", "Almoxarifado   Central", "gerencia", "GERÊNCIA")) {
            Setor tentativa = new Setor();
            tentativa.setNomeSetor(duplicado);
            tentativa.setCapacidade(10);
            tentativa.setTipoSetor(TipoSetor.SETOR_GERAL);
            tentativa.setEndereco(new Endereco());
            assertThrows(ErroDePreenchimentoInvalidoException.class, () -> setorService.cadastrarSetor(tentativa),
                    "Deveria bloquear nome equivalente: " + duplicado);
        }
    }

    @Test
    void deveBloquearAtualizacaoParaNomeDeOutroSetorMasPermitirMesmoSetor() {
        Setor s1 = new Setor();
        s1.setNomeSetor("Financeiro");
        s1.setCapacidade(10);
        s1.setTipoSetor(TipoSetor.SETOR_FINANCEIRO);
        s1.setEndereco(new Endereco());
        s1 = setorService.cadastrarSetor(s1);

        Setor s2 = new Setor();
        s2.setNomeSetor("Operacional");
        s2.setCapacidade(25);
        s2.setTipoSetor(TipoSetor.SETOR_OPERACIONAL);
        s2.setEndereco(new Endereco());
        s2 = setorService.cadastrarSetor(s2);

        Setor alteracaoDuplicada = new Setor();
        alteracaoDuplicada.setNomeSetor("  financeiro ");
        alteracaoDuplicada.setCapacidade(30);
        final int idS2 = s2.getIdSetor();
        assertThrows(ErroDePreenchimentoInvalidoException.class,
                () -> setorService.atualizarSetorPorId(idS2, alteracaoDuplicada));

        Setor alteracaoPropria = new Setor();
        alteracaoPropria.setNomeSetor("FINANCEIRO");
        alteracaoPropria.setCapacidade(40);
        Setor atualizado = setorService.atualizarSetorPorId(s1.getIdSetor(), alteracaoPropria);
        assertEquals("FINANCEIRO", atualizado.getNomeSetor());
        assertEquals(40, atualizado.getCapacidade());
    }

    @Test
    void criarSetoresPadraoNaoDeveDuplicarNomeExistenteDeOutroTipo() {
        Setor existente = new Setor();
        existente.setNomeSetor("Gerência");
        existente.setCapacidade(15);
        existente.setTipoSetor(TipoSetor.SETOR_GERAL);
        existente.setEndereco(new Endereco());
        setorService.cadastrarSetor(existente);

        List<Setor> criados = setorService.criarSetoresPadrao(null);
        assertEquals(2, criados.size());
        assertTrue(criados.stream().noneMatch(s -> "Gerência".equalsIgnoreCase(s.getNomeSetor())));
    }
}
