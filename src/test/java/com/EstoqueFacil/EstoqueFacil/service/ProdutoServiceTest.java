package com.EstoqueFacil.EstoqueFacil.service;

import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import com.EstoqueFacil.EstoqueFacil.model.ClassificacaoProduto;
import com.EstoqueFacil.EstoqueFacil.model.Produto;
import com.EstoqueFacil.EstoqueFacil.repository.ProdutoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProdutoServiceTest {

    private List<Produto> armazenados;
    private ProdutoService produtoService;

    @BeforeEach
    void setUp() {
        armazenados = new ArrayList<>();
        ProdutoRepository fakeRepo = (ProdutoRepository) Proxy.newProxyInstance(
                ProdutoRepository.class.getClassLoader(),
                new Class<?>[]{ProdutoRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        Produto p = (Produto) args[0];
                        armazenados.add(p);
                        yield p;
                    }
                    case "existsByNome" -> {
                        String nome = (String) args[0];
                        yield armazenados.stream().anyMatch(p -> p.getNome().equals(nome));
                    }
                    case "existsByCodigoProduto" -> {
                        String codigo = (String) args[0];
                        yield armazenados.stream().anyMatch(p -> p.getCodigoBarras().equals(codigo));
                    }
                    case "countProdutosComEstoqueBaixo" -> 3L;
                    default -> throw new UnsupportedOperationException("Método não simulado: " + method.getName());
                }
        );

        produtoService = new ProdutoService(fakeRepo);
    }

    @Test
    void deveRejeitarProdutoComNomeDuplicado() {
        Produto primeiro = criarProduto("Papel A4", "789000000001");
        produtoService.cadastrarProduto(primeiro);

        Produto duplicado = criarProduto("Papel A4", "789000000002");

        ErroDePreenchimentoInvalidoException ex = assertThrows(
                ErroDePreenchimentoInvalidoException.class,
                () -> produtoService.validarProduto(duplicado)
        );
        assertEquals("Já existe um produto cadastrado com este nome.", ex.getMessage());
    }

    @Test
    void deveRejeitarProdutoComCodigoDeBarrasDuplicado() {
        Produto primeiro = criarProduto("Caneta Azul", "789000000003");
        produtoService.cadastrarProduto(primeiro);

        Produto duplicado = criarProduto("Caneta Preta", "789000000003");

        assertThrows(
                ErroDePreenchimentoInvalidoException.class,
                () -> produtoService.validarProduto(duplicado)
        );
    }

    @Test
    void deveContarProdutosComEstoqueBaixo() {
        assertEquals(3L, produtoService.contarProdutosComEstoqueBaixo());
    }

    private Produto criarProduto(String nome, String codigoBarras) {
        Produto p = new Produto();
        p.setNome(nome);
        p.setCodigoBarras(codigoBarras);
        p.setDataCadastro(LocalDate.now());
        p.setGarantia(0);
        p.setValorUnitario(new BigDecimal("19.90"));
        p.setClassificacao(ClassificacaoProduto.CONSUMO);
        return p;
    }
}
