package com.EstoqueFacil.EstoqueFacil.model;


import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Entity
@Table(name = "requisicao")
public class Requisicao {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer idRequisicao;

    @Column(name = "data_requisicao", nullable = false)
    @NotNull(message = "Não pode ficar nulo.")
    private LocalDate dataRequisicao;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    @NotNull(message = "Não pode ficar nulo.")
    private Status status;

    @Column(name = "motivo", nullable = false, length = 500)
    @NotBlank(message = "É necessário ter o motivo")
    private String motivo;

    @ManyToOne
    @JoinColumn(name = "fk_id_setor", nullable = false)
    @NotNull
    private Setor setor;

    @ManyToOne
    @JoinColumn(name = "fk_id_funcionario", nullable = false)
    @NotNull
    private Funcionario funcionario;

    @OneToMany(
            mappedBy = "requisicao",
            cascade = CascadeType.ALL,
            orphanRemoval = true
    )

    private List<RequisicaoProduto> produtos = new ArrayList<>();

    @Column(name = "codigo_retirada", unique = true, length = 16)
    private String codigoRetirada;

    @Column(name = "codigo_utilizado", nullable = false, columnDefinition = "boolean not null default false")
    private boolean codigoUtilizado = false;

    @Column(name = "data_retirada")
    private LocalDateTime dataRetirada;

}
