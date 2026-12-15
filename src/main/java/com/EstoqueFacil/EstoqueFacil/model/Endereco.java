package com.EstoqueFacil.EstoqueFacil.model;

import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "endereco")
public class Endereco {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int idEndereco;

    @Column(name="bairro",length = 45, nullable = false)
    @NotBlank  (message="É necessário indicar o bairro.")
    private String bairro;

    @Column(name="cep", length = 8, nullable = false)
    @NotBlank  (message="O cep deve ser preenchido.")
    private String cep;

    @Column(name="estado", length = 2, nullable = false)
    @NotBlank  (message="É necessário indicar o estado.")
    private String estado;

    @Column(name="cidade", length = 45, nullable = false)
    @NotBlank (message="É necessário indicar a cidade.")
    private String cidade;

    @Column(name="numero", length = 20, nullable =true)
    private String numeroCasa;

    @Column(name="rua",length = 45,nullable = false)
    @NotBlank (message="É necessário indicar a rua.")
    private String rua;


    public void setBairro(String bairro) {

        this.bairro = bairro.trim();
    }

    public void setCep(String cep) {
        String limpo = cep == null ? "" : cep.replaceAll("\\D", "");
        if (limpo.length() != 8) {
            throw new ErroDePreenchimentoInvalidoException("O CEP deve conter exatamente 8 dígitos numéricos (ex.: 50000-000).");
        }
        this.cep = limpo;
    }

    public void setEstado(String estado) {

        this.estado = estado.trim();
    }

    public void setCidade(String cidade) {

        this.cidade = cidade.trim();
    }

    public void setRua(String rua) {
        this.rua = rua.trim();
    }

}
