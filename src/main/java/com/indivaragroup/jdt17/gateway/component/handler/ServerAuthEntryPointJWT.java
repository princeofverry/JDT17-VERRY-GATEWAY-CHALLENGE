package com.indivaragroup.jdt17.gateway.component.handler;

import com.indivaragroup.jdt17.gateway.data.response.RestApiError;
import com.indivaragroup.jdt17.gateway.data.response.RestApiResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

@RequiredArgsConstructor
@Slf4j
public class ServerAuthEntryPointJWT implements ServerAuthenticationEntryPoint {

    private final MessageSource messageSource;   // Message source to retrieve error messages
    private final ObjectMapper objectMapper = new ObjectMapper();     // ObjectMapper for JSON conversion

    /**
     * Handles the authentication error when the user is not authenticated (HTTP 401).
     * <p>
     * This method is invoked when an unauthenticated user attempts to access a protected resource.
     * It sets the HTTP response status to 401 (Unauthorized) and returns a JSON response body
     * containing the error code and message.
     * </p>
     *
     * @param exchange The {@link ServerWebExchange} object which holds the HTTP request and response.
     * @param authException The {@link AuthenticationException} thrown during the authentication process.
     * @return A {@link Mono <Void>} representing the asynchronous operation of writing the error response.
     */
    @Override
    public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException authException) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            log.warn("ServerAuthEntryPointJwt response already committed, skip writing auth error body");
            return Mono.empty();
        }

        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.setStatusCode(HttpStatus.UNAUTHORIZED);  // Set HTTP status code to 401 (Unauthorized)

        log.info("ServerAuthEntryPointJwt commence ---{}", authException.getMessage());  // Log the authentication error

        // Retrieve the RestApiErrorDTO asynchronously and handle the response creation
        return RestApiError.X_API_ACCESS_KEY.getRestApiError(messageSource, exchange)
                .flatMap(restApiErrorDTO -> {
                    if (response.isCommitted()) {
                        log.warn("ServerAuthEntryPointJwt response committed during body write, skip");
                        return Mono.empty();
                    }
                    // Build the RestApiResponse using the retrieved RestApiErrorDTO
                    RestApiResponse<Object> restApiResponse = RestApiResponse.builder()
                            .restApiResponseHttpCode(restApiErrorDTO.getCode())      // Set the error code
                            .restApiResponseMessage(restApiErrorDTO.getMessage()) // Set the error message
                            .build();

                    // Convert the RestApiResponse to a JSON byte array and write it to the response body
                    byte[] responseBytes = objectMapper.writeValueAsBytes(restApiResponse);
                    return response.writeWith(Mono.just(response.bufferFactory().wrap(responseBytes)));
                });
    }

}
