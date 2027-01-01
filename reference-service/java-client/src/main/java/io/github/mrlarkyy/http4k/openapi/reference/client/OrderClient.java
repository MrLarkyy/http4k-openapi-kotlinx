package io.github.mrlarkyy.http4k.openapi.reference.client;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls the API of the reference order service.
 *
 * <p>Every method throws {@link OrderApiException} when the service answers with an error, and {@link IOException} when
 * it cannot be reached, does not answer in time or answers a success with a body that is not the expected JSON. An order
 * id that is empty, {@code .} or {@code ..} is refused with an {@link IllegalArgumentException}. Each POST takes an
 * idempotency key of the caller: repeating a request with the same key runs it once.
 */
public final class OrderClient implements AutoCloseable {
    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final String baseUri;
    private final Duration requestTimeout;
    private final HttpClient http;
    private final JsonMapper json = JsonMapper.builder().build();

    /** A client of the service at {@code baseUri} that connects within 5 seconds and waits 30 for an answer. */
    public OrderClient(URI baseUri) {
        this(baseUri, DEFAULT_CONNECT_TIMEOUT, DEFAULT_REQUEST_TIMEOUT);
    }

    /** A client of the service at {@code baseUri} with its own timeouts. */
    public OrderClient(URI baseUri, Duration connectTimeout, Duration requestTimeout) {
        this.baseUri = baseUri.toString().replaceAll("/+$", "");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build();
    }

    /** Places a new order. */
    public Order placeOrder(NewOrder order, String idempotencyKey) throws IOException, InterruptedException {
        var body = HttpRequest.BodyPublishers.ofString(json.writeValueAsString(order));
        var request = request("/orders")
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", idempotencyKey)
                .POST(body);
        return send(request, Order.class);
    }

    /** Reads an order. */
    public Order findOrder(String orderId) throws IOException, InterruptedException {
        return send(request(orderPath(orderId)).GET(), Order.class);
    }

    /** Cancels an order that is not yet paid. */
    public Order cancelOrder(String orderId, String idempotencyKey) throws IOException, InterruptedException {
        return send(post(orderPath(orderId) + "/cancellation", idempotencyKey), Order.class);
    }

    /** Captures the total of a placed order. */
    public Payment payOrder(String orderId, String idempotencyKey) throws IOException, InterruptedException {
        return send(post(orderPath(orderId) + "/payment", idempotencyKey), Payment.class);
    }

    /** Reads the payment of a paid order. */
    public Payment findPayment(String orderId) throws IOException, InterruptedException {
        return send(request(orderPath(orderId) + "/payment").GET(), Payment.class);
    }

    @Override
    public void close() {
        http.close();
    }

    private static String orderPath(String orderId) {
        // Encoding keeps an identifier within one path segment. It leaves dots, so the segments a server or proxy
        // resolves away are refused.
        if (orderId.isEmpty() || orderId.equals(".") || orderId.equals("..")) {
            throw new IllegalArgumentException("Not an order id: \"" + orderId + "\"");
        }
        return "/orders/" + URLEncoder.encode(orderId, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(baseUri + path)).timeout(requestTimeout);
    }

    private HttpRequest.Builder post(String path, String idempotencyKey) {
        return request(path)
                .header("Idempotency-Key", idempotencyKey)
                .POST(HttpRequest.BodyPublishers.noBody());
    }

    private <T> T send(HttpRequest.Builder builder, Class<T> type) throws IOException, InterruptedException {
        var request = builder.build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        int status = response.statusCode();
        var call = request.method() + " " + request.uri().getPath();
        if (status < 200 || status >= 300) {
            throw new OrderApiException(call, status, problem(response));
        }
        var unreadable = call + " answered " + status + " with a body that is not the expected JSON";
        try {
            T result = json.readValue(response.body(), type);
            if (result == null) {
                throw new IOException(unreadable);
            }
            return result;
        } catch (JacksonException e) {
            throw new IOException(unreadable, e);
        }
    }

    // A proxy or a crash can answer with anything, which must not hide the status behind a parse error.
    private Problem problem(HttpResponse<String> response) {
        int status = response.statusCode();
        var generic = new Problem("about:blank", "HTTP " + status, status, null);
        var contentType = response.headers().firstValue("content-type").orElse("");
        if (!contentType.startsWith("application/problem+json")) {
            return generic;
        }
        try {
            var problem = json.readValue(response.body(), Problem.class);
            return problem == null ? generic : problem;
        } catch (JacksonException e) {
            return generic;
        }
    }
}
