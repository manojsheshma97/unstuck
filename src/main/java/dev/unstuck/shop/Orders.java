package dev.unstuck.shop;

import dev.unstuck.service.Service;
import java.util.List;
import java.util.Map;

/** Takes orders and keeps their state: placed, paid, sent, or cancelled. */
class Orders extends Service {
    Orders() throws Exception {
        super("orders", 8211);
        on("POST", "/orders", (id, b) -> {
            String order = "A" + row("select nextval('orders.numbers') n").get("n");
            change("insert into orders.orders(id, item, amount, note, state) values (?,?,?,?,'placed')", order, b.get("item"), b.get("amount"), b.get("note"));
            info("order " + order + " placed for " + b.get("item") + ", ₹" + b.get("amount") + (b.get("note") == null ? "" : ", customer's note: " + b.get("note")));
            send("order-placed", order, Map.of("order", order, "amount", b.get("amount"), "card", b.getOrDefault("card", "good")));
            return Map.of("order", order);
        });
        on("POST", "/admin/resend", (id, b) -> {
            var o = row("select * from orders.orders where id=?", id);
            if (o == null) throw new Refused("no such order");
            if (o.get("state").equals("placed")) send("order-placed", id, Map.of("order", id, "amount", o.get("amount"), "card", "good"));
            else if (o.get("state").equals("paid")) send("order-ready", id, Map.of("order", id, "item", o.get("item")));
            else throw new Refused("order " + id + " is " + o.get("state"));
            return Map.of("sent", true);
        });
        listen(List.of("payment-done", "payment-refused", "parcel-sent"), false, (topic, m) -> {
            String id = (String) m.get("order");
            var o = row("select * from orders.orders where id=?", id);
            if (o == null) { warn(topic + " for unknown order " + id); return; }
            switch (topic) {
                case "payment-done" -> {
                    if (!o.get("state").equals("placed")) { info(topic + " for " + id + " ignored, it is already " + o.get("state")); return; }
                    if (!o.get("amount").equals(m.get("amount"))) { warn("order " + id + " is for ₹" + o.get("amount") + " but ₹" + m.get("amount") + " was paid, so it does not go on"); return; }
                    state(id, "paid");
                    send("order-ready", id, Map.of("order", id, "item", o.get("item")));
                }
                case "payment-refused" -> state(id, "cancelled");
                default -> state(id, "sent");
            }
        });
    }
    private void state(String id, String s) throws Exception {
        change("update orders.orders set state=?, updated_at=now() where id=?", s, id);
        info("order " + id + " is " + s);
    }
}
