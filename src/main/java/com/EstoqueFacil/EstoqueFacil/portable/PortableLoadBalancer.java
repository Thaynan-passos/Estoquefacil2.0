package com.EstoqueFacil.EstoqueFacil.portable;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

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
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Load Balancer HTTP reverso e servidor de arquivos estáticos em Java puro (JDK 21+),
 * projetado para execução 100% portátil sem Docker, Nginx, Python ou privilégios de administrador.
 */
public class PortableLoadBalancer {

    private static final int MAX_FAILS = 3;
    private static final long FAIL_TIMEOUT_MS = 15_000L;

    private static final Set<String> RESTRICTED_REQ_HEADERS = Set.of(
            "host", "connection", "content-length", "transfer-encoding", "keep-alive",
            "upgrade", "expect", "te", "trailer", "proxy-connection", "proxy-authorization", "http2-settings"
    );

    private static final Set<String> HOP_BY_HOP_RESP_HEADERS = Set.of(
            "connection", "transfer-encoding", "keep-alive", "content-length",
            "upgrade", "te", "trailers", "proxy-authenticate", "proxy-authorization"
    );

    private static final Set<String> IDEMPOTENT_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private static final Map<String, String> MIME_TYPES = Map.ofEntries(
            Map.entry(".html", "text/html; charset=utf-8"),
            Map.entry(".htm", "text/html; charset=utf-8"),
            Map.entry(".css", "text/css; charset=utf-8"),
            Map.entry(".js", "application/javascript; charset=utf-8"),
            Map.entry(".mjs", "application/javascript; charset=utf-8"),
            Map.entry(".json", "application/json; charset=utf-8"),
            Map.entry(".png", "image/png"),
            Map.entry(".jpg", "image/jpeg"),
            Map.entry(".jpeg", "image/jpeg"),
            Map.entry(".svg", "image/svg+xml"),
            Map.entry(".ico", "image/x-icon"),
            Map.entry(".txt", "text/plain; charset=utf-8")
    );

    private final String bindHost;
    private final int port;
    private final Path frontendRoot;
    private final List<BackendNode> backends;
    private final String nodeLabel;
    private final HttpClient httpClient;
    private final AtomicInteger rrCounter = new AtomicInteger(0);

    private HttpServer server;
    private ExecutorService executor;

    public PortableLoadBalancer(
            String bindHost,
            int port,
            Path frontendDir,
            List<String> backendUrls,
            String nodeLabel
    ) {
        this.bindHost = (bindHost == null || bindHost.isBlank()) ? "0.0.0.0" : bindHost.trim();
        this.port = port;
        this.frontendRoot = frontendDir.toAbsolutePath().normalize();
        this.nodeLabel = (nodeLabel == null || nodeLabel.isBlank()) ? "PORTABLE-LB" : nodeLabel.trim();

        List<BackendNode> nodes = new ArrayList<>();
        for (String raw : backendUrls) {
            String trimmed = raw == null ? "" : raw.trim().replaceAll("/+$", "");
            if (!trimmed.isEmpty()) {
                nodes.add(new BackendNode(URI.create(trimmed)));
            }
        }
        if (nodes.isEmpty()) {
            throw new IllegalArgumentException("Ao menos um backend deve ser informado.");
        }
        this.backends = List.copyOf(nodes);

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public static boolean isRequested(String[] args) {
        if (args == null) {
            return false;
        }
        for (String arg : args) {
            if ("--portable-lb".equals(arg)
                    || (arg != null && (arg.startsWith("--portable-lb=") || arg.startsWith("--portable-wait=")))) {
                return true;
            }
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        String waitUrl = findArg(args, "--portable-wait", null);
        if (waitUrl != null) {
            int timeoutSec = Integer.parseInt(findArg(args, "--timeout", "90"));
            boolean ok = waitForHttpOk(waitUrl, timeoutSec);
            System.exit(ok ? 0 : 1);
            return;
        }

        String bind = findArg(args, "--bind", "0.0.0.0");
        int port = Integer.parseInt(findArg(args, "--port", "8080"));
        Path frontendDir = Path.of(findArg(args, "--frontend", "./frontend"));
        String backendsArg = findArg(args, "--backends", "http://127.0.0.1:8081,http://127.0.0.1:8082");
        String label = findArg(args, "--node-label", "PORTABLE-LB");

        List<String> backendUrls = Arrays.stream(backendsArg.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();

        PortableLoadBalancer lb = new PortableLoadBalancer(bind, port, frontendDir, backendUrls, label);
        lb.start();

        CountDownLatch latch = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            lb.stop();
            latch.countDown();
        }, "portable-lb-shutdown"));

        System.out.printf("[PortableLB] Escutando em http://%s:%d -> backends %s (frontend=%s)%n",
                bind, lb.getPort(), backendUrls, lb.frontendRoot);
        latch.await();
    }

    public void start() throws IOException {
        executor = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress(bindHost, port), 128);
        server.setExecutor(executor);
        server.createContext("/api/", this::handleProxy);
        server.createContext("/actuator/", this::handleProxy);
        server.createContext("/internal/", this::handleProxy);
        server.createContext("/", this::handleRoot);
        server.start();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    public int getPort() {
        return server != null ? server.getAddress().getPort() : port;
    }

    private void handleRoot(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if ("/api".equals(path) || "/actuator".equals(path) || "/internal".equals(path)) {
            handleProxy(exchange);
            return;
        }

        if ("/lb-health".equals(path)) {
            StringBuilder backendsJson = new StringBuilder("[");
            long now = System.currentTimeMillis();
            for (int i = 0; i < backends.size(); i++) {
                BackendNode node = backends.get(i);
                if (i > 0) backendsJson.append(',');
                backendsJson.append(String.format(
                        "{\"url\":\"%s\",\"healthy\":%s,\"activeConnections\":%d}",
                        escapeJson(node.baseUri.toString()),
                        node.isHealthy(now),
                        node.activeConnections.get()
                ));
            }
            backendsJson.append(']');
            String payload = String.format("{\"status\":\"UP\",\"service\":\"portable-lb\",\"backends\":%s}", backendsJson);
            sendJson(exchange, 200, payload);
            return;
        }

        if ("/config.json".equals(path)) {
            exchange.getResponseHeaders().set("Cache-Control", "no-store, no-cache, must-revalidate");
            String payload = String.format(
                    "{\"nodes\":[{\"id\":\"%s\",\"url\":\"/\"}],\"healthIntervalMs\":3000,\"requestTimeoutMs\":5000}",
                    escapeJson(nodeLabel)
            );
            sendJson(exchange, 200, payload);
            return;
        }

        serveStatic(exchange, path);
    }

    private void serveStatic(HttpExchange exchange, String rawPath) throws IOException {
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        if (!"GET".equals(method) && !"HEAD".equals(method)) {
            sendJson(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
            return;
        }

        String rel = (rawPath == null || "/".equals(rawPath)) ? "index.html" : rawPath.replaceFirst("^/+", "");
        if (rel.contains("..")) {
            sendJson(exchange, 403, "{\"error\":\"FORBIDDEN\"}");
            return;
        }

        Path candidate = frontendRoot.resolve(rel).normalize();
        if (!candidate.startsWith(frontendRoot)) {
            sendJson(exchange, 403, "{\"error\":\"FORBIDDEN\"}");
            return;
        }

        if (!Files.exists(candidate) || Files.isDirectory(candidate)) {
            // Fallback SPA apenas para rotas sem extensão
            String lastSegment = candidate.getFileName() == null ? "" : candidate.getFileName().toString();
            if (!lastSegment.contains(".")) {
                candidate = frontendRoot.resolve("index.html").normalize();
            }
        }

        if (!Files.exists(candidate) || Files.isDirectory(candidate)) {
            sendJson(exchange, 404, "{\"error\":\"NOT_FOUND\"}");
            return;
        }

        String name = candidate.getFileName().toString().toLowerCase(Locale.ROOT);
        String contentType = "application/octet-stream";
        int dotIdx = name.lastIndexOf('.');
        if (dotIdx >= 0) {
            contentType = MIME_TYPES.getOrDefault(name.substring(dotIdx), "application/octet-stream");
        }

        if ("config.js".equals(name)) {
            exchange.getResponseHeaders().set("Cache-Control", "no-store, no-cache, must-revalidate");
        }
        exchange.getResponseHeaders().set("Content-Type", contentType);

        if ("HEAD".equals(method)) {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
            return;
        }

        byte[] bytes = Files.readAllBytes(candidate);
        exchange.sendResponseHeaders(200, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        } else {
            exchange.close();
        }
    }

    private void handleProxy(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        boolean idempotent = IDEMPOTENT_METHODS.contains(method);
        byte[] reqBody = exchange.getRequestBody().readAllBytes();

        String rawUri = exchange.getRequestURI().getRawPath();
        String rawQuery = exchange.getRequestURI().getRawQuery();
        String pathAndQuery = rawQuery == null ? rawUri : rawUri + "?" + rawQuery;

        List<BackendNode> candidates = selectCandidates();
        IOException lastIo = null;

        for (int i = 0; i < candidates.size(); i++) {
            BackendNode node = candidates.get(i);
            boolean hasMore = (i + 1) < candidates.size();
            node.activeConnections.incrementAndGet();
            try {
                URI targetUri = URI.create(node.baseUri.toString() + pathAndQuery);
                HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(targetUri)
                        .timeout(Duration.ofSeconds(30))
                        .method(method, reqBody.length == 0
                                ? HttpRequest.BodyPublishers.noBody()
                                : HttpRequest.BodyPublishers.ofByteArray(reqBody));

                copyRequestHeaders(exchange, reqBuilder);

                HttpResponse<byte[]> resp = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofByteArray());
                int status = resp.statusCode();

                if ((status == 502 || status == 503 || status == 504)) {
                    node.markFailure();
                    if (idempotent && hasMore) {
                        continue;
                    }
                } else {
                    node.markSuccess();
                }

                writeProxyResponse(exchange, node, resp);
                return;
            } catch (IOException ex) {
                node.markFailure();
                lastIo = ex;
                if (!idempotent || !hasMore) {
                    break;
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                node.markFailure();
                lastIo = new IOException("Requisição interrompida ao encaminhar para backend.", ex);
                break;
            } finally {
                node.activeConnections.decrementAndGet();
            }
        }

        String msg = lastIo == null ? "Nenhum backend disponível." : lastIo.getMessage();
        sendJson(exchange, 502, String.format(
                "{\"error\":\"BAD_GATEWAY\",\"message\":\"Falha ao comunicar com os backends: %s\"}",
                escapeJson(msg == null ? "erro de rede" : msg)
        ));
    }

    private List<BackendNode> selectCandidates() {
        long now = System.currentTimeMillis();
        List<BackendNode> healthy = new ArrayList<>();
        for (BackendNode node : backends) {
            if (node.isHealthy(now)) {
                healthy.add(node);
            }
        }
        List<BackendNode> pool = healthy.isEmpty() ? new ArrayList<>(backends) : healthy;
        int offset = Math.floorMod(rrCounter.getAndIncrement(), pool.size());
        if (offset > 0) {
            List<BackendNode> rotated = new ArrayList<>(pool.size());
            rotated.addAll(pool.subList(offset, pool.size()));
            rotated.addAll(pool.subList(0, offset));
            pool = rotated;
        }
        pool.sort(Comparator.comparingInt(n -> n.activeConnections.get()));
        return pool;
    }

    private void copyRequestHeaders(HttpExchange exchange, HttpRequest.Builder builder) {
        String originalHost = null;
        for (Map.Entry<String, List<String>> entry : exchange.getRequestHeaders().entrySet()) {
            String key = entry.getKey();
            if (key == null) continue;
            String lower = key.toLowerCase(Locale.ROOT);
            if ("host".equals(lower) && !entry.getValue().isEmpty()) {
                originalHost = entry.getValue().get(0);
            }
            if (RESTRICTED_REQ_HEADERS.contains(lower)) {
                continue;
            }
            for (String val : entry.getValue()) {
                if (val != null) {
                    builder.header(key, val);
                }
            }
        }
        if (exchange.getRemoteAddress() != null && exchange.getRemoteAddress().getAddress() != null) {
            String ip = exchange.getRemoteAddress().getAddress().getHostAddress();
            builder.header("X-Real-IP", ip);
            builder.header("X-Forwarded-For", ip);
        }
        builder.header("X-Forwarded-Proto", "http");
        if (originalHost != null && !originalHost.isBlank()) {
            builder.header("X-Forwarded-Host", originalHost);
        }
    }

    private void writeProxyResponse(HttpExchange exchange, BackendNode node, HttpResponse<byte[]> resp) throws IOException {
        Headers respHeaders = exchange.getResponseHeaders();
        for (Map.Entry<String, List<String>> entry : resp.headers().map().entrySet()) {
            String key = entry.getKey();
            if (key == null || key.startsWith(":")) continue;
            if (HOP_BY_HOP_RESP_HEADERS.contains(key.toLowerCase(Locale.ROOT))) {
                continue;
            }
            for (String val : entry.getValue()) {
                respHeaders.add(key, val);
            }
        }
        respHeaders.set("X-Upstream-Addr", node.addressLabel);

        byte[] body = resp.body();
        int len = (body == null) ? 0 : body.length;
        exchange.sendResponseHeaders(resp.statusCode(), len == 0 ? -1 : len);
        if (len > 0) {
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        } else {
            exchange.close();
        }
    }

    private void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static boolean waitForHttpOk(String url, int timeoutSec) {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
        long deadline = System.currentTimeMillis() + (Math.max(1, timeoutSec) * 1000L);
        URI target = URI.create(url);
        while (System.currentTimeMillis() < deadline) {
            try {
                HttpRequest req = HttpRequest.newBuilder(target)
                        .timeout(Duration.ofSeconds(2))
                        .GET()
                        .build();
                HttpResponse<Void> resp = client.send(req, HttpResponse.BodyHandlers.discarding());
                if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                    return true;
                }
            } catch (Exception ignored) {
                // aguarda próxima tentativa
            }
            try {
                Thread.sleep(1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    private static String findArg(String[] args, String prefix, String defaultValue) {
        String eqPrefix = prefix + "=";
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg == null) continue;
            if (arg.startsWith(eqPrefix)) {
                return arg.substring(eqPrefix.length());
            }
            if (arg.equals(prefix) && (i + 1) < args.length) {
                return args[i + 1];
            }
        }
        return defaultValue;
    }

    private static String escapeJson(String val) {
        return val
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", " ")
                .replace("\n", " ");
    }

    private static final class BackendNode {
        final URI baseUri;
        final String addressLabel;
        final AtomicInteger activeConnections = new AtomicInteger(0);
        volatile int consecutiveFailures = 0;
        volatile long openUntilEpochMs = 0L;

        BackendNode(URI baseUri) {
            this.baseUri = baseUri;
            int port = baseUri.getPort();
            if (port <= 0) {
                port = "https".equalsIgnoreCase(baseUri.getScheme()) ? 443 : 80;
            }
            this.addressLabel = baseUri.getHost() + ":" + port;
        }

        boolean isHealthy(long nowEpochMs) {
            return openUntilEpochMs <= nowEpochMs;
        }

        synchronized void markSuccess() {
            consecutiveFailures = 0;
            openUntilEpochMs = 0L;
        }

        synchronized void markFailure() {
            consecutiveFailures++;
            if (consecutiveFailures >= MAX_FAILS) {
                openUntilEpochMs = System.currentTimeMillis() + FAIL_TIMEOUT_MS;
                consecutiveFailures = 0;
            }
        }
    }
}
