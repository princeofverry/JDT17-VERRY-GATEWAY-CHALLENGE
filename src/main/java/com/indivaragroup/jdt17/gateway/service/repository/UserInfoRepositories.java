package com.indivaragroup.jdt17.gateway.service.repository;

import com.indivaragroup.jdt17.gateway.component.runtime.exception.CoreThrowHandler;
import com.indivaragroup.jdt17.gateway.component.utility.GatewayJWTUtility;
import com.indivaragroup.jdt17.gateway.data.response.RestApiError;
import com.indivaragroup.jdt17.gateway.data.response.module.OauthDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

/**
 * Repository class for interacting with CORE users manager for get access & claims token services.
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class UserInfoRepositories {
    private final RedisTemplate<String, Object> redisTemplate;
    private final MessageSource messageSource;

    /**
     * Retrieves channel configuration details based on the given parameters.
     *
     * @param userID the user's ID.
     */
    public Optional<OauthDTO> getUserById(String userID) throws CoreThrowHandler {
        try {
            if(!Objects.equals(userID, "")) {
                OauthDTO result = new OauthDTO();
                String redisKey = GatewayJWTUtility.REDIS_AUTH_TOKEN + userID;

                log.info("[USER_INFO_REPOSITORY] Redis lookup key={}", redisKey);

                Object cachedData = redisTemplate.opsForValue().get(redisKey);
                if (cachedData == null) {
                    log.warn("[USER_INFO_REPOSITORY] Redis value is null for key={}", redisKey);
                    return Optional.empty();
                }
                log.info("[USER_INFO_REPOSITORY] Redis value class={}", cachedData.getClass().getName());
                log.info("[USER_INFO_REPOSITORY] Redis raw value={}", cachedData);

                ObjectMapper objectMapper = new ObjectMapper();
                try {
                    result = objectMapper.convertValue(cachedData, new TypeReference<OauthDTO>() {});
                } catch (Exception e) {
                    log.error("Error deserializing cached data: {}", e.getMessage(), e);
                    result = new OauthDTO();
                }

                if (result.getUsersOauthStatus() == null && cachedData instanceof Map<?, ?> rawMap) {
                    Object fallbackStatus = rawMap.get("status");
                    if (fallbackStatus == null) {
                        fallbackStatus = rawMap.get("user_status");
                    }
                    result.setUsersOauthStatus(resolveStatus(fallbackStatus));
                }

                log.info(
                        "[USER_INFO_REPOSITORY] mapped user_id={}, user_status={}, roles_count={}",
                        result.getUsersOauthIDF(),
                        result.getUsersOauthStatus(),
                        result.getUsersOauthRoles() == null ? 0 : result.getUsersOauthRoles().size()
                );

                if(Boolean.TRUE.equals(result.getUsersOauthStatus())) {
                    log.info("[USER_INFO_REPOSITORY] user is active, authentication data accepted for key={}", redisKey);
                    return Optional.of(result);
                } else {
                    log.warn("[USER_INFO_REPOSITORY] user is not active or status missing for key={}", redisKey);
                    return Optional.empty();
                }
            } else {
                log.warn("[USER_INFO_REPOSITORY] empty userID received");
                return Optional.empty();
            }
        } catch (Exception e) {
            log.error("Error fetching users record", e);
            throw new CoreThrowHandler(RestApiError.X_AUTH_ACCESS_KEY, null, messageSource);
        }
    }

    private Boolean resolveStatus(Object fallbackStatus) {
        if (fallbackStatus == null) {
            return null;
        }
        if (fallbackStatus instanceof Boolean b) {
            return b;
        }
        if (fallbackStatus instanceof Number n) {
            return n.intValue() == 1;
        }
        String statusText = String.valueOf(fallbackStatus).trim();
        if ("1".equals(statusText)) {
            return true;
        }
        if ("0".equals(statusText)) {
            return false;
        }
        if ("true".equalsIgnoreCase(statusText) || "false".equalsIgnoreCase(statusText)) {
            return Boolean.parseBoolean(statusText);
        }
        return null;
    }
}
