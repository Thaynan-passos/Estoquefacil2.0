package com.EstoqueFacil.EstoqueFacil.repository;

import java.util.Optional;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.EstoqueFacil.EstoqueFacil.model.Lote;

@Repository
public interface LoteRepository extends JpaRepository<Lote, Integer> {

    Optional<Lote> findByNumeroLote(long numeroLote);
    boolean existsByNumeroLote(long numeroLote);
    void deleteByNumeroLote(long numeroLote);

    @Query("SELECT new com.EstoqueFacil.EstoqueFacil.repository.ProdutoEstoqueResumo(" +
            "p, COALESCE(SUM(l.quantidade), 0)) " +
            "FROM Produto p LEFT JOIN Lote l ON l.produto = p GROUP BY p")
    List<ProdutoEstoqueResumo> resumirEstoquePorProduto();

}

