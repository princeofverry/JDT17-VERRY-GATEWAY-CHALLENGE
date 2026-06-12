package com.indivaragroup.jdt17.gateway.configuration;

import com.indivaragroup.jdt17.gateway.component.handler.LocalWebFilter;
import com.indivaragroup.jdt17.gateway.component.handler.OauthWebFilter;
import com.indivaragroup.jdt17.gateway.component.handler.ServerAuthEntryPointJWT;
import com.indivaragroup.jdt17.gateway.component.utility.GatewayJWTUtility;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UserDetailsRepositoryReactiveAuthenticationManager;
import org.springframework.security.config.annotation.method.configuration.EnableReactiveMethodSecurity;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.WebSessionServerSecurityContextRepository;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Configuration
@EnableWebFluxSecurity
@EnableReactiveMethodSecurity
@Slf4j
@RequiredArgsConstructor
public class CloudGatewaySecurity {

    private final GatewayJWTUtility gatewayJWTUtility;
    private final MessageSource messageSource;
    private final Set<String> permittedPath;

    @Bean
    CorsWebFilter corsWebFilter() {
        var corsConfig = new CorsConfiguration();
        corsConfig.setAllowedOrigins(GatewayJWTUtility.ALLOWED_ORIGINS);
        corsConfig.setMaxAge(8000L);
        corsConfig.addAllowedMethod("*");
        corsConfig.addAllowedHeader("*");
        corsConfig.setAllowCredentials(true);
        corsConfig.addAllowedMethod("*"); // Allow all HTTP methods

        var source =
                new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", corsConfig);

        return new CorsWebFilter(source);
    }

    @Bean
    @Order(0)
    SecurityWebFilterChain publicChain(ServerHttpSecurity http) {
        return http
                .securityMatcher(ServerWebExchangeMatchers.pathMatchers(
                        "/api/v1/oauth/login",
                        "/api/v1/oauth/register",
                        "/api/v1/oauth/profile",
                        "/api/v1/oauth/logout",
                        "/",
                        "/_next/**",
                        "/public/**"
                ))
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(ex -> ex.anyExchange().permitAll())
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .build();
    }

    @Bean
    @Order(1)
    SecurityWebFilterChain protectedChain(
            ServerHttpSecurity http,
            ReactiveAuthenticationManager reactiveAuthenticationManager
    ) {
        var authEntryPointJwt = new ServerAuthEntryPointJWT(messageSource);
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authenticationManager(reactiveAuthenticationManager)
                .securityContextRepository(new WebSessionServerSecurityContextRepository())
                .authorizeExchange(ex -> ex
                        .pathMatchers(HttpMethod.GET,"/sockjs/**").permitAll()
                        .pathMatchers(HttpMethod.GET,"/ws/**").permitAll()
                        .pathMatchers(HttpMethod.POST, "/api/v1/oauth/login").permitAll()
                        .pathMatchers(HttpMethod.POST, "/api/v1/oauth/register").permitAll()
                        .pathMatchers(HttpMethod.GET, "/api/v1/oauth/profile").authenticated()
                        .anyExchange().authenticated()
                )
                .addFilterAt(new LocalWebFilter(), SecurityWebFiltersOrder.AUTHENTICATION)
                .addFilterAfter(new OauthWebFilter(messageSource, gatewayJWTUtility, permittedPath),
                        SecurityWebFiltersOrder.HTTP_BASIC)
                .exceptionHandling(ex -> ex.authenticationEntryPoint(authEntryPointJwt))
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .build();
    }

    @Bean
    public ReactiveAuthenticationManager reactiveAuthenticationManager(
            ReactiveUserDetailsService userDetailsService
    ) {
        var authenticationManager = new UserDetailsRepositoryReactiveAuthenticationManager(userDetailsService);
        authenticationManager.setPasswordEncoder(passwordEncoder());

        return authenticationManager;
    }
    @Bean
    public ReactiveUserDetailsService userDetailsService(GatewayJWTUtility gatewayJWTUtility) {
        return username -> Mono.deferContextual(context -> {
            ServerWebExchange exchange = context.get(ServerWebExchange.class);

            return gatewayJWTUtility.getUserDetails(username, exchange)
                    .flatMap(u -> {
                        List<String> roles = new ArrayList<>();
                        roles.add("ACCESS_API");
                        return Mono.just(User
                                .withUsername(u.getUsername())
                                .password(u.getPassword())
                                .authorities(roles.toArray(new String[0]))
                                .build());
                    })
                    .switchIfEmpty(Mono.empty());
        });
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
