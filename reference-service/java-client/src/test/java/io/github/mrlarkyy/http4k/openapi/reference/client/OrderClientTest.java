package io.github.mrlarkyy.http4k.openapi.reference.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OrderClientTest {
    @ParameterizedTest
    @ValueSource(strings = {"", ".", ".."})
    void anIdThatWouldCallAnotherResourceIsRefused(String orderId) {
        // Nothing listens there: a request that got out would fail with an IOException instead.
        try (var client = new OrderClient(URI.create("http://127.0.0.1:1"))) {
            assertThrows(IllegalArgumentException.class, () -> client.findOrder(orderId));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"<html>maintenance</html>", "", "null"})
    void aSuccessWithoutTheExpectedJsonThrowsAnIoExceptionNamingTheCall(String body) throws IOException {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, bytes.length == 0 ? -1 : bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        try (var client = new OrderClient(uri)) {
            var failure = assertThrows(IOException.class, () -> client.findOrder("42"));

            assertEquals("GET /orders/42 answered 200 with a body that is not the expected JSON", failure.getMessage());
        } finally {
            server.stop(0);
        }
    }
}
