package com.EstoqueFacil.EstoqueFacil.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import com.EstoqueFacil.EstoqueFacil.exception.ObjetoNaoEncontrado;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.EstoqueFacil.EstoqueFacil.model.Funcionario;
import com.EstoqueFacil.EstoqueFacil.model.PasswordResetToken;
import com.EstoqueFacil.EstoqueFacil.repository.FuncionarioRepository;
import com.EstoqueFacil.EstoqueFacil.repository.PasswordResetTokenRepository;

import com.EstoqueFacil.EstoqueFacil.exception.CampoPreenchimento;
import com.EstoqueFacil.EstoqueFacil.exception.ErroDePreenchimentoInvalidoException;
import jakarta.transaction.Transactional;

@Service
public class FuncionarioService {

    private static final int RESET_TOKEN_BYTE_LENGTH = 32;
    private static final int RESET_TOKEN_EXPIRATION_MINUTES = 15;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final FuncionarioRepository funcionarioRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    public record SolicitacaoRedefinicaoSenha(String email, String nome, String token, int expiracaoMinutos) {
    }

    public FuncionarioService(FuncionarioRepository funcionarioRepository,
                              PasswordResetTokenRepository passwordResetTokenRepository) {
        this.funcionarioRepository = funcionarioRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
    }

    public void nomeValidar(String nome) {

        if (!nome.matches("[\\p{L} ]+")) {

            throw new CampoPreenchimento("Atenção: Preencha o campo corretamente, sem números ou símbolos");
        }
    }

    public void senhaValidar(String senha) {

        senha = senha.trim();

        if (senha.length() < 8 || senha.length() > 14) {

            throw new ErroDePreenchimentoInvalidoException("Atenção: Senha incompleta, ela deve ter no mínimo 8 dígitos e no máximo 14 dígitos");

        }

        String senhaForte= "^(?=.*?[A-Z])(?=.*?[a-z])(?=.*?[0-9])(?=.*?[#?!@$%^&*-]).{8,14}$";

        if (!senha.matches(senhaForte)) {
            throw new ErroDePreenchimentoInvalidoException(
                    "A senha deve conter pelo menos uma letra maiúscula, uma minúscula, um número e um caractere especial."
            );
        }
    }


    public Funcionario cadastrarFuncionario(Funcionario funcionario, String senhaPura) {

        validarFuncionario(funcionario, senhaPura);

        String cpfApenasNumeros = funcionario.getCpf().replaceAll("\\D", "");
        funcionario.setCpf(cpfApenasNumeros);

        String senhaCriptografada = passwordEncoder.encode(senhaPura);
        funcionario.setSenhaHash(senhaCriptografada);

        funcionario.setAtivo(true);
        return funcionarioRepository.save(funcionario);
    }

    public Funcionario buscarPorCpf(String cpf) {

        return funcionarioRepository.findByCpf(cpf).orElseThrow(() -> new ObjetoNaoEncontrado("Nenhum funcionário encontrado"));
    }

    public Funcionario buscarPorId(Integer id) {
        return funcionarioRepository.findById(id)
                .orElseThrow(() -> new ObjetoNaoEncontrado("Funcionário não encontrado."));
    }

    public List<Funcionario> buscarTodosFuncionarios() {

        return this.funcionarioRepository.findAll();
    }

    public Funcionario atualizarFuncionarioPorCpf(String cpf, Funcionario dadosAtualizados) {

        Funcionario funcionarioAtualizado = buscarPorCpf(cpf);

        if(!funcionarioAtualizado.getEmail().equals(dadosAtualizados.getEmail())
        && funcionarioRepository.existsByEmail(dadosAtualizados.getEmail())) {
            throw new ErroDePreenchimentoInvalidoException("Email já está em uso");
        }

        funcionarioAtualizado.setNome(dadosAtualizados.getNome());
        funcionarioAtualizado.setEmail(dadosAtualizados.getEmail());
        if (dadosAtualizados.getSenhaHash() != null && !dadosAtualizados.getSenhaHash().isBlank()) {
            senhaValidar(dadosAtualizados.getSenhaHash());
            funcionarioAtualizado.setSenhaHash(passwordEncoder.encode(dadosAtualizados.getSenhaHash()));
        }

        return funcionarioRepository.save(funcionarioAtualizado);
    }

    /**
     * Gera um token aleatório de uso único para redefinição de senha, armazenando apenas seu hash SHA-256.
     */
    @Transactional
    public Optional<SolicitacaoRedefinicaoSenha> solicitarRedefinicaoSenha(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }

        Optional<Funcionario> funcionarioOpt = funcionarioRepository.findByEmail(email.trim());
        if (funcionarioOpt.isEmpty() || !funcionarioOpt.get().isAtivo()) {
            return Optional.empty();
        }

        Funcionario funcionario = funcionarioOpt.get();
        passwordResetTokenRepository.deleteByFuncionario(funcionario);
        passwordResetTokenRepository.flush();

        byte[] tokenBytes = new byte[RESET_TOKEN_BYTE_LENGTH];
        SECURE_RANDOM.nextBytes(tokenBytes);
        String tokenPuro = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);

        PasswordResetToken resetToken = new PasswordResetToken(
                gerarHashSha256(tokenPuro),
                funcionario,
                LocalDateTime.now().plusMinutes(RESET_TOKEN_EXPIRATION_MINUTES)
        );
        passwordResetTokenRepository.save(resetToken);

        return Optional.of(new SolicitacaoRedefinicaoSenha(
                funcionario.getEmail(),
                funcionario.getNome(),
                tokenPuro,
                RESET_TOKEN_EXPIRATION_MINUTES
        ));
    }

    /**
     * Valida o token de verificação e conclui a troca de senha, invalidando o token após o uso.
     */
    @Transactional
    public Funcionario confirmarRedefinicaoSenha(String token, String novaSenha, String confirmarSenha) {
        if (token == null || token.isBlank()) {
            throw new ErroDePreenchimentoInvalidoException("Código de verificação inválido ou expirado.");
        }

        if (novaSenha == null || !novaSenha.equals(confirmarSenha)) {
            throw new ErroDePreenchimentoInvalidoException("As senhas não conferem.");
        }

        senhaValidar(novaSenha);

        String tokenHash = gerarHashSha256(token.trim());
        PasswordResetToken resetToken = passwordResetTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new ErroDePreenchimentoInvalidoException("Código de verificação inválido ou expirado."));

        if (resetToken.isUsed() || resetToken.isExpired()) {
            throw new ErroDePreenchimentoInvalidoException("Código de verificação inválido ou expirado.");
        }

        Funcionario funcionario = resetToken.getFuncionario();
        if (!funcionario.isAtivo()) {
            throw new ErroDePreenchimentoInvalidoException("Funcionário desativado. Contate o administrador.");
        }

        funcionario.setSenhaHash(passwordEncoder.encode(novaSenha));
        funcionarioRepository.save(funcionario);

        resetToken.setUsed(true);
        passwordResetTokenRepository.save(resetToken);

        return funcionario;
    }

    private String gerarHashSha256(String valor) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(valor.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Algoritmo SHA-256 indisponível.", e);
        }
    }

    @Transactional
    public Funcionario deletarPorCpf(String cpf) {

        if (!funcionarioRepository.existsByCpf(cpf)) {
           throw new ObjetoNaoEncontrado("Nenhum funcionário encontrado");
        }
        return funcionarioRepository.deleteByCpf(cpf);

    }

    public void validarFuncionario(Funcionario funcionario, String senhaPura) {

        nomeValidar(funcionario.getNome());
        senhaValidar(senhaPura);


        if(funcionarioRepository.existsByCpf(funcionario.getCpf())){
            throw new CampoPreenchimento("CPF já cadastrado");
        }

        if(funcionarioRepository.existsByEmail(funcionario.getEmail())){
            throw new CampoPreenchimento("Este Email já está cadastrado");
        }
    }
}
