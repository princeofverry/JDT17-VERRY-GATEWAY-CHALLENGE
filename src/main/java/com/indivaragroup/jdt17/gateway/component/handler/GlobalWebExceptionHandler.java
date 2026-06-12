package com.indivaragroup.jdt17.gateway.component.handler;

import com.indivaragroup.jdt17.gateway.component.runtime.exception.CoreThrowHandler;
import com.indivaragroup.jdt17.gateway.data.response.RestApiResponse;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

import java.util.Locale;

/**
 * Global exception handler for handling exceptions globally within the WebFlux application.
 * <p>
 * This handler is invoked whenever an exception is thrown during the handling of a request. It intercepts the error,
 * prepares an appropriate {@link RestApiResponse} with the error details, and sends it as a JSON response to the client.
 * It ensures that the response is written in JSON format with proper HTTP status codes.
 * </p>
 */
@Component
@Order(-2) // Ensures it runs before the default exception handler
@Slf4j
@RequiredArgsConstructor
public class GlobalWebExceptionHandler implements WebExceptionHandler {
    private static final String EXCHANGE_ATTR_REQUEST_ID = "requestId";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MessageSource messageSource;

    /**
     * Handles exceptions thrown during the request processing in the WebFlux pipeline.
     * <p>
     * If the exception is of type {@link CoreThrowHandler}, it retrieves the error details from the exception
     * and prepares an appropriate response. The HTTP status code is set based on the exception's error code.
     * </p>
     *
     * @param exchange The {@link ServerWebExchange} representing the request and response in WebFlux.
     * @param ex The exception that was thrown during the request processing.
     * @return A {@link Mono <Void>} representing the asynchronous operation of writing the error response.
     */
    @Override
    public Mono<Void> handle(@NotNull ServerWebExchange exchange, @NotNull Throwable ex) {
        if (!(ex instanceof CoreThrowHandler coreThrowHandler)) {
            return Mono.error(ex);
        }

        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            log.warn("[{}] Response already committed in GlobalWebExceptionHandler", getRequestId(exchange));
            return Mono.error(ex);
        }

        RestApiResponse<Object> apiResponse = new RestApiResponse<>();
        apiResponse.setRestApiResponseError(coreThrowHandler.getError());
        apiResponse.setRestApiResponseHttpCode(coreThrowHandler.getCode());
        apiResponse.setRestApiResponseMessage(resolveMessage(exchange, coreThrowHandler.getMessage()));

        response.setStatusCode(HttpStatus.valueOf(coreThrowHandler.getCode()));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

        return response.writeWith(
                Mono.fromSupplier(() -> {
                    try {
                        byte[] bytes = objectMapper.writeValueAsBytes(apiResponse);
                        return response.bufferFactory().wrap(bytes);
                    } catch (Exception e) {
                        log.error("[{}] Failed to write error response", getRequestId(exchange), e);
                        return response.bufferFactory().wrap(new byte[0]);
                    }
                })
        );
    }

    private String resolveMessage(ServerWebExchange exchange, String messageOrKey) {
        if (messageOrKey == null || messageOrKey.isBlank()) {
            return messageOrKey;
        }

        Locale locale = exchange.getLocaleContext().getLocale();
        if (locale == null) {
            locale = Locale.ENGLISH;
        }

        return messageSource.getMessage(messageOrKey, null, messageOrKey, locale);
    }

    private String getRequestId(ServerWebExchange exchange) {
        Object requestId = exchange.getAttribute(EXCHANGE_ATTR_REQUEST_ID);
        return requestId != null ? String.valueOf(requestId) : "N/A";
    }
}
