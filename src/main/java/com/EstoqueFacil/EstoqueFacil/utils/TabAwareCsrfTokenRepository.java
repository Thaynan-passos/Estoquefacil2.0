package com.EstoqueFacil.EstoqueFacil.utils;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Isola o token CSRF por aba ({@code tab}) dentro da {@link HttpSession}, evitando que o login
 * ou logout em uma aba invalide os formulários abertos em outra aba.
 */
@Component
public class TabAwareCsrfTokenRepository implements CsrfTokenRepository {

    public static final String TAB_CSRF_PREFIX = "TAB_CSRF_TOKEN_";
    private static final String HEADER_NAME = "X-CSRF-TOKEN";
    private static final String PARAMETER_NAME = "_csrf";

    private final HttpSessionCsrfTokenRepository defaultDelegate = new HttpSessionCsrfTokenRepository();

    @Override
    public CsrfToken generateToken(HttpServletRequest request) {
        String tabId = TabSessionSupport.resolveTabId(request);
        if (tabId == null) {
            return defaultDelegate.generateToken(request);
        }
        return new DefaultCsrfToken(HEADER_NAME, PARAMETER_NAME, UUID.randomUUID().toString());
    }

    @Override
    public void saveToken(CsrfToken token, HttpServletRequest request, HttpServletResponse response) {
        String tabId = TabSessionSupport.resolveTabId(request);
        if (tabId == null) {
            defaultDelegate.saveToken(token, request, response);
            return;
        }
        String key = TAB_CSRF_PREFIX + tabId;
        if (token == null) {
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.removeAttribute(key);
            }
        } else {
            HttpSession session = request.getSession(true);
            session.setAttribute(key, token);
        }
    }

    @Override
    public CsrfToken loadToken(HttpServletRequest request) {
        String tabId = TabSessionSupport.resolveTabId(request);
        if (tabId == null) {
            return defaultDelegate.loadToken(request);
        }
        HttpSession session = request.getSession(false);
        if (session == null) {
            return null;
        }
        Object attr = session.getAttribute(TAB_CSRF_PREFIX + tabId);
        return attr instanceof CsrfToken token ? token : null;
    }

    public void clearTabToken(HttpServletRequest request, String tabId) {
        if (tabId == null) {
            return;
        }
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(TAB_CSRF_PREFIX + tabId);
        }
    }
}
