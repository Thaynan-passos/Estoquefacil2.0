package com.EstoqueFacil.EstoqueFacil.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import jakarta.validation.constraints.PositiveOrZero;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;


import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
@Entity
@Table(name="relatorio")
public class Relatorio {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int idRelatorio;

    @Column(name="data_emissao", nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    private LocalDate dataEmissao;

    @Column(name="descricao", nullable = false, length = 500)
    @NotBlank (message = "É necessário escrever qual vai ser o tipo do relatório.")
    private String descricao;

    @Column(name="valor_total_entradas", nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    @PositiveOrZero
    private BigDecimal valorTotalEntrada;

    @Column(name="valor_total_saidas", nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    @PositiveOrZero
    private BigDecimal valorTotalSaida;

    @Column(name = "data_inicio", nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    @DateTimeFormat(pattern = "dd/MM/yyyy")
    private LocalDate dataInicio;

    @Column(name = "data_fim", nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    @DateTimeFormat(pattern = "dd/MM/yyyy")
    private LocalDate dataFim;


    @ManyToOne
    @JoinColumn(name = "fk_id_funcionario", nullable = false)
    @NotNull(message = "O funcionário emissor é obrigatório.")
    private Funcionario funcionario;


}
