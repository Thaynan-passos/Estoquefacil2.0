package com.EstoqueFacil.EstoqueFacil.controller;

import com.EstoqueFacil.EstoqueFacil.model.Funcionario;
import com.EstoqueFacil.EstoqueFacil.service.FuncionarioService;
import com.EstoqueFacil.EstoqueFacil.service.FuncionarioService.SolicitacaoRedefinicaoSenha;
import com.EstoqueFacil.EstoqueFacil.utils.MensagemEmailRedefinirSenha;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Optional;

@Controller
public class RecuperarSenhaController {

    @Autowired
    private FuncionarioService funcionarioService;

    @Autowired
    private MensagemEmailRedefinirSenha mensagemEmailRedefinirSenha;

    @GetMapping("/recuperar-senha")
    public String telaRecuperarSenha(@RequestParam(required = false) String token, Model model) {
        if (token != null && !token.isBlank()) {
            model.addAttribute("token", token.trim());
            model.addAttribute("etapaConfirmacao", true);
        }
        return "recuperar-senha";
    }

    @PostMapping("/recuperar-senha/solicitar")
    public String solicitarCodigo(@RequestParam String email, Model model) {
        try {
            Optional<SolicitacaoRedefinicaoSenha> solicitacaoOpt =
                    funcionarioService.solicitarRedefinicaoSenha(email);

            if (solicitacaoOpt.isPresent()) {
                SolicitacaoRedefinicaoSenha solicitacao = solicitacaoOpt.get();
                mensagemEmailRedefinirSenha.enviarCodigoRedefinicaoSenha(
                        solicitacao.email(),
                        solicitacao.nome(),
                        solicitacao.token(),
                        solicitacao.expiracaoMinutos()
                );
            }

            model.addAttribute(
                    "sucesso",
                    "Se o e-mail estiver cadastrado, enviamos um código de verificação válido por 15 minutos."
            );
            model.addAttribute("etapaConfirmacao", true);
            return "recuperar-senha";
        } catch (Exception e) {
            model.addAttribute("erro", e.getMessage());
            return "recuperar-senha";
        }
    }

    @PostMapping({"/recuperar-senha/confirmar", "/recuperar-senha"})
    public String redefinirSenha(
            @RequestParam(required = false) String token,
            @RequestParam String novaSenha,
            @RequestParam String confirmarSenha,
            Model model) {

        try {
            Funcionario funcionario = funcionarioService.confirmarRedefinicaoSenha(
                    token,
                    novaSenha,
                    confirmarSenha
            );

            mensagemEmailRedefinirSenha.enviarConfirmacaoRedefinirSenha(
                    funcionario.getEmail(),
                    funcionario.getNome()
            );

            model.addAttribute(
                    "sucesso",
                    "Senha redefinida com sucesso! Você já pode fazer login."
            );
            return "recuperar-senha";
        } catch (Exception e) {
            model.addAttribute("erro", e.getMessage());
            model.addAttribute("token", token);
            model.addAttribute("etapaConfirmacao", true);
            return "recuperar-senha";
        }
    }
}