package com.EstoqueFacil.EstoqueFacil.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Getter;
import lombok.Setter;


import java.time.LocalDate;

@Getter
@Setter
@Entity
@Table(name="lote")
public class    Lote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int idLote;

    @Column(name="numero_lote",unique = true, nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    @Positive(message = "O numero do lote deve ser maior que 0 ")
    private long numeroLote;

    public long getNumeroLote() {
        return numeroLote;
    }

    public void setNumeroLote(long numeroLote) {
        this.numeroLote = numeroLote;
    }

    @Column(name="data_fabricacao", nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    private LocalDate dataFabricacao;

    @Column(name="data_validade", nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    private LocalDate dataValidade;

    @Column(name="quantidade", nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    @PositiveOrZero(message = "A quantidade deve ser 0 ou positivo")
    private int quantidade;

    @Column(name="data_fornecimento", nullable = false)
    @NotNull (message = "Não pode ficar nulo.")
    private LocalDate dataFornecimento;

    @ManyToOne
    @JoinColumn(name = "fk_id_produto", nullable = false)
    @NotNull(message = "O produto do lote é obrigatório.")
    private Produto produto;

    @ManyToOne
    @JoinColumn(name = "fk_id_fornecedor", nullable = false)
    @NotNull(message = "O fornecedor do lote é obrigatório.")
    private Fornecedor fornecedor;

}