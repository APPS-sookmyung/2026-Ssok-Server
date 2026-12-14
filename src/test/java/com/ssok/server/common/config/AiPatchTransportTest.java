package com.ssok.server.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssok.server.domain.ai.client.AiServerClient;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class AiPatchTransportTest {
    @Test void configuredClientCanSendPatchOverRealHttp() throws Exception {
        var method = new AtomicReference<String>();
        var body = new AtomicReference<String>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/ai/bookmarks/123", exchange -> {
            method.set(exchange.getRequestMethod());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        try {
            var properties = new AiServerProperties("http://127.0.0.1:" + server.getAddress().getPort(),
                    "http://spring", Duration.ofSeconds(3), Duration.ofSeconds(3), "test", Duration.ofMinutes(10));
            new AiServerClient(new AiServerConfig().aiRestClient(RestClient.builder(), properties)).updateVectorSpace(123L, 9L);
            assertThat(method.get()).isEqualTo("PATCH");
            assertThat(body.get()).contains("\"space_id\":9");
        } finally { server.stop(0); }
    }
}
