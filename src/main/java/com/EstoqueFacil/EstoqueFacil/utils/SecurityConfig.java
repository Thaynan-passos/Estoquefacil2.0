package com.EstoqueFacil.EstoqueFacil.utils;

import com.EstoqueFacil.EstoqueFacil.cluster.ClusterProperties;
import com.EstoqueFacil.EstoqueFacil.cluster.ClusterSyncAuthFilter;
import com.EstoqueFacil.EstoqueFacil.security.JwtAuthFilter;
import com.EstoqueFacil.EstoqueFacil.security.JwtTokenService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import jakarta.servlet.http.HttpSession;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;
import org.springframework.security.core.context.SecurityContextHolder;
import com.EstoqueFacil.EstoqueFacil.service.AuthService;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

@Configuration
public class SecurityConfig {

    private final AuthService authService;
    private final ClusterProperties clusterProperties;
    private final JwtTokenService jwtTokenService;
    private final TabAwareSecurityContextRepository tabAwareSecurityContextRepository;
    private final TabAwareCsrfTokenRepository tabAwareCsrfTokenRepository;

    @Value("${app.cors.allowed-origins:*}")
    private String corsAllowedOrigins;

    public SecurityConfig(
            AuthService authService,
            ClusterProperties clusterProperties,
            JwtTokenService jwtTokenService,
            TabAwareSecurityContextRepository tabAwareSecurityContextRepository,
            TabAwareCsrfTokenRepository tabAwareCsrfTokenRepository
    ) {
        this.authService = authService;
        this.clusterProperties = clusterProperties;
        this.jwtTokenService = jwtTokenService;
        this.tabAwareSecurityContextRepository = tabAwareSecurityContextRepository;
        this.tabAwareCsrfTokenRepository = tabAwareCsrfTokenRepository;
    }

    @Bean
    @Order(1)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public SecurityFilterChain clusterSyncSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher("/internal/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new ClusterSyncAuthFilter(clusterProperties), UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole("CLUSTER_PEER"));
        return http.build();
    }

    @Bean
    @Order(2)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public SecurityFilterChain apiSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher("/api/v1/**", "/api/auth/**", "/api/dashboard/**", "/api/cluster/**")
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new JwtAuthFilter(jwtTokenService, clusterProperties), UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setStatus(HttpStatus.UNAUTHORIZED.value());
                            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.getWriter().write("{\"error\":\"UNAUTHORIZED\",\"message\":\"Autenticação Bearer JWT necessária.\"}");
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(HttpStatus.FORBIDDEN.value());
                            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.getWriter().write("{\"error\":\"FORBIDDEN\",\"message\":\"Permissão insuficiente para esta operação.\"}");
                        })
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/api/auth/login", "/api/cluster/health").permitAll()
                        .requestMatchers("/api/cluster/backup/record").hasAnyRole("GERENTE", "CLUSTER_PEER")
                        .requestMatchers("/api/cluster/**").hasRole("GERENTE")
                        .requestMatchers("/api/auth/me", "/api/auth/logout", "/api/dashboard/**").authenticated()

                        // Produtos, Lotes, Inventário e Movimentações
                        .requestMatchers(HttpMethod.GET, "/api/v1/produtos/**", "/api/v1/setores/**").authenticated()
                        .requestMatchers("/api/v1/produtos/**", "/api/v1/lotes/**", "/api/v1/movimentacoes/**", "/api/v1/inventario/**")
                        .hasAnyRole("ALMOXARIFADO", "GERENTE")

                        // Requisições
                        .requestMatchers(HttpMethod.GET, "/api/v1/requisicoes/minhas").hasAnyRole("FINANCEIRO", "GERENTE", "ALMOXARIFADO")
                        .requestMatchers(HttpMethod.POST, "/api/v1/requisicoes").hasAnyRole("FINANCEIRO", "GERENTE")
                        .requestMatchers(HttpMethod.POST, "/api/v1/requisicoes/retirar").hasAnyRole("ALMOXARIFADO", "GERENTE")
                        .requestMatchers("/api/v1/requisicoes/*/aprovar", "/api/v1/requisicoes/*/rejeitar").hasRole("GERENTE")
                        .requestMatchers(HttpMethod.GET, "/api/v1/requisicoes/**").hasAnyRole("GERENTE", "ALMOXARIFADO", "FINANCEIRO")
                        .requestMatchers("/api/v1/requisicoes/**").hasRole("GERENTE")

                        // Administração (Fornecedores, Funcionários, Setores, Relatórios)
                        .requestMatchers(HttpMethod.GET, "/api/v1/fornecedores/**").hasAnyRole("GERENTE", "ALMOXARIFADO")
                        .requestMatchers("/api/v1/fornecedores/**", "/api/v1/funcionarios/**", "/api/v1/setores/**", "/api/v1/relatorios/**")
                        .hasRole("GERENTE")

                        .anyRequest().authenticated()
                );
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = Arrays.stream(corsAllowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        config.setAllowedOriginPatterns(origins.isEmpty() ? List.of("*") : origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("X-Cluster-Leader", "X-Cluster-Handled-By-Leader", "Content-Disposition"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    @Order(3)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .userDetailsService(authService)
                .securityContext(sc -> sc.securityContextRepository(tabAwareSecurityContextRepository))
                .csrf(csrf -> csrf.csrfTokenRepository(tabAwareCsrfTokenRepository))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/login", "/recuperar-senha", "/recuperar-senha/**", "/error", "/actuator/health", "/css/**", "/js/**", "/images/**", "/static/**", "/favicon.ico").permitAll()
                        // GERENTE
                        .requestMatchers("/dashboard-gerente/**").hasRole("GERENTE")
                        .requestMatchers("/relatorio-financeiro/**").hasRole("GERENTE")
                        .requestMatchers("/relatorio/**").hasRole("GERENTE")
                        .requestMatchers("/cadastro/**").hasRole("GERENTE")
                        .requestMatchers("/cadastro-funcionario/**").hasRole("GERENTE")
                        .requestMatchers("/cadastrar-fornecedor/**").hasRole("GERENTE")
                        .requestMatchers("/gerenciar-setores/**").hasRole("GERENTE")
                        .requestMatchers("/desativar-funcionario/**").hasRole("GERENTE")
                        .requestMatchers("/analise-gerente/**").hasRole("GERENTE")
                        .requestMatchers("/requisicao/aprovar/**").hasRole("GERENTE")
                        .requestMatchers("/requisicao/rejeitar/**").hasRole("GERENTE")
                        .requestMatchers("/funcionario/**", "/fornecedor/**", "/setor/**", "/endereco/**", "/api/telefone/**", "/api/cluster/**").hasRole("GERENTE")

                        // ALMOXARIFE
                        .requestMatchers("/dashboard-almoxarife/**").hasRole("ALMOXARIFADO")
                        .requestMatchers("/controle-estoque/**").hasRole("ALMOXARIFADO")
                        .requestMatchers("/cadastrar-produto/**").hasRole("ALMOXARIFADO")
                        .requestMatchers("/produto/**", "/api/produto/**").hasRole("ALMOXARIFADO")
                        .requestMatchers("/entrada-materiais/**").hasRole("ALMOXARIFADO")
                        .requestMatchers("/entrada/**").hasRole("ALMOXARIFADO")
                        .requestMatchers("/inventario/**").hasRole("ALMOXARIFADO")
                        .requestMatchers("/saidas-materiais/**").hasRole("ALMOXARIFADO")
                        .requestMatchers("/lote/**", "/movimentar/**").hasRole("ALMOXARIFADO")

                        // FUNCIONÁRIO
                        .requestMatchers("/dashboard-funcionario/**").hasRole("FINANCEIRO")
                        .requestMatchers("/requisicoes/**").hasRole("FINANCEIRO")
                        .requestMatchers(HttpMethod.POST, "/requisicao").hasRole("FINANCEIRO")
                        .requestMatchers(HttpMethod.GET, "/requisicao/minhas", "/requisicao/historico").hasRole("FINANCEIRO")
                        .requestMatchers("/historico-requisicoes/**").hasRole("FINANCEIRO")
                        .requestMatchers("/minhas-solicitacoes/**").hasRole("FINANCEIRO")

                        // Demais endpoints administrativos de /requisicao (consulta por ID/data, edição e exclusão)
                        .requestMatchers("/requisicao/**").hasRole("GERENTE")

                        .anyRequest().authenticated()
                )
                .formLogin(form -> form
                        .loginPage("/login")
                        .usernameParameter("cpf")
                        .passwordParameter("senha")
                        .successHandler((request, response, authentication) -> {

                            var authorities = authentication.getAuthorities();

                            boolean isGerente = authorities.stream()
                                    .anyMatch(a -> a.getAuthority().equals("ROLE_GERENTE"));

                            boolean isAlmoxarife = authorities.stream()
                                    .anyMatch(a -> a.getAuthority().equals("ROLE_ALMOXARIFADO"));

                            String targetUrl;
                            if (isGerente) {
                                targetUrl = "/dashboard-gerente";
                            } else if (isAlmoxarife) {
                                targetUrl = "/dashboard-almoxarife";
                            } else {
                                targetUrl = "/dashboard-funcionario";
                            }
                            String tabId = TabSessionSupport.resolveTabId(request);
                            targetUrl = TabSessionSupport.appendTabParam(targetUrl, tabId, request.getServerName());
                            response.sendRedirect(response.encodeRedirectURL(targetUrl));
                        })
                        .permitAll()
                )

                .logout(logout -> logout
                        .invalidateHttpSession(false)
                        .addLogoutHandler((request, response, authentication) -> {
                            String tabId = TabSessionSupport.resolveTabId(request);
                            if (tabId != null) {
                                tabAwareSecurityContextRepository.clearTabContext(request, tabId);
                                tabAwareCsrfTokenRepository.clearTabToken(request, tabId);
                            }
                            SecurityContextHolder.clearContext();
                            if (!tabAwareSecurityContextRepository.hasRemainingTabs(request)) {
                                HttpSession session = request.getSession(false);
                                if (session != null) {
                                    session.invalidate();
                                }
                            }
                        })
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.sendRedirect("/login"))
                        .permitAll()
                );
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public FilterRegistrationBean<TabSessionFilter> tabSessionFilterRegistration() {
        FilterRegistrationBean<TabSessionFilter> registration = new FilterRegistrationBean<>(new TabSessionFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }
}