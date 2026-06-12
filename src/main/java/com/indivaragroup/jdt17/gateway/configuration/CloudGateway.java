package com.indivaragroup.jdt17.gateway.configuration;

import com.indivaragroup.jdt17.gateway.data.response.RestApiPath;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@Slf4j
public class CloudGateway {
    @Value("${service.oauth.id}")
    private String ROUTE_OAUTH_ID;

    @Value("${service.oauth.url}")
    private String URI_OAUTH;

    @Bean
    public RouteLocator customRouteLocator(RouteLocatorBuilder builder) {
        return builder.routes()
                // MAIN OAUTH API
                .route(ROUTE_OAUTH_ID, r -> r.path(RestApiPath.SERVICE_OAUTH_MAIN)
                        .uri(URI_OAUTH))
                // MAIN OAUTH ACTUATOR
                .route(ROUTE_OAUTH_ID + "-actuator", r -> r.path("/api/v1/oauth/actuator/**")
                        .filters(f -> f.rewritePath("/api/v1/oauth/actuator/(?<segment>.*)", "/actuator/${segment}"))
                        .uri(URI_OAUTH))
                .build();
    }
}
