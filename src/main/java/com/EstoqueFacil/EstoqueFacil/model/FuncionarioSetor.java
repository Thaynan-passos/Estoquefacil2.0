package com.EstoqueFacil.EstoqueFacil.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;


@Entity
@Getter
@Setter
@Table(name = "funcionario_setor")
public class FuncionarioSetor {

    @EmbeddedId
    private FuncionarioSetorId id = new FuncionarioSetorId();

    @ManyToOne
    @MapsId("idFuncionario")
    @JoinColumn(name = "fk_id_funcionario")
    @NotNull
    private Funcionario funcionario;

    @ManyToOne
    @MapsId("idSetor")
    @JoinColumn(name = "fk_id_setor")
    @NotNull
    private Setor setor;

}