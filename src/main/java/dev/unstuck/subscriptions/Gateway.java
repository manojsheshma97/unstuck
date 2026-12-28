package dev.unstuck.subscriptions;

import dev.unstuck.service.Service;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Stands in for a payment gateway, which is another company. The customer pays there, and the gateway calls back with a signed message.
 * When nobody takes the message it tries again a few times and then gives up. States: approved, collected, failed, refunded.
 */
class Gateway extends Service {
    private static final int[] TRIES = {0, 1500, 3000};
    private final HttpClient http = HttpClient.newHttpClient();
    private volatile boolean silent, late;

    Gateway() throws Exception {
        super("gateway", 8224);
        // silent: its messages get lost. late: the customer's bank approves so late that the money is not collected by itself.
        on("POST", "/mode", (id, b) -> { silent = Boolean.TRUE.equals(b.get("silent")); late = Boolean.TRUE.equals(b.get("late")); return Map.of("ok", true); });
        on("POST", "/orders", (id, b) -> { pay((String) b.get("ref"), (Integer) b.get("amount"), "good".equals(b.get("card")), Boolean.TRUE.equals(b.get("collect")) && !late); return Map.of("ok", true); });
        on("GET", "/payments", (id, b) -> {
            var all = rows("select id as ref, amount, state from gateway.payments where ref=? order by at, id", id);
            return Map.of("order", id, "taken", all.stream().filter(p -> p.get("state").equals("collected")).count(), "approved", all.stream().filter(p -> p.get("state").equals("approved")).count(), "charges", all);
        });
        on("POST", "/collect", (id, b) -> Map.of("collected", change("update gateway.payments set state='collected' where ref=? and state='approved'", id)));
        on("POST", "/refund", (id, b) -> Map.of("refunded", change("update gateway.payments set state='refunded' where id in (select id from gateway.payments where ref=? and state='collected' order by at, id offset ?)", id, b.get("keep"))));
    }
    private void pay(String ref, int amount, boolean good, boolean collect) throws Exception {
        String payment = "pay_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12), state = !good ? "failed" : collect ? "collected" : "approved";
        change("insert into gateway.payments(id, ref, amount, state) values (?,?,?,?)", payment, ref, amount, state);
        String text = JSON.writeValueAsString(Map.of("ref", ref, "payment", payment, "amount", amount, "happened", state));
        boolean lost = silent;
        Thread.ofVirtual().start(() -> { if (!lost) call(text); });
    }
    private void call(String text) {
        for (int wait : TRIES) try {
            Thread.sleep(wait);
            var r = http.send(HttpRequest.newBuilder(URI.create("http://localhost:8222/webhook")).header("X-Signature", sign("whsec_shared", text)).timeout(Duration.ofSeconds(2))
                    .POST(HttpRequest.BodyPublishers.ofString(text)).build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() == 200) return;
        } catch (Exception e) { /* tried again */ }
    }
    static String sign(String secret, String text) throws Exception {
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
    }
}
