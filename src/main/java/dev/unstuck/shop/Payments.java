package dev.unstuck.shop;

import dev.unstuck.service.Service;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Takes the money through the bank. States: asking, taken, refused, not_taken, refunded. */
class Payments extends Service {
    private final HttpClient http = HttpClient.newHttpClient();

    Payments() throws Exception {
        super("payments", 8212);
        listen(List.of("order-placed"), false, (topic, m) -> {
            String id = (String) m.get("order");
            int fresh = change("insert into payments.payments(order_id, amount, card, state) values (?,?,?,'asking') on conflict do nothing", id, m.get("amount"), m.get("card"));
            if (fresh == 1) charge(id); else if (!tell(id)) info("payment for " + id + " is already being handled");
        });
        on("POST", "/admin/resend", (id, b) -> { if (!tell(id)) throw new Refused("nothing to tell about " + id); return Map.of("sent", true); });
        on("POST", "/admin/check", (id, b) -> {
            var r = bank("GET", "/charges/" + id, null);
            boolean taken = ((Number) r.get("taken")).intValue() > 0;
            state(id, taken ? "taken" : "not_taken");
            tell(id);
            return Map.of("taken", taken);
        });
        // Like many tools for staff, these two do what they are told and check nothing.
        on("POST", "/admin/charge-again", (id, b) -> {
            change("update payments.payments set attempts=attempts+1, state='asking' where order_id=?", id);
            charge(id);
            return Map.of("state", state(id));
        });
        on("POST", "/admin/refund", (id, b) -> {
            bank("POST", "/refund/" + id, Map.of());
            state(id, "refunded");
            return Map.of("state", "refunded");
        });
    }

    private void charge(String id) throws Exception {
        var p = row("select * from payments.payments where order_id=?", id);
        info("asking the bank for ₹" + p.get("amount") + " for " + id);
        try {
            var r = bank("POST", "/charge", Map.of("ref", id + "-" + p.get("attempts"), "order", id, "amount", p.get("amount"), "card", p.get("card")));
            state(id, (String) r.get("answer"));
            tell(id);
        } catch (Exception e) { error("the bank did not answer about " + id + ": " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())); }
    }
    private boolean tell(String id) throws Exception {
        var p = row("select * from payments.payments where order_id=?", id);
        if (p == null) return false;
        if (p.get("state").equals("taken")) send("payment-done", id, Map.of("order", id, "amount", p.get("amount")));
        else if (p.get("state").equals("refused")) send("payment-refused", id, Map.of("order", id));
        else return false;
        return true;
    }
    private String state(String id) throws Exception { return (String) row("select state from payments.payments where order_id=?", id).get("state"); }
    private void state(String id, String s) throws Exception {
        change("update payments.payments set state=?, updated_at=now() where order_id=?", s, id);
        info("payment for " + id + " is " + s);
    }
    @SuppressWarnings("unchecked") private Map<String, Object> bank(String method, String path, Object body) throws Exception {
        var r = http.send(HttpRequest.newBuilder(URI.create(settings.getProperty("bank_address") + path))
                .timeout(Duration.ofMillis(Long.parseLong(settings.getProperty("bank_timeout_ms"))))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IllegalStateException("the bank answered " + r.statusCode());
        return JSON.readValue(r.body(), Map.class);
    }
}
