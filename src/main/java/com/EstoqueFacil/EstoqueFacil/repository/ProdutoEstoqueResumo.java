package com.EstoqueFacil.EstoqueFacil.repository;

import com.EstoqueFacil.EstoqueFacil.model.Produto;

public record ProdutoEstoqueResumo(Produto produto, Long quantidadeTotal) {
}
