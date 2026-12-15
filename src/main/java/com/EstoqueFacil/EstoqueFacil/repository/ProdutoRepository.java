package com.EstoqueFacil.EstoqueFacil.repository;


import com.EstoqueFacil.EstoqueFacil.model.Produto;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;


import java.util.List;

import java.util.Optional;

@Repository
public interface ProdutoRepository extends JpaRepository<Produto,Integer> {


    boolean existsByNome(String nome);
    boolean existsByCodigoProduto(String codigoProduto);
    Optional<Produto> findByNome(String nome);
    List<Produto> findAll();
    Produto deleteByNome(String nome);
    @Query("SELECT p FROM Produto p WHERE p.codigoProduto = :codigoBarras")
    Optional<Produto> findByCodigoBarras(@Param("codigoBarras") String codigoBarras);
    Produto deleteByCodigoProduto(String codigoProduto);

    @Query("SELECT COUNT(p) FROM Produto p WHERE (SELECT COALESCE(SUM(l.quantidade), 0L) FROM Lote l WHERE l.produto = p) <= :limite")
    long countProdutosComEstoqueBaixo(@Param("limite") long limite);
}

