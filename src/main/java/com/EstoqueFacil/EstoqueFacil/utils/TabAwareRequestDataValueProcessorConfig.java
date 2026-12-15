package com.EstoqueFacil.EstoqueFacil.utils;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.support.RequestDataValueProcessor;

import java.util.Map;

/**
 * Envolve o {@link RequestDataValueProcessor} (incluindo o {@code CsrfRequestDataValueProcessor})
 * para garantir que todo {@code th:href} e {@code th:action} nas views Thymeleaf preserve {@code ?tab=...}.
 */
@Configuration
public class TabAwareRequestDataValueProcessorConfig implements BeanPostProcessor {

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (bean instanceof RequestDataValueProcessor delegate && !(bean instanceof TabAwareDelegate)) {
            return new TabAwareDelegate(delegate);
        }
        return bean;
    }

    private static final class TabAwareDelegate implements RequestDataValueProcessor {

        private final RequestDataValueProcessor delegate;

        private TabAwareDelegate(RequestDataValueProcessor delegate) {
            this.delegate = delegate;
        }

        @Override
        public String processAction(HttpServletRequest request, String action, String httpMethod) {
            String processed = delegate.processAction(request, action, httpMethod);
            String tabId = TabSessionSupport.resolveTabId(request);
            return TabSessionSupport.appendTabParam(processed, tabId, request.getServerName());
        }

        @Override
        public String processFormFieldValue(HttpServletRequest request, String name, String value, String type) {
            return delegate.processFormFieldValue(request, name, value, type);
        }

        @Override
        public Map<String, String> getExtraHiddenFields(HttpServletRequest request) {
            return delegate.getExtraHiddenFields(request);
        }

        @Override
        public String processUrl(HttpServletRequest request, String url) {
            String processed = delegate.processUrl(request, url);
            String tabId = TabSessionSupport.resolveTabId(request);
            return TabSessionSupport.appendTabParam(processed, tabId, request.getServerName());
        }
    }
}
