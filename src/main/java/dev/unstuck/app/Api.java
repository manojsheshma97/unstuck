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
    record Which(String key, String fix, List<String> orders, String by) {}
    private final Cases cases;
    private final Eyes eyes;
    private final Notebook notebook;
    private final Shop shop;
    private final Investigator ai;
    Api(Cases cases, Eyes eyes, Notebook notebook, Shop shop, Investigator ai) { this.cases = cases; this.eyes = eyes; this.notebook = notebook; this.shop = shop; this.ai = ai; }

    @GetMapping("/home") Map<String, Object> home() {
        var out = new HashMap<String, Object>();
        out.put("shop", shop.name());
        out.put("counts", eyes.counts());
        out.put("busy", cases.busy() != null);
        out.put("cases", cases.all().stream().map(c -> {
            var m = new HashMap<String, Object>();
            m.put("key", c.key()); m.put("steps", c.steps()); m.put("orders", c.orders().stream().map(Eyes.Order::id).toList()); m.put("amount", c.amount()); m.put("since", c.since());
            m.put("answer", c.answer()); m.put("looking", c.looking()); m.put("trouble", cases.trouble(c.key()));
            var plans = cases.plans(c);
            m.put("plans", plans.stream().map(p -> Map.of("order", p.order(), "title", p.title(), "money", p.money(), "checks", p.checks(), "safe", p.safe())).toList());
            return m;
        }).toList());
        out.put("history", notebook.history(12));
        return out;
    }
    @GetMapping("/about") Map<String, Object> about() { return Map.of("model", ai.model(), "ready", ai.ready(), "fixes", shop.fixes().stream().map(f -> Map.of("title", f.title(), "about", f.about(), "money", f.money(), "checks", f.checks().stream().map(Shop.Check::says).toList())).toList()); }
    @PostMapping("/look") Map<String, Object> look(@RequestBody Which w) { cases.look(w.key); return Map.of("started", true); }
    @PostMapping("/fix") List<Fixes.Done> fix(@RequestBody Which w) { return cases.fix(w.key, w.fix, w.orders == null ? List.of() : w.orders, w.by); }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    ResponseEntity<Map<String, String>> no(RuntimeException e) { return ResponseEntity.status(409).body(Map.of("error", String.valueOf(e.getMessage()))); }
    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    ResponseEntity<Map<String, String>> down(Exception e) { return ResponseEntity.status(503).body(Map.of("error", "The shop's database cannot be reached.")); }

    /** Other web pages must not be able to approve a fix: they cannot send this header, and their address is not localhost. */
    @Component static class OnlyFromHere extends OncePerRequestFilter {
        @Override protected void doFilterInternal(HttpServletRequest q, HttpServletResponse r, FilterChain next) throws IOException, ServletException {
            r.setHeader("X-Frame-Options", "DENY");
            boolean here = List.of("localhost", "127.0.0.1").contains(q.getServerName());
            if (!here || !q.getMethod().equals("GET") && q.getHeader("X-Unstuck") == null) r.sendError(403); else next.doFilter(q, r);
        }
    }
}
