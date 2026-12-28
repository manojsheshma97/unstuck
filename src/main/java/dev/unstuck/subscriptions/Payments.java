package dev.unstuck.subscriptions;

import dev.unstuck.service.Service;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Gets the money through the payment gateway. States: waiting, approved (not collected yet), paid, failed, not_paid, refunded. */
class Payments extends Service {
    private final HttpClient http = HttpClient.newHttpClient();

    Payments() throws Exception {
        super("payments", 8222);
        listen(List.of("subscription-bought"), false, (topic, m) -> {
            String id = (String) m.get("subscription");
            int fresh = change("insert into payments.payments(subscription_id, amount, card, state) values (?,?,?,'waiting') on conflict do nothing", id, m.get("amount"), m.get("card"));
            if (fresh == 1) ask(id); else if (!tell(id)) info("payment for " + id + " is already being handled");
        });
        // The gateway calls this when something happened to a payment. Anybody could call it, so the signature has to fit.
        on("POST", "/webhook", (none, b) -> {
            String id = (String) b.get("ref"), payment = (String) b.get("payment"), happened = (String) b.get("happened");
            var r = REQUEST.get();
            if (!MessageDigest.isEqual(Gateway.sign(settings.getProperty("webhook_secret"), r.text()).getBytes(), String.valueOf(r.signature()).getBytes())) {
                error("refused a message of the gateway about " + id + ": the signature does not fit the webhook_secret");
                throw new Refused("wrong signature");
            }
            info("the gateway says " + payment + " for " + id + " is " + happened);
            record(id, payment, (Integer) b.get("amount"), happened);
            return Map.of("ok", true);
        });
        on("POST", "/admin/resend", (id, b) -> { if (!tell(id)) throw new Refused("nothing to tell about " + id); return Map.of("sent", true); });
        on("GET", "/admin/compare", (id, b) -> {
            String here = state(id), there = there(gateway("GET", "/payments/" + id, null));
            return Map.of("here", here, "gateway", there, "differs", !here.equals(there));
        });
        on("POST", "/admin/check", (id, b) -> {
            check(id);
            return Map.of("state", state(id));
        });
        // Like many tools for staff, these do what they are told and check nothing.
        on("POST", "/admin/collect", (id, b) -> { gateway("POST", "/collect/" + id, Map.of()); check(id); return Map.of("state", state(id)); });
        on("POST", "/admin/ask-again", (id, b) -> {
            change("update payments.payments set tries=tries+1, state='waiting', updated_at=now() where subscription_id=?", id);
            ask(id);
            return Map.of("state", state(id));
        });
        on("POST", "/admin/refund", (id, b) -> { gateway("POST", "/refund/" + id, Map.of("keep", 0)); check(id); return Map.of("state", state(id)); });
        on("POST", "/admin/refund-extra", (id, b) -> { gateway("POST", "/refund/" + id, Map.of("keep", 1)); check(id); return Map.of("state", state(id)); });
    }

    private void ask(String id) throws Exception {
        var p = row("select * from payments.payments where subscription_id=?", id);
        info("asking the gateway for ₹" + p.get("amount") + " for " + id);
        try {
            gateway("POST", "/orders", Map.of("ref", id, "amount", p.get("amount"), "card", p.get("card"), "collect", Boolean.parseBoolean(settings.getProperty("collect_at_once"))));
        } catch (Exception e) { error("the gateway did not answer about " + id + ": " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())); }
    }
    private void record(String id, String payment, int amount, String happened) throws Exception {
        if (List.of("collected", "refunded").contains(happened))
            change("insert into payments.received(payment_id, subscription_id, amount, state) values (?,?,?,?) on conflict (payment_id) do update set state=excluded.state", payment, id, amount, happened);
        held(id);
        String state = state(id);
        if (state == null) { warn("a payment for " + id + ", which nobody bought"); return; }
        if (happened.equals("collected") && state.equals("paid")) { warn("the customer of " + id + " had already paid"); return; }
        if (happened.equals("failed") && !state.equals("waiting")) return;
        state(id, happened.equals("collected") ? "paid" : happened);
        tell(id);
    }
    /** Asks the gateway for everything it knows, and writes that down. */
    private void check(String id) throws Exception {
        var all = gateway("GET", "/payments/" + id, null);
        for (var c : charges(all)) if (List.of("collected", "refunded").contains(c.get("state")))
            change("insert into payments.received(payment_id, subscription_id, amount, state) values (?,?,?,?) on conflict (payment_id) do update set state=excluded.state", c.get("ref"), id, c.get("amount"), c.get("state"));
        held(id);
        String before = state(id), now = there(all);
        if (before.equals(now)) return;
        state(id, now);
        tell(id);
    }
    /** How many payments for it were collected and not given back. */
    private void held(String id) throws Exception {
        change("update payments.payments p set held=(select count(*) from payments.received r where r.subscription_id=p.subscription_id and r.state='collected'), updated_at=now() where subscription_id=?", id);
    }
    @SuppressWarnings("unchecked") private static List<Map<String, Object>> charges(Map<String, Object> all) { return (List<Map<String, Object>>) all.get("charges"); }
    /** What the gateway knows, in the words of this program. */
    private static String there(Map<String, Object> all) {
        var states = charges(all).stream().map(c -> c.get("state")).toList();
        return states.contains("collected") ? "paid" : states.contains("approved") ? "approved" : states.contains("refunded") ? "refunded" : states.contains("failed") ? "failed" : "not_paid";
    }
    private boolean tell(String id) throws Exception {
        var p = row("select * from payments.payments where subscription_id=?", id);
        if (p == null) return false;
        if (p.get("state").equals("paid")) send("payment-collected", id, Map.of("subscription", id, "amount", p.get("amount")));
        else if (p.get("state").equals("failed")) send("payment-failed", id, Map.of("subscription", id));
        else return false;
        return true;
    }
    private String state(String id) throws Exception { var p = row("select state from payments.payments where subscription_id=?", id); return p == null ? null : (String) p.get("state"); }
    private void state(String id, String s) throws Exception {
        change("update payments.payments set state=?, updated_at=now() where subscription_id=?", s, id);
        info("payment for " + id + " is " + s);
    }
    @SuppressWarnings("unchecked") private Map<String, Object> gateway(String method, String path, Object body) throws Exception {
        var r = http.send(HttpRequest.newBuilder(URI.create(settings.getProperty("gateway_address") + path)).timeout(Duration.ofSeconds(2))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IllegalStateException("the gateway answered " + r.statusCode() + " " + r.body());
        return JSON.readValue(r.body(), Map.class);
    }
}
