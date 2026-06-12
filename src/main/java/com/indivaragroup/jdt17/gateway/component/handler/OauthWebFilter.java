package com.indivaragroup.jdt17.gateway.component.handler;


import com.indivaragroup.jdt17.gateway.component.runtime.exception.CoreThrowHandler;
import com.indivaragroup.jdt17.gateway.component.utility.GatewayJWTUtility;
import com.indivaragroup.jdt17.gateway.data.response.RestApiResponse;
import com.nimbusds.jwt.JWTClaimsSet;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

import java.io.Serializable;
import java.util.Map;
import java.util.Set;

import static com.indivaragroup.jdt17.gateway.component.utility.GatewayJWTUtility.*;

@Component
@Slf4j
@AllArgsConstructor
public class OauthWebFilter implements WebFilter, Ordered {

    private final MessageSource messageSource;
    private final GatewayJWTUtility gatewayJWTUtility;
    private final Set<String> permittedPath;
    private final ObjectMapper objectMapper = new ObjectMapper();


    @Override
    public int getOrder() {
        return -1; // Set the order of the filter
    }


    @Override
    public Mono<Void> filter(
            @NotNull ServerWebExchange serverWebExchange,
            @NotNull WebFilterChain webFilterChain) {
        JWTClaimsSet jwtClaimsSet;
        String URI_PATH = serverWebExchange.getRequest().getURI().getPath();
        String requestId = resolveRequestId(serverWebExchange);

        log.info("[{}] URI PATH: {}", requestId, URI_PATH);

        if(serverWebExchange.getRequest().getMethod().name().equals("OPTIONS")) {
            return webFilterChain.filter(serverWebExchange);
        }

        ServerHttpRequest mutatedRequest = serverWebExchange.getRequest();


        String remoteIp = serverWebExchange.getRequest().getHeaders().getFirst(HEADER_NAME_USER_IP);

        ServerHttpRequest.Builder builder = serverWebExchange.getRequest().mutate();
        builder.header(HEADER_NAME_USER_IP, remoteIp);
        builder.header(HEADER_NAME_REQUEST_ID, requestId);


        serverWebExchange.getResponse().getHeaders().set(HEADER_NAME_REQUEST_ID, requestId);
        serverWebExchange.getAttributes().put(EXCHANGE_ATTR_REQUEST_ID, requestId);

        String authenticationToken = serverWebExchange.getRequest().getHeaders().getFirst(HEADER_AUTHORIZATION_NAME_TOKEN);



        if (authenticationToken != null && !authenticationToken.trim().isEmpty()) {
            authenticationToken = authenticationToken.substring(7);
            jwtClaimsSet = gatewayJWTUtility.validateClaimsSet(authenticationToken);


            if(jwtClaimsSet != null) {
                // Example: Extract some claims from the token to set as headers
                String userId = (String) jwtClaimsSet.getClaim("user_id");

                builder.header(HEADER_NAME_USER_ID, userId);


                Mono<UserDetails> utilityUserDetails = gatewayJWTUtility.getUserDetails(userId, serverWebExchange);

                mutatedRequest = builder.build();
                ServerWebExchange mutatedExchange = serverWebExchange.mutate().request(mutatedRequest).build();

                return utilityUserDetails
                        .doOnNext(userDetails ->
                                log.info("[{}] userDetails loaded: {}", requestId, userDetails.getUsername()))
                        .filter(userDetails -> {
                            boolean valid = gatewayJWTUtility.isTokenValid(jwtClaimsSet, userDetails);
                            log.info("[{}] token valid = {}", requestId, valid);
                            return valid;
                        })
                        .flatMap(userDetails -> {
                            log.info("[{}] AUTHENTICATION SUCCESS --- {}", requestId, userDetails.getUsername());
                            return setAuthentication(userDetails, mutatedExchange, webFilterChain);
                        })
                        .switchIfEmpty(Mono.defer(() -> {
                            log.warn("[{}] auth flow empty -> continue chain without auth", requestId);
                            return webFilterChain.filter(mutatedExchange);
                        }))
                        .onErrorResume(ex -> {
                            CoreThrowHandler coreThrowHandler = extractCoreThrowHandler(ex);
                            if (coreThrowHandler != null) {
                                log.warn("[{}] Writing JSON error from GatewayOauthWebFilter: code={}, message={}",
                                        requestId, coreThrowHandler.getCode(), coreThrowHandler.getMessage());
                                return writeErrorResponse(
                                        mutatedExchange,
                                        coreThrowHandler.getCode(),
                                        coreThrowHandler.getMessage(),
                                        coreThrowHandler.getError()
                                );
                            }
                            return Mono.error(ex);
                        });

            }

        }

        mutatedRequest = builder.build();
        ServerWebExchange mutatedExchange = serverWebExchange.mutate().request(mutatedRequest).build();

        return webFilterChain.filter(mutatedExchange);
    }

    private Mono<Void> setAuthentication(UserDetails userDetails, ServerWebExchange exchange, WebFilterChain chain) {
        log.info("AUTHENTICATION SUCCESS ---{}", userDetails.getUsername());

        return chain.filter(exchange)
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(
                        new UsernamePasswordAuthenticationToken(userDetails, userDetails.getPassword(), userDetails.getAuthorities())
                ));
    }

    private Mono<Void> writeErrorResponse(
            ServerWebExchange exchange,
            Integer statusCode,
            String messageOrKey,
            Map<String, Serializable> error
    ) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            log.warn("[{}] Response already committed, unable to write JSON error body", getRequestId(exchange));
            return Mono.empty();
        }

        int code = statusCode != null ? statusCode : HttpStatus.BAD_REQUEST.value();
        response.setStatusCode(HttpStatus.valueOf(code));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

        RestApiResponse<Object> apiResponse = RestApiResponse.builder()
                .restApiResponseHttpCode(code)
                .restApiResponseMessage(resolveMessage(exchange, messageOrKey))
                .restApiResponseError(error)
                .build();

        return Mono.fromCallable(() -> objectMapper.writeValueAsBytes(apiResponse))
                .map(bytes -> response.bufferFactory().wrap(bytes))
                .flatMap(buffer -> response.writeWith(Mono.just(buffer)))
                .onErrorResume(e -> {
                    log.error("[{}] Failed to serialize error response body", getRequestId(exchange), e);
                    response.setStatusCode(HttpStatus.INTERNAL_SERVER_ERROR);
                    return response.setComplete();
                });
    }

    private CoreThrowHandler extractCoreThrowHandler(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof CoreThrowHandler coreThrowHandler) {
                return coreThrowHandler;
            }
            current = current.getCause();
        }
        return null;
    }

    private String resolveMessage(ServerWebExchange exchange, String messageOrKey) {
        if (messageOrKey == null || messageOrKey.isBlank()) {
            return messageOrKey;
        }
        var locale = exchange.getLocaleContext().getLocale();
        if (locale == null) {
            locale = java.util.Locale.ENGLISH;
        }
        return messageSource.getMessage(messageOrKey, null, messageOrKey, locale);
    }


}
