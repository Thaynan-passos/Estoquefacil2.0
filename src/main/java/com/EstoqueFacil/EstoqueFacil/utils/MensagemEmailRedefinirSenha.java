package com.EstoqueFacil.EstoqueFacil.utils;

import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Properties;

@Service
public class MensagemEmailRedefinirSenha {

    private static final Logger LOGGER = LoggerFactory.getLogger(MensagemEmailRedefinirSenha.class);
    private static final String SMTP_TIMEOUT_MS = "10000";

    @Value("${mail.smtp.host}")
    private String host;

    @Value("${mail.smtp.port}")
    private String port;

    @Value("${mail.smtp.username}")
    private String remetente;

    @Value("${mail.smtp.password}")
    private String senha;

    private Session criarSessaoSmtp() {
        Properties props = new Properties();
        props.put("mail.smtp.host", host);
        props.put("mail.smtp.port", port);
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.connectiontimeout", SMTP_TIMEOUT_MS);
        props.put("mail.smtp.timeout", SMTP_TIMEOUT_MS);
        props.put("mail.smtp.writetimeout", SMTP_TIMEOUT_MS);

        return Session.getInstance(props, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(remetente, senha);
            }
        });
    }

    private boolean isSmtpConfigurado() {
        return host != null && !host.isBlank()
                && port != null && !port.isBlank()
                && remetente != null && !remetente.isBlank()
                && senha != null && !senha.isBlank();
    }

    /**
     * Envia o código de verificação temporário para redefinição de senha.
     */
    public void enviarCodigoRedefinicaoSenha(String emailUsuario,
                                             String nomeUsuario,
                                             String token,
                                             int expiracaoMinutos) {
        if (!isSmtpConfigurado()) {
            throw new IllegalStateException("Serviço de e-mail não configurado no servidor. Contate o administrador.");
        }

        try {
            Message message = new MimeMessage(criarSessaoSmtp());
            message.setFrom(new InternetAddress(remetente));
            message.setRecipient(Message.RecipientType.TO, new InternetAddress(emailUsuario));
            message.setSubject("Código de verificação para redefinição de senha - Estoque Fácil");

            String corpoEmail = "Olá, " + nomeUsuario + ",\n\n"
                    + "Recebemos uma solicitação para redefinir a sua senha no Estoque Fácil.\n\n"
                    + "Use o código de verificação abaixo na tela de recuperação de senha:\n"
                    + token + "\n\n"
                    + "Este código expira em " + expiracaoMinutos + " minutos e pode ser utilizado apenas uma vez.\n"
                    + "Se você não solicitou a alteração, ignore este e-mail.";
            message.setText(corpoEmail);

            Transport.send(message);
            LOGGER.info("Código de redefinição de senha enviado com sucesso.");
        } catch (MessagingException e) {
            LOGGER.error("Falha ao enviar código de redefinição de senha via SMTP.", e);
            throw new IllegalStateException("Não foi possível enviar o e-mail de recuperação de senha. Tente novamente mais tarde.");
        }
    }

    /**
     * Envia confirmação após a redefinição de senha concluída.
     */
    public void enviarConfirmacaoRedefinirSenha(String emailUsuario, String nomeUsuario) {
        if (!isSmtpConfigurado()) {
            LOGGER.warn("SMTP não configurado; e-mail de confirmação de redefinição de senha não enviado.");
            return;
        }

        try {
            Message message = new MimeMessage(criarSessaoSmtp());
            message.setFrom(new InternetAddress(remetente));
            message.setRecipient(Message.RecipientType.TO, new InternetAddress(emailUsuario));
            message.setSubject("Confirmação de atualização de senha realizada!");

            String corpoEmail = nomeUsuario + ",\n\n"
                    + "Este é um e-mail automático para confirmar que a sua senha foi atualizada.";
            message.setText(corpoEmail);

            Transport.send(message);
            LOGGER.info("Confirmação de atualização de senha enviada com sucesso.");
        } catch (MessagingException e) {
            LOGGER.warn("Falha ao enviar confirmação de redefinição de senha: {}", e.getMessage());
        }
    }
}


