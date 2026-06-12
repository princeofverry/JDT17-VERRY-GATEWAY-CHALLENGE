package com.indivaragroup.jdt17.gateway.component.utility;

import com.indivaragroup.jdt17.gateway.configuration.GatewayUserInfo;
import com.indivaragroup.jdt17.gateway.service.repository.UserInfoRepositories;
import com.nimbusds.jose.crypto.RSADecrypter;
import com.nimbusds.jwt.EncryptedJWT;
import com.nimbusds.jwt.JWTClaimsSet;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.security.interfaces.RSAPrivateKey;
import java.util.List;
import java.util.UUID;

import static com.indivaragroup.jdt17.gateway.configuration.CloudGatewayJWT.loadPrivateKey;

@Component
@Slf4j
@RequiredArgsConstructor
public class GatewayJWTUtility {


    private final UserInfoRepositories usersInfoRepositories;

    /**
     * Key atribut di {@link ServerWebExchange} untuk menyimpan Request ID.
     *
     * @description Nilai diambil dari atribut exchange via {@link #getRequestId}, bukan langsung dari header request.
     */
    public static final String EXCHANGE_ATTR_REQUEST_ID = "requestId";
    public static final String HEADER_NAME_REQUEST_ID = "X-Request-Id";
    public static final String HEADER_NAME_USER_ID = "X-User-ID";
    public static final String HEADER_AUTHORIZATION_NAME_TOKEN = "Authorization";
    public static final String HEADER_NAME_USER_IP = "X-User-IP";
    public static final String REDIS_AUTH_TOKEN = "users-token::";


    public static final List<String> ALLOWED_ORIGINS = List.of( "http://localhost:3000");


    /**
     * Loads {@link UserDetails} for the given user id, or completes with a gateway error
     * when the account does not exist.
     *
     * @param userId   identifier used to look up the user
     * @param exchange current web exchange (used to build error responses)
     * @return a {@link Mono} emitting {@link UserDetails}, or an error propagated from
     */
    public Mono<UserDetails> getUserDetails(String userId, ServerWebExchange exchange) {
        return Mono.defer(() ->
                Mono.justOrEmpty(usersInfoRepositories.getUserById(userId)
                                .map(GatewayUserInfo::new))
                        .switchIfEmpty(Mono.defer(() -> {
                            log.warn("[GATEWAY_JWT_UTILITY] User not found or inactive in Redis for user_id={}", userId);
                            return Mono.empty();
                        }))
        );
    }
    /**
     * Parses an RSA-encrypted JWT (JWE), decrypts it with the configured private key, and returns
     * the inner {@link JWTClaimsSet}.
     *
     * <p>On parse, decrypt, or validation failure, the error is logged and {@code null} is returned.
     * Callers must handle a {@code null} result as an invalid or unreadable token.
     *
     * @param token compact serialized JWE string (typically the Bearer access token)
     * @return decrypted claims, or {@code null} if the token cannot be processed
     */
    public JWTClaimsSet validateClaimsSet(String token) {

        JWTClaimsSet jwtClaimsSet = null;

        try {
            EncryptedJWT encryptedJWT = EncryptedJWT.parse(token);
            RSAPrivateKey privateKey = loadPrivateKey("certs/private-key.pem");
            RSADecrypter rsaDecrypter = new RSADecrypter(privateKey);
            encryptedJWT.decrypt(rsaDecrypter);

            jwtClaimsSet = encryptedJWT.getJWTClaimsSet();
        } catch (Exception e) {
            log.error("[GATEWAY_JWT_UTILITY:_validateClaimsSet] ERROR while validating access token", e);
        }

        return jwtClaimsSet;

    }

    /**
     * Checks whether the username derived from the token matches the loaded {@link UserDetails}.
     *
     * @param jwtClaimsSet claims from the validated token
     * @param userDetails  user record loaded for comparison (e.g. from persistence)
     * @return {@code true} if {@link JWTClaimsSet#getSubject()} equals {@link UserDetails#getUsername()}
     */
    public boolean isTokenValid(JWTClaimsSet jwtClaimsSet, UserDetails userDetails){
        final String userName = getUserName(jwtClaimsSet);
        log.info("username ---{}", userName);
        log.info("details ---{}", userDetails.getUsername());
//        boolean isTokenExpired = getIfTokenIsExpired(jwtToken);
        return userName.equals(userDetails.getUsername());
//        return !isTokenExpired && isTokenUserSameAsDatabase;

    }

    /**
     * Resolves the principal name from JWT claims, using the standard {@code sub} (subject) claim.
     *
     * @param jwtClaimsSet parsed claims; must not be {@code null}
     * @return the subject claim value, or {@code null} if absent
     */
    public String getUserName(JWTClaimsSet jwtClaimsSet){
        return jwtClaimsSet.getSubject();
    }


    /**
     * Mengambil Request ID dari atribut exchange.
     *
     * @param exchange konteks request/response Spring WebFlux
     * @return Request ID sebagai string, atau {@code "N/A"} jika atribut {@link #EXCHANGE_ATTR_REQUEST_ID} tidak ada
     * @description
     * <p>Request ID biasanya di-set oleh filter upstream sebelum filter ini dieksekusi.
     * Digunakan untuk logging dan disertakan ke header response {@code X-Request-ID}
     * saat fallback body disuntikkan.</p>
     */
    public static String getRequestId(ServerWebExchange exchange) {
        Object requestId = exchange.getAttribute(EXCHANGE_ATTR_REQUEST_ID);
        return requestId != null ? String.valueOf(requestId) : "N/A";
    }


    public static String resolveRequestId(ServerWebExchange exchange) {
        String requestId = exchange.getRequest().getHeaders().getFirst(HEADER_NAME_REQUEST_ID);
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        return requestId;
    }
}
