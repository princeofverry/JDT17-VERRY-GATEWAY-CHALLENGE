package com.indivaragroup.jdt17.gateway.component.handler;

import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;


import java.util.Locale;

@Component
@Slf4j
public class LocalWebFilter implements WebFilter {


    @Override
    @Order(1)
    public Mono<Void> filter(
            @NotNull ServerWebExchange serverWebExchange,
            @NotNull WebFilterChain webFilterChain
            ) {
        String language = serverWebExchange.getRequest().getHeaders().getFirst("Accept-Language");

        Locale locale = language != null ? Locale.forLanguageTag(language) : Locale.ENGLISH;

        return webFilterChain.filter(serverWebExchange)
                .contextWrite(context -> context.put(ServerWebExchange.class, serverWebExchange))
                .contextWrite(context -> context.put("locale", locale));
    }
}
