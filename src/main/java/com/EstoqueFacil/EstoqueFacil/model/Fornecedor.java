package com.EstoqueFacil.EstoqueFacil.model;


import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.validator.constraints.br.CNPJ;
import jakarta.validation.Valid;

import java.util.List;

@Getter
@Setter
@Entity
@Table(name="fornecedor")
public class Fornecedor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int idFornecedor;

    @Column(name="cnpj",unique=true, length = 14, nullable = false)
    @NotBlank(message = "É necessário digitar o seu CNPJ.")
    @CNPJ(message = "CNPJ inválido.")
    private  String cnpj;

    @Column(name="razao_social", length=45, nullable = false)
    @NotBlank(message = "Digite a sua razão social.")
    @Size(min = 3, max = 100)
    @Pattern(
            regexp = "[\\p{L}0-9 .,&/-]+",
            message = "O nome contém caracteres inválidos"
    )
    private String razaoSocial;

    @Column(name="email", unique = true,length = 45, nullable = false)
    @NotBlank(message = "O email deve ser preenchido.")
    @Email(regexp = "^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$",
            message = "Por favor, insira um e-mail válido")
    private String email;


    @ManyToMany(cascade = CascadeType.ALL)
    @JoinTable(
            name = "fornecedor_telefone",
            joinColumns = @JoinColumn(name = "fk_id_fornecedor"),
            inverseJoinColumns = @JoinColumn(name = "fk_id_telefone")
    )
    @NotNull(message = "Não pode ficar nulo.")
    @Valid
    private List<Telefone> telefone;

    @ManyToOne(cascade = CascadeType.ALL)
    @JoinColumn(name = "fk_endereco_fornecedor")
    @NotNull(message = "Não pode ficar nulo.")
    @Valid
    private Endereco endereco;


    public void setCnpj(String cnpj){

        this.cnpj =cnpj.trim().replaceAll("\\D", "");
    }

}
