package com.EstoqueFacil.EstoqueFacil.utils;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.context.DeferredSecurityContext;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpRequestResponseHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Armazena um {@link SecurityContext} separado por aba ({@code tab}) dentro da {@link HttpSession},
 * permitindo múltiplos usuários logados simultaneamente em abas diferentes do mesmo navegador.
 */
@Component
public class TabAwareSecurityContextRepository implements SecurityContextRepository {

    public static final String TAB_CONTEXTS_ATTR = "TAB_SECURITY_CONTEXTS";
    private static final int MAX_TABS_PER_SESSION = 20;

    private final HttpSessionSecurityContextRepository defaultDelegate = new HttpSessionSecurityContextRepository();

    @Override
    @SuppressWarnings("deprecation")
    public SecurityContext loadContext(HttpRequestResponseHolder requestResponseHolder) {
        HttpServletRequest request = requestResponseHolder.getRequest();
        String tabId = TabSessionSupport.resolveTabId(request);
        if (tabId == null) {
            return defaultDelegate.loadContext(requestResponseHolder);
        }
        SecurityContext existing = findTabContext(request, tabId);
        return existing != null ? existing : SecurityContextHolder.createEmptyContext();
    }

    @Override
    public DeferredSecurityContext loadDeferredContext(HttpServletRequest request) {
        String tabId = TabSessionSupport.resolveTabId(request);
        if (tabId == null) {
            return defaultDelegate.loadDeferredContext(request);
        }

        return new DeferredSecurityContext() {
            private SecurityContext cached;
            private boolean resolved = false;
            private boolean generated = false;

            @Override
            public SecurityContext get() {
                if (!resolved) {
                    SecurityContext existing = findTabContext(request, tabId);
                    if (existing != null) {
                        cached = existing;
                        generated = false;
                    } else {
                        cached = SecurityContextHolder.createEmptyContext();
                        generated = true;
                    }
                    resolved = true;
                }
                return cached;
            }

            @Override
            public boolean isGenerated() {
                get();
                return generated;
            }
        };
    }

    @Override
    public void saveContext(SecurityContext context, HttpServletRequest request, HttpServletResponse response) {
        String tabId = TabSessionSupport.resolveTabId(request);
        if (tabId == null) {
            defaultDelegate.saveContext(context, request, response);
            return;
        }

        HttpSession session = request.getSession(true);
        Map<String, SecurityContext> contexts = getOrCreateTabMap(session);

        if (context == null || context.getAuthentication() == null) {
            contexts.remove(tabId);
        } else {
            contexts.put(tabId, context);
        }
    }

    @Override
    public boolean containsContext(HttpServletRequest request) {
        String tabId = TabSessionSupport.resolveTabId(request);
        if (tabId == null) {
            return defaultDelegate.containsContext(request);
        }
        return findTabContext(request, tabId) != null;
    }

    public void clearTabContext(HttpServletRequest request, String tabId) {
        HttpSession session = request.getSession(false);
        if (session == null || tabId == null) {
            return;
        }
        Object attr = session.getAttribute(TAB_CONTEXTS_ATTR);
        if (attr instanceof Map<?, ?> rawMap) {
            rawMap.remove(tabId);
        }
    }

    public boolean hasRemainingTabs(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return false;
        }
        Object attr = session.getAttribute(TAB_CONTEXTS_ATTR);
        return attr instanceof Map<?, ?> rawMap && !rawMap.isEmpty();
    }

    @SuppressWarnings("unchecked")
    private SecurityContext findTabContext(HttpServletRequest request, String tabId) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return null;
        }
        Object attr = session.getAttribute(TAB_CONTEXTS_ATTR);
        if (attr instanceof Map<?, ?> rawMap) {
            return ((Map<String, SecurityContext>) rawMap).get(tabId);
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, SecurityContext> getOrCreateTabMap(HttpSession session) {
        Object attr = session.getAttribute(TAB_CONTEXTS_ATTR);
        if (attr instanceof Map<?, ?>) {
            return (Map<String, SecurityContext>) attr;
        }
        Map<String, SecurityContext> map = Collections.synchronizedMap(
                new LinkedHashMap<>(16, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, SecurityContext> eldest) {
                        return size() > MAX_TABS_PER_SESSION;
                    }
                }
        );
        session.setAttribute(TAB_CONTEXTS_ATTR, map);
        return map;
    }
}
