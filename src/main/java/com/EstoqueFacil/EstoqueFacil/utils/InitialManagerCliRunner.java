package com.EstoqueFacil.EstoqueFacil.utils;

import com.EstoqueFacil.EstoqueFacil.model.Cargo;
import com.EstoqueFacil.EstoqueFacil.model.Endereco;
import com.EstoqueFacil.EstoqueFacil.model.Funcionario;
import com.EstoqueFacil.EstoqueFacil.model.Telefone;
import com.EstoqueFacil.EstoqueFacil.service.FuncionarioService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Runner CLI acionado exclusivamente via propriedade {@code app.cli.create-manager=true}
 * (utilizado pelo script {@code criar-gerente.ps1}) para criar um gerente inicial sem
 * depender de credenciais fixas no arquivo {@code .env}.
 */
@Component
@ConditionalOnProperty(name = "app.cli.create-manager", havingValue = "true")
public class InitialManagerCliRunner implements ApplicationRunner {

    private static final String DEFAULT_PHONE_TYPE = "CELULAR";

    private final FuncionarioService funcionarioService;
    private final Validator validator;
    private final Environment environment;

    public record InitialManagerData(
            String nome,
            String cpf,
            String email,
            String senha,
            String telefone,
            String tipoTelefone,
            String cep,
            String rua,
            String numero,
            String bairro,
            String cidade,
            String estado,
            boolean permitirMultiplosGerentes
    ) {
    }

    public InitialManagerCliRunner(FuncionarioService funcionarioService,
                                   Validator validator,
                                   Environment environment) {
        this.funcionarioService = funcionarioService;
        this.validator = validator;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        InitialManagerData data = new InitialManagerData(
                readRequired("MANAGER_NAME", "Nome do gerente"),
                readRequired("MANAGER_CPF", "CPF do gerente"),
                readRequired("MANAGER_EMAIL", "E-mail do gerente"),
                readRequired("MANAGER_PASSWORD", "Senha do gerente"),
                readRequired("MANAGER_PHONE", "Telefone do gerente"),
                readOptional("MANAGER_PHONE_TYPE", DEFAULT_PHONE_TYPE),
                readRequired("MANAGER_CEP", "CEP do endereço"),
                readRequired("MANAGER_STREET", "Rua do endereço"),
                readOptional("MANAGER_NUMBER", ""),
                readRequired("MANAGER_NEIGHBORHOOD", "Bairro do endereço"),
                readRequired("MANAGER_CITY", "Cidade do endereço"),
                readRequired("MANAGER_STATE", "Estado (UF) do endereço"),
                Boolean.parseBoolean(readOptional("MANAGER_ALLOW_MULTIPLE", "false"))
        );

        Funcionario gerenteCriado = createInitialManager(data);
        System.out.println("Gerente inicial criado com sucesso! ID: "
                + gerenteCriado.getIdFuncionario()
                + " | Nome: " + gerenteCriado.getNome()
                + " | CPF: " + gerenteCriado.getCpf());
    }

    /**
     * Valida e persiste o gerente inicial utilizando as regras oficiais de negócio e BCrypt.
     */
    public Funcionario createInitialManager(InitialManagerData data) {
        boolean existeGerente = funcionarioService.buscarTodosFuncionarios()
                .stream()
                .anyMatch(f -> f.getCargo() == Cargo.GERENTE);

        if (existeGerente && !data.permitirMultiplosGerentes()) {
            throw new IllegalStateException(
                    "Já existe pelo menos um gerente cadastrado no sistema. "
                            + "Use a opção -PermitirOutroGerente caso deseje criar um novo gerente."
            );
        }

        Funcionario gerente = new Funcionario();
        gerente.setNome(data.nome().trim());
        gerente.setCpf(data.cpf());
        gerente.setEmail(data.email().trim());
        gerente.setCargo(Cargo.GERENTE);
        // Placeholder apenas para validação Bean Validation antes do hash definitivo no service
        gerente.setSenhaHash(data.senha());

        Endereco endereco = new Endereco();
        endereco.setCep(data.cep());
        endereco.setRua(data.rua());
        endereco.setNumeroCasa(data.numero() != null ? data.numero().trim() : "");
        endereco.setBairro(data.bairro());
        endereco.setCidade(data.cidade());
        endereco.setEstado(data.estado().trim().toUpperCase());
        gerente.setEndereco(endereco);

        Telefone telefone = new Telefone();
        telefone.setTelefone(data.telefone());
        String tipoTel = (data.tipoTelefone() == null || data.tipoTelefone().isBlank())
                ? DEFAULT_PHONE_TYPE
                : data.tipoTelefone().trim();
        telefone.setTipoTelefone(tipoTel);

        List<Telefone> telefones = new ArrayList<>();
        telefones.add(telefone);
        gerente.setTelefone(telefones);

        Set<ConstraintViolation<Funcionario>> violations = validator.validate(gerente);
        if (!violations.isEmpty()) {
            String detalhes = violations.stream()
                    .map(ConstraintViolation::getMessage)
                    .distinct()
                    .collect(Collectors.joining(" | "));
            throw new IllegalArgumentException("Dados inválidos para o gerente inicial: " + detalhes);
        }

        return funcionarioService.cadastrarFuncionario(gerente, data.senha());
    }

    private String readRequired(String key, String label) {
        String value = environment.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Campo obrigatório não informado: " + label + " (" + key + ").");
        }
        return value;
    }

    private String readOptional(String key, String defaultValue) {
        String value = environment.getProperty(key);
        return (value == null || value.isBlank()) ? defaultValue : value;
    }
}
