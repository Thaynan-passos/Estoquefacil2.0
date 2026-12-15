package com.EstoqueFacil.EstoqueFacil.utils;

import jakarta.servlet.http.HttpServletRequest;

import java.security.SecureRandom;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Utilitário para isolar sessões e tokens CSRF por aba do navegador usando o parâmetro {@code tab}.
 */
public final class TabSessionSupport {

    public static final String TAB_PARAM = "tab";
    public static final String TAB_ATTR = TabSessionSupport.class.getName() + ".TAB_ID";

    private static final Pattern VALID_TAB_ID = Pattern.compile("^[a-zA-Z0-9_-]{1,32}$");
    private static final String ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final Set<String> STATIC_PREFIXES = Set.of(
            "/css/", "/js/", "/images/", "/static/", "/favicon.ico", "/internal/sync/"
    );

    private TabSessionSupport() {
    }

    public static String generateTabId() {
        StringBuilder sb = new StringBuilder(12);
        for (int i = 0; i < 12; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    public static String sanitizeTabId(String candidate) {
        if (candidate == null) {
            return null;
        }
        String trimmed = candidate.trim();
        return VALID_TAB_ID.matcher(trimmed).matches() ? trimmed : null;
    }

    public static String resolveTabId(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String fromParam = sanitizeTabId(request.getParameter(TAB_PARAM));
        if (fromParam != null) {
            return fromParam;
        }
        Object fromAttr = request.getAttribute(TAB_ATTR);
        if (fromAttr instanceof String s) {
            return sanitizeTabId(s);
        }
        return null;
    }

    public static String appendTabParam(String url, String tabId, String serverName) {
        if (url == null || url.isBlank() || tabId == null) {
            return url;
        }
        String lower = url.toLowerCase();
        if (lower.startsWith("//") || lower.startsWith("javascript:")
                || lower.startsWith("mailto:") || lower.startsWith("#")) {
            return url;
        }

        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            try {
                java.net.URI uri = java.net.URI.create(url);
                if (uri.getHost() == null || serverName == null || !uri.getHost().equalsIgnoreCase(serverName)) {
                    return url;
                }
                String path = uri.getRawPath();
                if (path != null) {
                    for (String prefix : STATIC_PREFIXES) {
                        if (path.startsWith(prefix)) {
                            return url;
                        }
                    }
                }
            } catch (IllegalArgumentException ex) {
                return url;
            }
        } else {
            for (String prefix : STATIC_PREFIXES) {
                if (url.startsWith(prefix)) {
                    return url;
                }
            }
        }

        int hashIndex = url.indexOf('#');
        String base = hashIndex >= 0 ? url.substring(0, hashIndex) : url;
        String fragment = hashIndex >= 0 ? url.substring(hashIndex) : "";

        if (base.contains("?" + TAB_PARAM + "=") || base.contains("&" + TAB_PARAM + "=")) {
            return url;
        }

        String separator = base.contains("?") ? "&" : "?";
        return base + separator + TAB_PARAM + "=" + tabId + fragment;
    }
}
