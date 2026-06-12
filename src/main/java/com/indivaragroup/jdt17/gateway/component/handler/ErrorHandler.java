package com.indivaragroup.jdt17.gateway.component.handler;

import com.indivaragroup.jdt17.gateway.component.runtime.exception.CoreThrowHandler;
import com.indivaragroup.jdt17.gateway.data.response.RestApiError;
import com.indivaragroup.jdt17.gateway.data.response.RestApiErrorDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import static com.indivaragroup.jdt17.gateway.component.utility.GatewayJWTUtility.getRequestId;

@Service
@RequiredArgsConstructor
@Slf4j
public class ErrorHandler {

    private final MessageSource messageSource;

    public <T> Mono<T> createError(ServerWebExchange serverWebExchange, RestApiError restApiError) {
        log.error("[{}] ERROR GATEWAY HANDLING --- {}", getRequestId(serverWebExchange), restApiError.getMessage());
        return CoreThrowHandler.create(
                serverWebExchange,
                restApiError,
                messageSource
        ).flatMap(Mono::error);
    }

}
