package com.EstoqueFacil.EstoqueFacil.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
@Entity
@Table(name="movimentacao")
public class Movimentacao {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int idMovimentacao;

    @Enumerated(EnumType.STRING)
    @Column(name="status", nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    private Status status;

    @Column(name="data_movimentacao", nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    private LocalDate dataMovimentacao;

    @Column(name="descricao", length = 45,nullable = false)
    @NotBlank(message="É necessário ter a descrição")
    private String  descricao;

    @ManyToOne
    @JoinColumn(name = "fk_id_produto", nullable = false)
    private Produto produto;

    @ManyToOne
    @JoinColumn(name = "fk_id_funcionario_executor", nullable = false)
    private Funcionario funcionarioExecutor;

    @ManyToOne
    @JoinColumn(name = "fk_id_funcionario_aprovador", nullable = false)
    private Funcionario funcionarioAprovador;

    @Column(name = "quantidade", nullable = false)
    private int quantidade;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo")
    private TipoMovimentacao tipo;
}
