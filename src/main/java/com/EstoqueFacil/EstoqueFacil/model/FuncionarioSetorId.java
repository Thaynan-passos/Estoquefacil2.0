package com.EstoqueFacil.EstoqueFacil.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;

@Embeddable
@Getter
@Setter
public class FuncionarioSetorId implements Serializable {

    @Column(name = "fk_id_funcionario")
    private Integer idFuncionario;

    @Column(name = "fk_id_setor")
    private Integer idSetor;

    @Column(name = "data_inicio")
    private LocalDate dataInicio;

    public FuncionarioSetorId() {}

    public FuncionarioSetorId(Integer idFuncionario,
                              Integer idSetor,
                              LocalDate dataInicio) {
        this.idFuncionario = idFuncionario;
        this.idSetor = idSetor;
        this.dataInicio = dataInicio;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof FuncionarioSetorId)) return false;
        FuncionarioSetorId that = (FuncionarioSetorId) o;
        return Objects.equals(idFuncionario, that.idFuncionario) &&
                Objects.equals(idSetor, that.idSetor);
    }

    @Override
    public int hashCode() {
        return Objects.hash(dataInicio, idFuncionario, idSetor);
    }
}