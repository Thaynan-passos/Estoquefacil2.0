package com.EstoqueFacil.EstoqueFacil.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.validator.constraints.br.CPF;
import jakarta.validation.Valid;

import java.util.List;

@Entity
@Getter
@Setter
@Table(name = "funcionario")
public class Funcionario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int idFuncionario;

    @Column(name = "cpf", length = 11, nullable = false, unique = true)
    @NotBlank(message = "É necessário digitar o seu cpf.")
    @CPF(message = "O formato do cpf está equivocado")
    private String cpf;

    @Column(name = "nome", length = 45, nullable = false)
    @NotBlank(message = "É necessário pôr o seu nome.")
    private String nome;

    @Column(name = "email", unique = true, length = 45, nullable = false)
    @NotBlank(message = "O email deve ser preenchido.")
    @Email(regexp = "^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$", message = "Por favor, insira um e-mail válido")
    private String email;

    @Column(name = "senha_hash", nullable = false)
    @NotBlank(message = "A senha não pode ser vazia.")
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String senhaHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "cargo", nullable = false)
    @NotNull(message = "É necessário indicar o cargo.")
    private Cargo cargo;

    @ManyToMany(cascade = CascadeType.ALL)
    @JoinTable(name = "funcionario_telefone", joinColumns = @JoinColumn(name = "fk_id_funcionario"), inverseJoinColumns = @JoinColumn(name = "fk_id_telefone"))
    @NotNull(message = "Não pode ficar nulo.")
    @Valid
    private List<Telefone> telefone;

    @ManyToOne(cascade = CascadeType.ALL)
    @JoinColumn(name = "fk_id_endereco")
    @NotNull(message = "Não pode ficar nulo.")
    @Valid
    private Endereco endereco;

    @Column(name = "ativo", nullable = false)
    private boolean ativo = true;

    public void setCpf(String cpf) {
        this.cpf = cpf.trim().replaceAll("\\D", "");
    }

}
