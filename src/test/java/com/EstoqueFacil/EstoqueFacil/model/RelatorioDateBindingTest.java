package com.EstoqueFacil.EstoqueFacil.model;

import org.junit.jupiter.api.Test;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.validation.DataBinder;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class RelatorioDateBindingTest {

    @Test
    void deveInterpretarDatasDoFormularioNoFormatoBrasileiro() {
        Relatorio relatorio = new Relatorio();
        DataBinder binder = new DataBinder(relatorio);
        binder.setConversionService(new DefaultFormattingConversionService());

        binder.bind(new MutablePropertyValues()
            .add("dataInicio", "12/09/2026")
            .add("dataFim", "10/12/2026"));

        assertFalse(binder.getBindingResult().hasErrors());
        assertEquals(LocalDate.of(2026, 9, 12), relatorio.getDataInicio());
        assertEquals(LocalDate.of(2026, 12, 10), relatorio.getDataFim());
        assertFalse(relatorio.getDataFim().isBefore(relatorio.getDataInicio()));
    }
}