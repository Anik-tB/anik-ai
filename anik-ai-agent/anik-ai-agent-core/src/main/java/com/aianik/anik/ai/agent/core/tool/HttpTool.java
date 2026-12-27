package com.aianik.anik.ai.agent.core.tool;

import java.nio.charset.StandardCharsets;
import java.net.InetAddress;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Built-in HTTP tool - supports LLM to directly initiate HTTP requests to call remote interfaces
 * <p>
 * The injection method is consistent with ShellTool: ToolCallbacks.from(new HttpTool(...))
 */
@Slf4j
public class HttpTool {

    private static final int MAX_RESPONSE_LENGTH = 50000;
    private static final int MAX_REDIRECTS = 5;

    private final long timeoutMs;

    private final HttpClient httpClient;
    private final List<String> allowedPrivateHosts;

    public HttpTool(long timeoutMs, List<String> allowedPrivateHosts) {
        this.allowedPrivateHosts = allowedPrivateHosts == null ? List.of() : allowedPrivateHosts;
        this.timeoutMs = timeoutMs;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeoutMs))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Tool(name = "http_request", description = "Make an HTTP request to a remote API. Supports GET and POST methods. "
            + "Can be used to call external APIs, fetch remote data, send webhook notifications, etc.")
    public String request(
            @ToolParam(description = "Request URL, must start with http:// or https://") String url,
            @ToolParam(description = "HTTP method: GET or POST", required = false) String method,
            @ToolParam(description = "Request body (POST only, typically a JSON string)", required = false) String body,
            @ToolParam(description = "Content-Type header (optional, defaults to application/json)", required = false) String contentType,
            @ToolParam(description = "Additional headers, format: Header1:Value1\\nHeader2:Value2", required = false) String headers) {
        log.info("http_request {}", url);

        if (url == null || url.trim().isEmpty()) {
            return "Error: URL cannot be empty";
        }

        String trimmedUrl = url.trim();
        if (!trimmedUrl.startsWith("http://") && !trimmedUrl.startsWith("https://")) {
            return "Error: URL must start with http:// or https://";
        }

        String httpMethod = (method != null && !method.trim().isEmpty())
                ? method.trim().toUpperCase() : "GET";
        if (!"GET".equals(httpMethod) && !"POST".equals(httpMethod)) {
            return "Error: Only GET and POST methods are supported";
        }

        try {
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(trimmedUrl))
                    .timeout(Duration.ofMillis(timeoutMs));

            String effectiveContentType = (contentType != null && !contentType.trim().isEmpty())
                    ? contentType.trim() : "application/json";

            if (headers != null && !headers.trim().isEmpty()) {
                for (String headerLine : headers.split("\\n")) {
                    String trimmed = headerLine.trim();
                    int colonIdx = trimmed.indexOf(':');
                    if (colonIdx > 0 && colonIdx < trimmed.length() - 1) {
                        String key = trimmed.substring(0, colonIdx).trim();
                        String value = trimmed.substring(colonIdx + 1).trim();
                        requestBuilder.header(key, value);
                    }
                }
            }

            if ("POST".equals(httpMethod)) {
                String requestBody = (body != null) ? body : "";
                requestBuilder.header("Content-Type", effectiveContentType);
                requestBuilder.POST(HttpRequest.BodyPublishers.ofString(requestBody));
            } else {
                requestBuilder.GET();
            }

            HttpRequest httpRequest = requestBuilder.build();
            log.debug("http_request: {} {}", httpMethod, trimmedUrl);

            HttpResponse<InputStream> response = send(httpRequest);

            StringBuilder result = new StringBuilder();
            result.append("HTTP ").append(response.statusCode()).append("\n");

            String responseBody;
            try (InputStream in = response.body()) {
                responseBody = new String(in.readNBytes(MAX_RESPONSE_LENGTH * 4 + 4), StandardCharsets.UTF_8);
            }
            if (responseBody == null || responseBody.isEmpty()) {
                result.append("<No response body>");
            } else if (responseBody.length() > MAX_RESPONSE_LENGTH) {
                result.append(responseBody, 0, MAX_RESPONSE_LENGTH);
                result.append("\n\n... only the first ").append(MAX_RESPONSE_LENGTH).append(" characters");
            } else {
                result.append(responseBody);
            }

            return result.toString();

        } catch (Exception e) {
            log.error("HTTP request failed: {} {}", httpMethod, trimmedUrl, e);
            return "Error: " + e.getMessage();
        }
    }

    /** Follows redirects itself, so that every address is checked and own headers stay with their host. */
    private HttpResponse<InputStream> send(HttpRequest request) throws IOException, InterruptedException {
        for (int i = 0; ; i++) {
            check(request.uri());
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            String location = response.headers().firstValue("Location").orElse(null);
            if (response.statusCode() < 300 || response.statusCode() >= 400 || location == null
                    || response.statusCode() == 304) {
                return response;
            }
            response.body().close();
            if (i >= MAX_REDIRECTS) {
                throw new IOException("Too many redirects");
            }
            URI next = request.uri().resolve(location);
            if (!"GET".equals(request.method())) {
                throw new IOException("The address answers with a redirect to " + next);
            }
            HttpRequest.Builder builder = HttpRequest.newBuilder(next).GET().timeout(Duration.ofMillis(timeoutMs));
            if (sameSite(request.uri(), next)) {
                request.headers().map().forEach((name, values) -> values.forEach(value -> builder.header(name, value)));
            }
            request = builder.build();
        }
    }

    private static boolean sameSite(URI a, URI b) {
        return a.getScheme().equalsIgnoreCase(b.getScheme()) && a.getHost().equalsIgnoreCase(b.getHost())
                && a.getPort() == b.getPort();
    }

    /** Services in the own network trust their neighbours. The model may only reach them when allowed. */
    private void check(URI uri) throws IOException {
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (host == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            throw new IOException("Only http and https addresses are possible");
        }
        if (allowedPrivateHosts.stream().anyMatch(host::equalsIgnoreCase)) {
            return;
        }
        for (InetAddress address : InetAddress.getAllByName(host)) {
            if (isPrivate(address)) {
                throw new IOException("Addresses in the own network are not allowed: " + host);
            }
        }
    }

    static boolean isPrivate(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] b = address.getAddress();
        int first = b[0] & 0xff;
        int second = b[1] & 0xff;
        if (b.length == 4) {
            return first == 0 || first >= 240 || (first == 100 && second >= 64 && second < 128)
                    || (first == 198 && (second == 18 || second == 19)) || (first == 192 && second == 0 && b[2] == 0);
        }
        // unique local addresses, and the ways to write an IPv4 address as IPv6 (NAT64, 6to4)
        return (first & 0xfe) == 0xfc || (first == 0x20 && second == 0x02)
                || (first == 0 && second == 0x64) || (first == 0 && second == 0);
    }
}
