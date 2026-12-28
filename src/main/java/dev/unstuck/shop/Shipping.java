package dev.unstuck.shop;

import dev.unstuck.service.Service;
import java.util.List;
import java.util.Map;

/** Packs and sends parcels. It keeps trying a message until it works, so one bad message holds up all that follow. */
class Shipping extends Service {
    Shipping() throws Exception {
        super("shipping", 8213);
        listen(List.of("order-ready"), true, (topic, m) -> {
            String id = (String) m.get("order"), item = (String) m.get("item");
            var there = row("select state from shipping.parcels where order_id=?", id);
            if (there != null && there.get("state").equals("sent")) { info("parcel for " + id + " was already sent"); return; }
            if (there == null) change("insert into shipping.parcels(order_id, item, state) values (?,?,'waiting')", id, item);
            pack(id, item);
        });
        on("POST", "/admin/pack", (id, b) -> {
            var p = row("select * from shipping.parcels where order_id=? and state='waiting'", id);
            if (p == null) throw new Refused("no parcel is waiting for " + id);
            pack(id, (String) p.get("item"));
            return Map.of("done", true);
        });
        on("POST", "/admin/resend", (id, b) -> {
            if (row("select 1 from shipping.parcels where order_id=? and state='sent'", id) == null) throw new Refused("no parcel was sent for " + id);
            send("parcel-sent", id, Map.of("order", id));
            return Map.of("sent", true);
        });
        on("POST", "/admin/skip", (id, b) -> skipStuck());
    }
    private void pack(String id, String item) throws Exception {
        if (change("update shipping.stock set count=count-1 where item=? and count>0", item) == 0) { warn("no " + item + " in stock, parcel for " + id + " waits"); return; }
        change("update shipping.parcels set state='sent', updated_at=now() where order_id=?", id);
        info("parcel for " + id + " sent");
        send("parcel-sent", id, Map.of("order", id));
    }
}
