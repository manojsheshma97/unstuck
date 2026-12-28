package dev.unstuck.subscriptions;

import dev.unstuck.service.Service;
import java.util.List;
import java.util.Map;

/** Opens the plan a customer paid for. It keeps trying a message until it works, so one bad message holds up all that follow. */
class Access extends Service {
    Access() throws Exception {
        super("access", 8223);
        listen(List.of("payment-collected"), true, (topic, m) -> {
            String id = (String) m.get("subscription");
            var s = row("select plan, amount from checkout.subscriptions where id=?", id);
            if (s == null) { warn("payment for unknown subscription " + id); return; }
            var there = row("select state from access.opened where subscription_id=?", id);
            if (there != null && there.get("state").equals("open")) { info("access for " + id + " was already open"); return; }
            if (!s.get("amount").equals(m.get("amount"))) { warn("subscription " + id + " costs ₹" + s.get("amount") + " but ₹" + m.get("amount") + " was paid, so access is not opened"); return; }
            if (there == null) change("insert into access.opened(subscription_id, plan, state) values (?,?,'waiting')", id, s.get("plan"));
            open(id, (String) s.get("plan"));
        });
        on("POST", "/admin/resend", (id, b) -> {
            if (row("select 1 from access.opened where subscription_id=? and state='open'", id) == null) throw new Refused("access for " + id + " is not open");
            send("access-opened", id, Map.of("subscription", id));
            return Map.of("sent", true);
        });
        on("POST", "/admin/skip", (id, b) -> skipStuck());
    }
    private void open(String id, String plan) throws Exception {
        if (change("update access.opened o set state='open', until=now() + make_interval(days => p.days), updated_at=now() from access.plans p where p.name=? and o.subscription_id=?", plan, id) == 0) {
            warn("no plan " + plan + " in the list of plans, access for " + id + " waits");
            return;
        }
        info("access for " + id + " is open");
        send("access-opened", id, Map.of("subscription", id));
    }
}
