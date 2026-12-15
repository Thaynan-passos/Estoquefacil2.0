package com.EstoqueFacil.EstoqueFacil.exception;


import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.NoSuchElementException;

@RestControllerAdvice
public class ValidarRequisicao {

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<String> handleHttpMessageNotReadableException(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest().body(ex.getMessage());
    }

    @ExceptionHandler(ObjetoNaoEncontrado.class)
    public static ResponseEntity<String> handleObjetoNaoEncontrado(ObjetoNaoEncontrado ex) {
        return ResponseEntity.badRequest().body(ex.getMessage());
    }

    @ExceptionHandler(CampoPreenchimento.class)
    public static ResponseEntity<String> handleException(CampoPreenchimento ex) {
        return ResponseEntity.badRequest().body(ex.getMessage());
    }

}
