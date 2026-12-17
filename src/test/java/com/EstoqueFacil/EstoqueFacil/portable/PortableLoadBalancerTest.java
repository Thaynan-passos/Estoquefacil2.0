package com.EstoqueFacil.EstoqueFacil.portable;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PortableLoadBalancerTest {

    @TempDir
    Path tempDir;

    private HttpServer backend1;
    private HttpServer backend2;
    private PortableLoadBalancer lb;
    private HttpClient client;

    private final AtomicInteger b1Hits = new AtomicInteger(0);
    private final AtomicInteger b2Hits = new AtomicInteger(0);
    private volatile int b1PostStatus = 201;

    @BeforeEach
    void setUp() throws IOException {
        Path frontendDir = tempDir.resolve("frontend");
        Files.createDirectories(frontendDir);
        Files.writeString(frontendDir.resolve("index.html"), "<html><body>EstoqueFacil</body></html>");
        Files.writeString(frontendDir.resolve("app.js"), "console.log('ok');");
        Files.writeString(tempDir.resolve("secret.txt"), "top-secret");

        backend1 = createMockBackend("B1", b1Hits);
        backend2 = createMockBackend("B2", b2Hits);

        String url1 = "http://127.0.0.1:" + backend1.getAddress().getPort();
        String url2 = "http://127.0.0.1:" + backend2.getAddress().getPort();

        lb = new PortableLoadBalancer("127.0.0.1", 0, frontendDir, List.of(url1, url2), "PORTABLE-LB");
        lb.start();

        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void tearDown() {
        if (lb != null) lb.stop();
        if (backend1 != null) backend1.stop(0);
        if (backend2 != null) backend2.stop(0);
    }

    private HttpServer createMockBackend(String name, AtomicInteger counter) throws IOException {
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/", ex -> {
            counter.incrementAndGet();
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if ("POST".equals(method) && "B1".equals(name) && b1PostStatus >= 500) {
                byte[] err = "{\"error\":\"TEMP\"}".getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", "application/json");
                ex.sendResponseHeaders(b1PostStatus, err.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(err);
                }
                return;
            }
            String body = String.format("{\"node\":\"%s\",\"path\":\"%s\",\"method\":\"%s\"}", name, path, method);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders("POST".equals(method) ? 201 : 200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        });
        srv.start();
        return srv;
    }

    private URI lbUri(String path) {
        return URI.create("http://127.0.0.1:" + lb.getPort() + path);
    }

    @Test
    void servesHealthAndDynamicConfigAndStaticFrontend() throws Exception {
        HttpResponse<String> lbHealth = client.send(
                HttpRequest.newBuilder(lbUri("/lb-health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, lbHealth.statusCode());
        assertTrue(lbHealth.body().contains("\"status\":\"UP\""));
        assertTrue(lbHealth.body().contains("\"service\":\"portable-lb\""));

        HttpResponse<String> index = client.send(
                HttpRequest.newBuilder(lbUri("/")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, index.statusCode());
        assertTrue(index.headers().firstValue("Content-Type").orElse("").contains("text/html"));
        assertTrue(index.body().contains("EstoqueFacil"));

        HttpResponse<String> cfg = client.send(
                HttpRequest.newBuilder(lbUri("/config.json")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, cfg.statusCode());
        assertTrue(cfg.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        assertTrue(cfg.body().contains("\"id\":\"PORTABLE-LB\""));
        assertTrue(cfg.body().contains("\"url\":\"/\""));

        HttpResponse<String> traversal = client.send(
                HttpRequest.newBuilder(lbUri("/../secret.txt")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue(traversal.statusCode() == 403 || traversal.statusCode() == 404);
    }

    @Test
    void balancesApiActuatorAndInternalAcrossBackends() throws Exception {
        Set<String> upstreams = new HashSet<>();
        for (int i = 0; i < 6; i++) {
            HttpResponse<String> resp = client.send(
                    HttpRequest.newBuilder(lbUri("/api/cluster/health")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, resp.statusCode());
            upstreams.add(resp.headers().firstValue("X-Upstream-Addr").orElse(""));
        }
        assertEquals(2, upstreams.size());
        assertTrue(b1Hits.get() > 0 && b2Hits.get() > 0);

        HttpResponse<String> act = client.send(
                HttpRequest.newBuilder(lbUri("/actuator/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, act.statusCode());
        assertTrue(act.body().contains("/actuator/health"));

        HttpResponse<String> internal = client.send(
                HttpRequest.newBuilder(lbUri("/internal/ping")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, internal.statusCode());
        assertTrue(internal.body().contains("/internal/ping"));
    }

    @Test
    void failsOverIdempotentGetWhenBackendStops() throws Exception {
        backend1.stop(0);
        backend1 = null;

        for (int i = 0; i < 3; i++) {
            HttpResponse<String> resp = client.send(
                    HttpRequest.newBuilder(lbUri("/api/v1/produtos")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, resp.statusCode());
            assertTrue(resp.body().contains("\"node\":\"B2\""));
        }
    }

    @Test
    void doesNotRetryNonIdempotentPostOn503() throws Exception {
        b1PostStatus = 503;

        // Garante ao menos uma tentativa acertando B1 primeiro (testa ambas as ordens possíveis de RR)
        boolean saw503WithoutDuplicate = false;
        for (int i = 0; i < 4; i++) {
            int b2Before = b2Hits.get();
            HttpResponse<String> resp = client.send(
                    HttpRequest.newBuilder(lbUri("/api/v1/produtos"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"nome\":\"Item\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 503) {
                // Não deve ter reencaminhado o mesmo POST para B2
                assertEquals(b2Before, b2Hits.get());
                saw503WithoutDuplicate = true;
                break;
            }
        }
        assertTrue(saw503WithoutDuplicate);
    }
}
