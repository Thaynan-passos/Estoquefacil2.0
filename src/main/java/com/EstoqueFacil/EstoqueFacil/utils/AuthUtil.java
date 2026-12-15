package com.EstoqueFacil.EstoqueFacil.utils;


import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class AuthUtil {


    private Authentication getAuth() {
        return SecurityContextHolder.getContext().getAuthentication();
    }


    public boolean isLogado() {
        Authentication auth = getAuth();
        return auth != null &&
                auth.isAuthenticated() &&
                !auth.getPrincipal().equals("anonymousUser");
    }


    public boolean hasRole(String role) {
        Authentication auth = getAuth();

        if (auth == null) return false;

        return auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(role));
    }

    /**
     * CPF do funcionário logado (é o username usado no login).
     * Retorna null se não houver ninguém autenticado.
     */
    public String getCpfLogado() {
        Authentication auth = getAuth();
        return (auth != null && isLogado()) ? auth.getName() : null;
    }

    /**
     * Retorna o redirect para o dashboard correspondente ao cargo real do usuário autenticado.
     */
    public String getDashboardRedirect() {
        if (!isLogado()) {
            return "redirect:/login";
        }
        if (hasRole("ROLE_GERENTE")) {
            return "redirect:/dashboard-gerente";
        }
        if (hasRole("ROLE_ALMOXARIFADO")) {
            return "redirect:/dashboard-almoxarife";
        }
        if (hasRole("ROLE_FINANCEIRO")) {
            return "redirect:/dashboard-funcionario";
        }
        return "redirect:/login";
    }
}