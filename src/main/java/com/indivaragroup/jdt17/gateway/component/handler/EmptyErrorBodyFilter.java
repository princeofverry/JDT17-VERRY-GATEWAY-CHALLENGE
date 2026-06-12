package com.indivaragroup.jdt17.gateway.component.handler;

import com.indivaragroup.jdt17.gateway.component.utility.GatewayJWTUtility;
import com.indivaragroup.jdt17.gateway.data.response.RestApiResponse;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.reactivestreams.Publisher;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.context.MessageSource;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.indivaragroup.jdt17.gateway.component.utility.GatewayJWTUtility.getRequestId;
import static org.springframework.cloud.gateway.support.ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR;
import static org.springframework.cloud.gateway.support.ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR;

/**
 * Global Filter Spring Cloud Gateway yang menangani response HTTP error tanpa body.
 *
 * <p>Filter ini membungkus {@link ServerHttpResponse} dengan {@link ServerHttpResponseDecorator}
 * agar dapat mendeteksi apakah body response sudah ditulis sebelum response diselesaikan.
 * Jika upstream mengembalikan status error (4xx/5xx) tanpa body, filter akan menyuntikkan
 * fallback JSON berformat {@link RestApiResponse} secara otomatis.</p>
 *
 * <p>Struktur fallback body:</p>
 * <pre>{@code
 * {
 *   "code": 404,
 *   "message": "Not Found",
 *   "error": {}
 * }
 * }</pre>
 *
 * @implements GlobalFilter — filter global yang dieksekusi pada setiap request gateway
 * @implements Ordered — menentukan urutan eksekusi filter (order = 0)
 * @see ServerHttpResponseDecorator
 * @see GatewayFilterChain
 * @see RestApiResponse
 */
@Component
@Slf4j
@AllArgsConstructor
public class EmptyErrorBodyFilter implements GlobalFilter, Ordered {



    /**
     * Nama header HTTP untuk Request ID (konvensi internal).
     *
     * @description Digunakan sebagai referensi nama header tracing request antar layanan.
     * @note Saat fallback body ditulis, header response yang di-set adalah {@code "X-Request-ID"}.
     */
    private static final String HEADER_NAME_REQUEST_ID = "X-Request-Id";

    /**
     * Mapper Jackson untuk serialisasi/deserialisasi JSON.
     *
     * @description Mengonversi objek {@link RestApiResponse} menjadi byte array JSON
     *              saat fallback error body disuntikkan ke response.
     * @note Instance dibuat manual, bukan di-inject oleh Spring.
     */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Sumber pesan i18n Spring.
     *
     * @description Disiapkan untuk pesan error berbasis locale pada fallback body.
     * @note Belum digunakan; saat ini pesan diambil dari {@link HttpStatus#getReasonPhrase()}.
     */
    private final MessageSource messageSource;

    /**
     * Utility JWT gateway.
     *
     * @description Disiapkan untuk operasi terkait token JWT pada response error.
     * @note Belum digunakan dalam implementasi saat ini.
     */
    private final GatewayJWTUtility gatewayJWTUtility;

    /**
     * Mengembalikan urutan eksekusi filter.
     *
     * @return {@code 0} — filter dieksekusi relatif awal dibanding filter dengan order lebih besar
     * @description Nilai order lebih kecil berarti dieksekusi lebih dulu dalam rantai filter gateway.
     */
    @Override
    public int getOrder() {
        return 0;
    }

    /**
     * Entry point filter gateway.
     *
     * <p>Alur eksekusi:</p>
     * <ol>
     *   <li>Ambil response asli dari exchange</li>
     *   <li>Inisialisasi flag {@code bodyWritten} untuk melacak apakah body sudah ditulis</li>
     *   <li>Log request masuk berisi method, path, dan requestId</li>
     *   <li>Bungkus response dengan {@link ServerHttpResponseDecorator} untuk memantau penulisan body</li>
     *   <li>Lanjutkan ke filter berikutnya dengan response yang sudah didekorasi</li>
     *   <li>Saat response selesai tanpa body pada status error, suntikkan fallback JSON</li>
     * </ol>
     *
     * @param exchange konteks request/response reaktif Spring WebFlux
     * @param chain    rantai filter gateway berikutnya
     * @return {@link Mono} yang menandakan selesainya pemrosesan filter
     * @todo Return {@code chain.filter(exchange.mutate().response(serverHttpResponseDecorator).build())}
     *       agar decorator benar-benar aktif pada response downstream.
     */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpResponse originalResponse = exchange.getResponse();
        AtomicBoolean bodyWritten = new AtomicBoolean(false);

        String requestId = getRequestId(exchange);
        String path = exchange.getRequest().getURI().getPath();

        log.info("[{}] GATEWAY INCOMING REQUEST: {} {}",
                requestId,
                exchange.getRequest().getMethod(),
                path
        );

        /**
         * Decorator response untuk memantau dan menyuntikkan fallback body error.
         *
         * @callback writeWith — dipanggil saat gateway/upstream menulis body;
         *                       menandai {@code bodyWritten = true} agar fallback tidak ditulis ulang
         * @callback setComplete — dipanggil saat response diselesaikan tanpa body;
         *                         mengevaluasi dan menyuntikkan fallback JSON jika diperlukan
         */
        ServerHttpResponseDecorator serverHttpResponseDecorator =
                new ServerHttpResponseDecorator(originalResponse) {

                    /**
                     * Override penulisan body response.
                     *
                     * @param body stream body response dari upstream
                     * @return {@link Mono} penyelesaian penulisan body ke client
                     * @description
                     * <p>Dipanggil setiap kali ada body yang ditulis ke response.
                     * Menandai {@code bodyWritten = true} sebelum meneruskan ke implementasi parent,
                     * sehingga  tidak akan menyuntikkan fallback.</p>
                     */
                    @Override
                    public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                        bodyWritten.set(true);

                        return super.writeWith(body);
                    }

                    /**
                     * Override penyelesaian response.
                     *
                     * @return {@link Mono} penyelesaian response ke client
                     * @description
                     * <p>Dipanggil saat response diselesaikan tanpa pemanggilan {@link #writeWith}.
                     * Alur fallback body:</p>
                     * <ol>
                     *   <li>Ambil {@link HttpStatusCode} dari response</li>
                     *   <li>Resolve ke {@link HttpStatus}</li>
                     *   <li>Evaluasi via {@link EmptyErrorBodyFilter#shouldWriteFallbackErrorBody}</li>
                     *   <li>Bangun {@link RestApiResponse} dengan code, message, dan error map kosong</li>
                     *   <li>Serialisasi ke JSON via {@link ObjectMapper#writeValueAsBytes}</li>
                     *   <li>Set header {@code Content-Type}, {@code Content-Length}, dan {@code X-Request-ID}</li>
                     *   <li>Tulis buffer JSON ke response via {@link #writeWith}</li>
                     *   <li>Jika serialisasi gagal, log error dan lanjutkan {@code super.setComplete()}</li>
                     * </ol>
                     */
                    @Override
                    public Mono<Void> setComplete() {
                        HttpStatusCode statusCode = this.getStatusCode();

                        HttpStatus httpStatus = statusCode != null
                                ? HttpStatus.resolve(statusCode.value()) : null;

                        if(shouldWriteFallbackErrorBody(
                                this,
                                httpStatus,
                                bodyWritten.get())) {

                            String requestId = getRequestId(exchange);

                            /**
                             * Template response standar gateway saat upstream mengembalikan error tanpa body.
                             *
                             * @field restApiResponseHttpCode — kode status HTTP (mis. 404, 500)
                             * @field restApiResponseMessage — reason phrase bawaan {@link HttpStatus}
                             * @field restApiResponseError — map error kosong sebagai placeholder struktur response
                             */
                            RestApiResponse<Object> restApiResponse = RestApiResponse
                                    .builder()
                                    .restApiResponseHttpCode(httpStatus.value())
                                    .restApiResponseMessage(httpStatus.getReasonPhrase())
                                    .restApiResponseError(new HashMap<>())
                                    .build();

                            try {

                                byte[] serverBytesResponse = objectMapper.writeValueAsBytes(restApiResponse);

                                HttpHeaders headers = this.getHeaders();

                                headers.setContentType(MediaType.APPLICATION_JSON);
                                headers.setContentLength(serverBytesResponse.length);
                                headers.set("X-Request-ID", requestId);

                                log.warn("[{}] FALLBACK JSON BODY INJECTED FOR EMPTY ERROR STATUS {}", requestId, httpStatus.value());
                                DataBuffer buffer = this.bufferFactory().wrap(serverBytesResponse);

                                return super.writeWith(Mono.just(buffer));

                            } catch (Exception serverErrorHttpException) {
                                log.error("[{}] FAILED INJECTING FALLBACK JSON BODY",
                                        requestId,
                                        serverErrorHttpException
                                );
                            }

                        }

                        return super.setComplete();
                    }
                };

        return chain.filter(exchange.mutate().response(serverHttpResponseDecorator).build())
                .doOnSuccess(v -> {
                    HttpStatusCode statusCode = serverHttpResponseDecorator.getStatusCode();
                    URI routedUrl = exchange.getAttribute(GATEWAY_REQUEST_URL_ATTR);
                    Route route = exchange.getAttribute(GATEWAY_ROUTE_ATTR);
                    log.info(
                            "[{}] Gateway response: status={}, routeId={}, routedUrl={}",
                            requestId,
                            statusCode != null ? statusCode.value() : "null",
                            route != null ? route.getId() : "null",
                            routedUrl
                    );
                })
                .doOnError(ex -> log.error("[{}] Gateway chain error for path={}", requestId, path, ex));
    }

    /**
     * Menentukan apakah gateway perlu menyuntikkan fallback error body.
     *
     * <p>Fallback ditulis hanya jika <strong>semua</strong> kondisi berikut terpenuhi:</p>
     * <ul>
     *   <li>{@code httpStatus != null} dan termasuk kategori error (4xx/5xx)</li>
     *   <li>{@code bodyWritten == false} — body belum pernah ditulis oleh upstream</li>
     *   <li>{@code Content-Length <= 0} — response dianggap kosong</li>
     * </ul>
     *
     * @param serverHttpResponse response yang sedang dievaluasi
     * @param httpStatus         status HTTP yang sudah di-resolve; {@code null} jika tidak dikenali
     * @param bodyWritten        {@code true} jika {@link ServerHttpResponseDecorator#writeWith} sudah pernah dipanggil
     * @return {@code true} jika perlu menyuntikkan fallback JSON ke response
     * @example
     * {@code shouldWriteFallbackErrorBody(response, NOT_FOUND, false)} → {@code true}
     * {@code shouldWriteFallbackErrorBody(response, OK, false)} → {@code false}
     * {@code shouldWriteFallbackErrorBody(response, INTERNAL_SERVER_ERROR, true)} → {@code false}
     */
    private boolean shouldWriteFallbackErrorBody(
            ServerHttpResponse serverHttpResponse,
            HttpStatus httpStatus,
            boolean bodyWritten
            ) {
        if(httpStatus == null || !httpStatus.isError()) {
            return false;
        }

        if(bodyWritten) {
            return false;
        }

        long contentLength = serverHttpResponse
                .getHeaders()
                .getContentLength();

        return contentLength <= 0;
    }
}
