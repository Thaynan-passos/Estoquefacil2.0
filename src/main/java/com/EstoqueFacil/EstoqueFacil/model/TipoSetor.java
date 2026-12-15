package com.EstoqueFacil.EstoqueFacil.model;

public enum TipoSetor {

    SETOR_GERAL("Geral / Padrão"),
    SETOR_OPERACIONAL("Operacional"),
    SETOR_ADMINISTRATIVO("Administrativo"),
    SETOR_FINANCEIRO("Financeiro"),
    SETOR_GERENCIA("Gerência"),
    SETOR_ALMOXARIFE("Almoxarifado");

    private final String descricao;

    TipoSetor(String descricao) {
        this.descricao = descricao;
    }

    public String getDescricao() {
        return descricao;
    }
}
