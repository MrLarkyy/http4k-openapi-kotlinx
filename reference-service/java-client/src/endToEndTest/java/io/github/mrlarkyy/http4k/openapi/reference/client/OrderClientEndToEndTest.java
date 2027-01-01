package io.github.mrlarkyy.http4k.openapi.reference.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class OrderClientEndToEndTest {
    private static final URI SERVICE = URI.create("http://127.0.0.1:8080");

    @BeforeAll
    static void requireTheStack() {
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress(SERVICE.getHost(), SERVICE.getPort()), 2_000);
        } catch (IOException e) {
            fail("Nothing listens on " + SERVICE + ": run `docker compose up` in reference-service", e);
        }
    }

    @Test
    void aPlacedOrderCanBePaid() throws IOException, InterruptedException {
        try (var client = new OrderClient(SERVICE)) {
            var placed = client.placeOrder(newOrder(), key());

            assertEquals(new Money(2500, "EUR"), placed.total());
            assertEquals(placed, client.findOrder(placed.id()));

            var payment = client.payOrder(placed.id(), key());

            assertEquals(OrderStatus.PAID, client.findOrder(placed.id()).status());
            assertEquals(new Money(2500, "EUR"), payment.amount());
            assertEquals(placed.id(), payment.orderId());
            assertEquals(payment.id(), client.findPayment(placed.id()).id());
        }
    }

    @Test
    void cancellingAPaidOrderThrowsTheProblemOfTheService() throws IOException, InterruptedException {
        try (var client = new OrderClient(SERVICE)) {
            var placed = client.placeOrder(newOrder(), key());
            client.payOrder(placed.id(), key());

            var failure = assertThrows(OrderApiException.class, () -> client.cancelOrder(placed.id(), key()));

            assertEquals(409, failure.status());
            assertEquals(409, failure.problem().status());
            assertEquals("Conflict", failure.problem().title());
        }
    }

    private static NewOrder newOrder() {
        var line = new OrderLine("SKU-1", 2, new Money(1250, "EUR"));
        return new NewOrder(UUID.randomUUID().toString(), List.of(line));
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }
}
