package dev.unstuck.app;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * The only place that can change anything. A fix must be on the list, all its checks must be true right now,
 * and a person must have approved it. Afterwards the order is read again: only that proves that it helped.
 */
@Component
public class Fixes {
    public record Checked(String says, boolean ok) {}
    public record Plan(String fix, String title, boolean money, String order, Map<String, Object> params, List<Checked> checks) {
        boolean safe() { return !checks.isEmpty() && checks.stream().allMatch(Checked::ok); }
        List<String> against() { return checks.stream().filter(c -> !c.ok).map(Checked::says).toList(); }
    }
    /** ended: fixed (the order ended well), moved (it got further), same, refused (a check said no), failed, stopped (not tried, because another one failed). */
    public record Done(String order, String ended, List<String> log) {}

    private final Shop shop;
    private final Eyes eyes;
    private final Notebook notebook;
    private final HttpClient http = HttpClient.newHttpClient();
    /** Fixes of different orders may run at the same time. A fix of the whole shop, such as a restart, runs alone. */
    private final ReentrantReadWriteLock whole = new ReentrantReadWriteLock();
    private final ReentrantLock[] orders = Stream.generate(ReentrantLock::new).limit(64).toArray(ReentrantLock[]::new);

    Fixes(Shop shop, Eyes eyes, Notebook notebook) { this.shop = shop; this.eyes = eyes; this.notebook = notebook; }

    /** Looks whether a fix is allowed now. Changes nothing. */
    Plan plan(String id, String order, String service, Integer pid) {
        var p = unchecked(id, order, service, pid);
        return new Plan(id, p.title, p.money, order, p.params, shop.fix(id).checks().stream().map(c -> new Checked(fill(c.says(), p.params), holds(c, p.params))).toList());
    }
    /** A plan without checks is never safe. It only says what to check and run later. */
    Plan unchecked(String id, String order, String service, Integer pid) {
        var fix = shop.fix(id);
        if (fix == null) throw new IllegalArgumentException("There is no fix " + id + ".");
        if (order == null || !order.matches("[A-Za-z0-9-]{1,40}")) throw new IllegalArgumentException("Which " + shop.thing() + "?");
        var p = new HashMap<String, Object>();
        p.put("order", order);
        if ("service".equals(fix.needs())) {
            if (shop.program(service) == null) throw new IllegalArgumentException(id + " needs a service: one of " + shop.services().stream().map(Shop.Program::name).toList() + ".");
            p.put("service", service);
            p.put("health", shop.program(service).health());
            p.put("port", String.valueOf(URI.create(shop.program(service).health()).getPort()));
        }
        if ("pid".equals(fix.needs())) {
            if (pid == null) throw new IllegalArgumentException(id + " needs the pid of a database session.");
            p.put("pid", pid);
        }
        return new Plan(id, fix.title(), fix.money(), order, p, List.of());
    }

    /** Every fix there is, with what speaks against it now. For a fix with a choice, the choice that comes closest. */
    List<Plan> weigh(String order) {
        var out = new ArrayList<Plan>();
        for (var f : shop.fixes()) {
            var tries = new ArrayList<Plan>();
            if ("service".equals(f.needs())) for (var s : shop.services()) tries.add(plan(f.id(), order, s.name(), null));
            else if ("pid".equals(f.needs())) for (var pid : eyes.holders()) tries.add(plan(f.id(), order, null, pid));
            else tries.add(plan(f.id(), order, null, null));
            out.add(tries.stream().min(java.util.Comparator.comparingInt(p -> p.against().size()))
                    .orElseGet(() -> new Plan(f.id(), f.title(), f.money(), order, Map.of(), List.of(new Checked("A session holds others up", false)))));
        }
        return out;
    }

    /** Runs an approved fix for one order. The checks are made again, because the world may have changed since the approval. */
    Done run(Plan asked, String by) { return run(asked, new Notebook.Decision(java.util.UUID.randomUUID().toString(), by, "person", null, 0, null)); }
    Done run(Plan asked, Notebook.Decision decision) {
        var alone = shop.fix(asked.fix).once() ? whole.writeLock() : whole.readLock();
        var mine = orders[Math.floorMod(asked.order.hashCode(), orders.length)];
        alone.lock();
        mine.lock();
        Long note = null;
        var log = new ArrayList<String>();
        String ended;
        try {
            var before = eyes.order(asked.order);
            var now = plan(asked.fix, asked.order, (String) asked.params.get("service"), (Integer) asked.params.get("pid"));
            for (var c : now.checks) log.add((c.ok ? "Checked: " : "Not true: ") + c.says);
            if (!now.safe()) { log.add("Nothing was changed."); ended = "refused"; }
            else {
                var wrong = broken(asked.order);
                note = notebook.begin(asked, decision); // written down first, so that a crash cannot hide what was done
                var r = http.send(HttpRequest.newBuilder(URI.create(fill(shop.fix(asked.fix).call(), now.params))).header("X-Unstuck", "1").timeout(Duration.ofSeconds(30))
                        .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() != 200) { log.add("The fix did not work: " + r.body()); ended = "failed"; }
                else {
                    log.add("Done: " + asked.title);
                    ended = watch(before, wrong, asked.order, log);
                }
            }
        } catch (Exception e) { log.add("The fix did not work: " + e.getMessage()); ended = "failed"; }
        finally { mine.unlock(); alone.unlock(); }
        notebook.end(note == null ? notebook.begin(asked, decision) : note, asked, decision, log, ended);
        return new Done(asked.order, ended, log);
    }

    private String watch(Eyes.Order before, List<String> wrong, String id, List<String> log) throws InterruptedException {
        var now = eyes.order(id);
        for (int i = 0; i < 120 && now != null && !now.ok(); i++) { Thread.sleep(100); now = eyes.order(id); }
        if (now == null) return "failed";
        var harm = broken(id).stream().filter(b -> !wrong.contains(b)).toList();
        for (var broken : harm) log.add("Warning, no longer true: " + broken);
        log.add("Now: " + String.join(", ", now.steps()));
        if (!harm.isEmpty()) return "failed";
        return now.ok() ? "fixed" : before != null && !now.steps().equals(before.steps()) ? "moved" : "same";
    }

    /** Which of the promises that must hold for every order are broken. */
    List<String> broken(String order) {
        return shop.never().stream().filter(c -> !holds(c, Map.of("order", order))).map(Shop.Check::says).toList();
    }

    private boolean holds(Shop.Check c, Map<String, Object> p) {
        try {
            if (c.sql() != null) return eyes.yes(c.sql(), p);
            if (c.up() != null) return eyes.up(fill(c.up(), p));
            if (c.down() != null) return !eyes.up(fill(c.down(), p));
            if (c.allUp()) return shop.services().stream().allMatch(s -> eyes.up(s.health()));
            if (c.nothingWaiting()) { var w = eyes.waiting(); return w.size() == shop.services().size() && w.values().stream().allMatch(n -> n == 0); }
            var v = eyes.get(fill(c.http(), p)).get(c.field());
            if (v == null) return false;
            return c.atMost() != null ? v.asInt() <= c.atMost() : v.asString().equals(c.is());
        } catch (Exception e) { return false; } // what cannot be checked is not safe
    }
    private static String fill(String s, Map<String, Object> p) {
        for (var e : p.entrySet()) s = s.replace("{" + e.getKey() + "}", String.valueOf(e.getValue()));
        return s;
    }
}
