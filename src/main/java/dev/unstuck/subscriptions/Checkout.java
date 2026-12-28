package dev.unstuck.subscriptions;

import dev.unstuck.service.Service;
import java.util.List;
import java.util.Map;

/** Sells subscriptions and keeps their state: new, active, or cancelled. */
class Checkout extends Service {
    Checkout() throws Exception {
        super("checkout", 8221);
        on("POST", "/buy", (id, b) -> {
            String number = "S" + row("select nextval('checkout.numbers') n").get("n");
            change("insert into checkout.subscriptions(id, plan, amount, note, state) values (?,?,?,?,'new')", number, b.get("plan"), b.get("amount"), b.get("note"));
            info("subscription " + number + " bought, plan " + b.get("plan") + ", ₹" + b.get("amount") + (b.get("note") == null ? "" : ", customer's note: " + b.get("note")));
            send("subscription-bought", number, Map.of("subscription", number, "amount", b.get("amount"), "card", b.getOrDefault("card", "good")));
            return Map.of("subscription", number);
        });
        on("POST", "/admin/resend", (id, b) -> {
            var s = row("select * from checkout.subscriptions where id=?", id);
            if (s == null || !s.get("state").equals("new")) throw new Refused("nothing to tell about " + id);
            send("subscription-bought", id, Map.of("subscription", id, "amount", s.get("amount"), "card", "good"));
            return Map.of("sent", true);
        });
        listen(List.of("access-opened", "payment-failed"), false, (topic, m) -> {
            String id = (String) m.get("subscription");
            var s = row("select * from checkout.subscriptions where id=?", id);
            if (s == null) { warn(topic + " for unknown subscription " + id); return; }
            if (!s.get("state").equals("new")) { info(topic + " for " + id + " ignored, it is already " + s.get("state")); return; }
            String state = topic.equals("access-opened") ? "active" : "cancelled";
            change("update checkout.subscriptions set state=?, updated_at=now() where id=?", state, id);
            info("subscription " + id + " is " + state);
        });
    }
}
