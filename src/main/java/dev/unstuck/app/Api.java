package dev.unstuck.app;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;

@RestController
@RequestMapping("/api")
class Api {
    record Which(String key, String fix, List<String> orders, String by, String reason, Boolean on) {}
    private final Cases cases;
    private final Eyes eyes;
    private final Notebook notebook;
    private final Shop shop;
    private final Investigator ai;
    private final Trust trust;
    private final Fixes fixes;
    Api(Cases cases, Eyes eyes, Notebook notebook, Shop shop, Investigator ai, Trust trust, Fixes fixes) { this.trust = trust; this.fixes = fixes; this.cases = cases; this.eyes = eyes; this.notebook = notebook; this.shop = shop; this.ai = ai; }

    private record Seen(long until, Map<String, Object> home) {}
    private final Map<String, Seen> seen = new HashMap<>();
    /** Many people may have the page open. They share one look at the shop each second. */
    @GetMapping("/home") synchronized Map<String, Object> home(@RequestParam(name = "case", required = false) String open) {
        long now = System.nanoTime();
        seen.values().removeIf(s -> s.until - now < 0);
        var s = seen.get(String.valueOf(open));
        if (s == null) seen.put(String.valueOf(open), s = new Seen(System.nanoTime() + 1_000_000_000L, read(open)));
        return s.home;
    }
    private synchronized void changed() { seen.clear(); }

    private Map<String, Object> read(String open) {
        var out = new HashMap<String, Object>();
        out.put("shop", shop.name()); out.put("asker", shop.outside().by()); out.put("page", shop.page()); out.put("thing", shop.thing()); out.put("outside", shop.outside().name());
        out.put("counts", eyes.counts());
        out.put("busy", cases.busy() != null);
        out.put("cases", cases.all().stream().map(c -> {
            var m = new HashMap<String, Object>();
            m.put("key", c.key()); m.put("steps", c.steps()); m.put("count", c.count()); m.put("now", c.orders().stream().mapToLong(Eyes.Order::amount).sum()); m.put("whole", c.answer() != null && c.answer().fix() != null && shop.fix(c.answer().fix()).once()); m.put("running", cases.running(c.key())); m.put("orders", (c.key().equals(open) ? c.orders() : c.orders().subList(0, 1)).stream().map(Eyes.Order::id).toList()); m.put("amount", c.amount()); m.put("since", c.since());
            m.put("answer", c.answer()); m.put("looking", c.looking()); m.put("no", c.no()); m.put("trouble", cases.trouble(c.key()));
            if (c.key().equals(open)) m.put("plans", cases.plans(c).stream().map(p -> Map.of("order", p.order(), "title", p.title(), "money", p.money(), "checks", p.checks(), "safe", p.safe())).toList());
            if (c.key().equals(open)) m.put("weighed", fixes.weigh(c.orders().getFirst().id()).stream().map(p -> {
                var w = new HashMap<String, Object>(Map.of("fix", p.fix(), "title", p.title(), "money", p.money(), "safe", p.safe(), "against", p.against()));
                w.put("service", p.params().get("service"));
                return w;
            }).toList());
            return m;
        }).toList());
        out.put("stops", eyes.stops());
        out.put("automatic", notebook.paused() ? List.of() : trust.all().stream().filter(Trust.State::on).map(Trust.State::title).toList());
        return out;
    }
    @GetMapping("/about") Map<String, Object> about() { return Map.of("page", shop.page(), "id", shop.id(), "name", shop.name(), "thing", shop.thing(), "model", ai.model(), "ready", ai.ready(), "fixes", shop.fixes().stream().map(f -> Map.of("title", f.title(), "about", f.about(), "money", f.money(), "checks", f.checks().stream().map(Shop.Check::says).toList())).toList()); }
    @PostMapping("/look") Map<String, Object> look(@RequestBody Which w) { cases.look(w.key); changed(); return Map.of("started", true); }
    @PostMapping("/fix") List<Fixes.Done> fix(@RequestBody Which w) {
        try { return cases.fix(w.key, w.fix, w.orders == null ? List.of() : w.orders, w.by); } finally { changed(); }
    }
    /** Everything about one order, stuck or not. Needs no AI. */
    @GetMapping("/order") Map<String, Object> order(@RequestParam String id) {
        String wanted = id.strip();
        if (!wanted.matches("[A-Za-z0-9-]{3,40}")) throw new IllegalArgumentException("Please type the whole number of an " + shop.thing() + ".");
        var o = eyes.order(wanted);
        if (o == null) o = eyes.order(wanted.toUpperCase(java.util.Locale.ROOT));
        if (o == null) throw new IllegalArgumentException("There is no " + shop.thing() + " " + wanted + ".");
        String number = o.id();
        var history = eyes.history(number);
        var out = new HashMap<String, Object>(Map.of("order", o, "events", history.events(), "silent", history.silent(), "charges", eyes.outside(number), "done", notebook.about(number)));
        out.put("key", cases.all().stream().filter(c -> c.orders().stream().anyMatch(x -> x.id().equals(number))).map(Cases.Case::key).findFirst().orElse(null));
        out.put("thing", shop.thing()); out.put("outside", shop.outside().name());
        out.put("titles", shop.fixes().stream().collect(java.util.stream.Collectors.toMap(Shop.Fix::id, Shop.Fix::title)));
        return out;
    }

    @PostMapping("/reject") Map<String, Object> reject(@RequestBody Which w) { cases.reject(w.key, w.by, w.reason); changed(); return Map.of("noted", true); }
    @GetMapping("/decisions") Map<String, Object> decisions() { return Map.of("sums", notebook.sums(), "trust", trust.all(), "paused", notebook.paused(), "limits", shop.trust(), "log", notebook.decisions(50)); }
    @PostMapping("/trust") Map<String, Object> trust(@RequestBody Which w) {
        if (w.by == null || w.by.isBlank() || w.by.length() > 60) throw new IllegalArgumentException("Who decides this?");
        boolean on = Boolean.TRUE.equals(w.on);
        if ("*".equals(w.fix)) notebook.pause(on, w.by.strip()); else trust.change(w.fix, on, w.by.strip());
        return Map.of("noted", true);
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    ResponseEntity<Map<String, String>> no(RuntimeException e) { return ResponseEntity.status(409).body(Map.of("error", String.valueOf(e.getMessage()))); }
    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    ResponseEntity<Map<String, String>> down(Exception e) { return ResponseEntity.status(503).body(Map.of("error", "The database cannot be reached.")); }

    /** Other web pages must not be able to approve a fix: they cannot send this header, and their address is not localhost. */
    @Component static class OnlyFromHere extends OncePerRequestFilter {
        @Override protected void doFilterInternal(HttpServletRequest q, HttpServletResponse r, FilterChain next) throws IOException, ServletException {
            r.setHeader("X-Frame-Options", "DENY");
            boolean here = List.of("localhost", "127.0.0.1").contains(q.getServerName());
            if (!here || !q.getMethod().equals("GET") && q.getHeader("X-Unstuck") == null) r.sendError(403); else next.doFilter(q, r);
        }
    }
}
