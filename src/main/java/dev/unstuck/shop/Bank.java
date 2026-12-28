package dev.unstuck.shop;

import dev.unstuck.service.Service;
import java.util.Map;

/** Stands in for a bank, which is another company. It can answer late or not at all, like a real one. */
class Bank extends Service {
    private volatile long wait;
    private volatile boolean closed;

    Bank() throws Exception {
        super("bank", 8214);
        on("POST", "/mode", (id, b) -> { wait = ((Number) b.getOrDefault("wait", 0)).longValue(); closed = Boolean.TRUE.equals(b.get("closed")); return Map.of("ok", true); });
        on("POST", "/charge", (id, b) -> {
            if (closed) { Thread.sleep(4000); throw new IllegalStateException("closed"); }
            boolean good = "good".equals(b.get("card"));
            if (good) change("insert into bank.charges(ref, order_id, amount, state) values (?,?,?,'taken') on conflict do nothing", b.get("ref"), b.get("order"), b.get("amount"));
            Thread.sleep(wait);
            return Map.of("answer", good ? "taken" : "refused");
        });
        on("GET", "/charges", (id, b) -> {
            var all = rows("select ref, amount, state from bank.charges where order_id=? order by at", id);
            long taken = all.stream().filter(r -> r.get("state").equals("taken")).count();
            return Map.of("order", id, "taken", taken, "charges", all);
        });
        on("POST", "/refund", (id, b) -> Map.of("refunded", change("update bank.charges set state='refunded' where order_id=? and state='taken'", id)));
    }
}
