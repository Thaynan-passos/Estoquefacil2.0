package com.EstoqueFacil.EstoqueFacil.service;

import com.EstoqueFacil.EstoqueFacil.exception.ObjetoNaoEncontrado;
import com.EstoqueFacil.EstoqueFacil.repository.ProdutoRepository;
import com.EstoqueFacil.EstoqueFacil.exception.CampoPreenchimento;
import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import com.EstoqueFacil.EstoqueFacil.model.Produto;
import jakarta.transaction.Transactional;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;

@Service
public class ProdutoService {

    public static final long LIMITE_ESTOQUE_BAIXO = 10L;

    private final ProdutoRepository produtoRepository;
    public ProdutoService(ProdutoRepository produtoRepository) {
        this.produtoRepository = produtoRepository;
    }

    public void validarDataCadastro(LocalDate dataCadastro){

        if(dataCadastro == null || !dataCadastro.isEqual(LocalDate.now())){
            throw new ErroDePreenchimentoInvalidoException("A data do cadastrante deve ser referente ao dia atual (quando foi cadastrado)");
        }
    }

    public Produto cadastrarProduto(Produto produto){

        validarProduto(produto);
        return produtoRepository.save(produto);
    }

    public List<Produto> buscarTodosProdutos(){
        return  produtoRepository.findAll();
    }

    public Produto buscarProdutosPorNome(String nome){
        return produtoRepository.findByNome(nome).orElseThrow(()-> new NoSuchElementException("Nenhum produto não foi encontrado"));
    }

    public Produto buscarProdutosPorCodigoProduto(String codigoProduto){
        return produtoRepository.findByCodigoBarras(codigoProduto).orElseThrow(()-> new NoSuchElementException("Produto não foi encontrado"));
    }

    public Produto atualizarProdutosPorNome(String nome, Produto dadosAtualizados){

        Produto produtoAtualizado =  buscarProdutosPorNome(nome);

        if(!produtoAtualizado.getCodigoBarras().equals(dadosAtualizados.getCodigoBarras()) && produtoRepository.existsByCodigoProduto(dadosAtualizados.getCodigoBarras())){
            throw new CampoPreenchimento("Esse código de barras já existe");
        }

        produtoAtualizado.setGarantia(dadosAtualizados.getGarantia());
        produtoAtualizado.setValorUnitario(dadosAtualizados.getValorUnitario());
        produtoAtualizado.setClassificacao(dadosAtualizados.getClassificacao());
        produtoAtualizado.setCodigoProduto(dadosAtualizados.getCodigoBarras());

        return produtoRepository.save(produtoAtualizado);
    }

    @Transactional
    public Produto deletarProdutoPorNome(String nome){
        if (!produtoRepository.existsByNome(nome)) {
            throw new ObjetoNaoEncontrado("Nenhum produto encontrado");
        }
        return produtoRepository.deleteByNome(nome);
    }

    public long contarProdutosComEstoqueBaixo(){
        return produtoRepository.countProdutosComEstoqueBaixo(LIMITE_ESTOQUE_BAIXO);
    }

    public void validarProduto(Produto produto){
        if(produto == null){
            throw new ErroDePreenchimentoInvalidoException("Produto inválido.");
        }

        validarDataCadastro(produto.getDataCadastro());

        if(produto.getNome() == null || produto.getNome().isBlank()){
            throw new ErroDePreenchimentoInvalidoException("O nome do produto é obrigatório.");
        }

        String nomeNormalizado = produto.getNome().trim();
        produto.setNome(nomeNormalizado);
        if(produtoRepository.existsByNome(nomeNormalizado)){
            throw new ErroDePreenchimentoInvalidoException("Já existe um produto cadastrado com este nome.");
        }

        if(produto.getCodigoBarras() == null || produto.getCodigoBarras().isBlank()){
            throw new ErroDePreenchimentoInvalidoException("O código de barras é obrigatório.");
        }

        String codigoNormalizado = produto.getCodigoBarras().trim();
        produto.setCodigoBarras(codigoNormalizado);
        if(produtoRepository.existsByCodigoProduto(codigoNormalizado)){
            throw new ErroDePreenchimentoInvalidoException("Produto existente");
        }
    }
}
