package com.EstoqueFacil.EstoqueFacil.service;

import com.EstoqueFacil.EstoqueFacil.model.*;
import com.EstoqueFacil.EstoqueFacil.repository.FuncionarioSetorRepository;
import com.EstoqueFacil.EstoqueFacil.repository.ProdutoRepository;
import com.EstoqueFacil.EstoqueFacil.repository.RequisicaoRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RequisicaoServiceTest {

    @Test
    void deveAssociarARequisicaoUmItemRecebidoSemRequisicaoPai() {
        RequisicaoRepository requisicaoRepository = mock(RequisicaoRepository.class);
        ProdutoRepository produtoRepository = mock(ProdutoRepository.class);
        FuncionarioSetorRepository funcionarioSetorRepository = mock(FuncionarioSetorRepository.class);

        Funcionario funcionario = new Funcionario();
        Setor setor = new Setor();
        FuncionarioSetor funcionarioSetor = new FuncionarioSetor();
        funcionarioSetor.setFuncionario(funcionario);
        funcionarioSetor.setSetor(setor);

        Produto produto = new Produto();
        produto.setIdProduto(10);

        Requisicao requisicao = new Requisicao();
        requisicao.setDataRequisicao(LocalDate.now());
        requisicao.setMotivo("Reposição");
        requisicao.setSetor(setor);

        RequisicaoProduto item = new RequisicaoProduto();
        item.setProduto(produto);
        item.setQuantidadeSolicitada(3);
        requisicao.setProdutos(List.of(item));

        when(funcionarioSetorRepository.findByFuncionario(funcionario))
                .thenReturn(Optional.of(funcionarioSetor));
        when(produtoRepository.findById(10)).thenReturn(Optional.of(produto));
        when(requisicaoRepository.save(any(Requisicao.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        RequisicaoService service = new RequisicaoService(
                requisicaoRepository, produtoRepository, funcionarioSetorRepository);

        Requisicao salva = service.cadastrarRequisicao(requisicao, funcionario);

        assertSame(requisicao, salva);
        assertSame(requisicao, item.getRequisicao());
    }
}
