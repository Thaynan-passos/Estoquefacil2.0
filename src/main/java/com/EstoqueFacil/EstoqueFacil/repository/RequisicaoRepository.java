package com.EstoqueFacil.EstoqueFacil.repository;

import com.EstoqueFacil.EstoqueFacil.model.Funcionario;
import com.EstoqueFacil.EstoqueFacil.model.Requisicao;
import com.EstoqueFacil.EstoqueFacil.model.Status;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface RequisicaoRepository extends JpaRepository<Requisicao, Integer> {

  Optional<Requisicao> findByDataRequisicao(LocalDate dataRequisicao);
  boolean existsByCodigoRetirada(String codigoRetirada);
  long countByStatus(Status status);

  @Query("SELECT DISTINCT r FROM Requisicao r " +
          "LEFT JOIN FETCH r.produtos rp " +
          "LEFT JOIN FETCH rp.produto " +
          "LEFT JOIN FETCH r.funcionario " +
          "LEFT JOIN FETCH r.setor " +
          "WHERE UPPER(r.codigoRetirada) = UPPER(:codigo)")
  Optional<Requisicao> findByCodigoRetiradaWithDetails(@Param("codigo") String codigo);
  List<Requisicao> findTop5ByOrderByDataRequisicaoDesc();
  List<Requisicao> findTop5ByOrderByDataRequisicaoDescIdRequisicaoDesc();
  List<Requisicao> findByStatus(Status status);
  List<Requisicao> findByStatusNot(Status status);


  @Query("SELECT DISTINCT r FROM Requisicao r " +
          "LEFT JOIN FETCH r.produtos rp " +
          "LEFT JOIN FETCH rp.produto " +
          "WHERE r.funcionario = :funcionario " +
          "ORDER BY r.dataRequisicao DESC")
  List<Requisicao> findByFuncionarioWithProdutos(@Param("funcionario") Funcionario funcionario);

  @Query("SELECT DISTINCT r FROM Requisicao r " +
          "LEFT JOIN FETCH r.produtos rp " +
          "LEFT JOIN FETCH rp.produto " +
          "WHERE r.funcionario = :funcionario " +
          "AND r.status <> 'PENDENTE' " +
          "ORDER BY r.dataRequisicao DESC")
  List<Requisicao> findHistoricoByFuncionarioWithProdutos(@Param("funcionario") Funcionario funcionario);

}