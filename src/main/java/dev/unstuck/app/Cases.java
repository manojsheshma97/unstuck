package dev.unstuck.app;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/** Orders that stopped at the same point are one case, because they probably have one cause. */
@Component
public class Cases {
    public record Case(String key, List<String> steps, List<Eyes.Order> orders, long amount, Instant since, Answer answer, Notebook.No no, List<Answer.Step> looking) {}

    private final Eyes eyes;
    private final Rules rules;
    private final Investigator ai;
    private final Fixes fixes;
    private final Shop shop;
    private final Notebook notebook;
    private final AtomicReference<String> busy = new AtomicReference<>();
    private final Map<String, List<Answer.Step>> looking = new ConcurrentHashMap<>();
    private final Map<String, String> trouble = new ConcurrentHashMap<>();

    Cases(Eyes eyes, Rules rules, Investigator ai, Fixes fixes, Shop shop, Notebook notebook) { this.eyes = eyes; this.rules = rules; this.ai = ai; this.fixes = fixes; this.shop = shop; this.notebook = notebook; }

    List<Case> all() {
        var groups = new LinkedHashMap<String, List<Eyes.Order>>();
        for (var o : eyes.unfinished()) groups.computeIfAbsent(String.join(" · ", o.steps()), k -> new ArrayList<>()).add(o);
        return groups.entrySet().stream().map(e -> {
            var orders = e.getValue();
            var first = orders.getFirst();
            Answer a = null;
            if (!looking.containsKey(e.getKey())) { a = rules.look(first.id()); if (a == null) a = notebook.about(e.getKey(), first.id()); }
            return new Case(e.getKey(), first.steps(), orders, orders.stream().mapToLong(Eyes.Order::amount).sum(), first.moved(), a, a == null ? null : notebook.no(e.getKey(), first.id(), a), looking.get(e.getKey()));
        }).sorted((a, b) -> Long.compare(b.amount, a.amount)).toList();
    }
    Case find(String key) { return all().stream().filter(c -> c.key.equals(key)).findFirst().orElseThrow(() -> new IllegalArgumentException("This is no longer stuck.")); }
    String busy() { return busy.get(); }
    String trouble(String key) { return trouble.get(key); }

    /** Lets the AI look at one case. One at a time, because the AI needs most of the computer. */
    void look(String key) {
        var c = find(key);
        if (!ai.ready()) throw new IllegalStateException("The AI is not running. Start Ollama and try again.");
        if (!busy.compareAndSet(null, key)) throw new IllegalStateException("The AI is still looking at another problem.");
        var steps = new CopyOnWriteArrayList<Answer.Step>();
        looking.put(key, steps);
        trouble.remove(key);
        Thread.ofVirtual().start(() -> {
            try { notebook.looked(key, c.orders.stream().map(Eyes.Order::id).toList(), ai.look(c.orders.getFirst(), steps::add)); }
            catch (Exception e) { trouble.put(key, "The AI stopped: " + e.getMessage()); }
            finally { looking.remove(key); busy.set(null); }
        });
    }

    /** What the suggested fix would do to each order of a case. Changes nothing. */
    List<Fixes.Plan> plans(Case c) {
        var a = c.answer;
        if (a == null || a.fix() == null) return List.of();
        var orders = shop.fix(a.fix()).once() ? c.orders.subList(0, 1) : c.orders.subList(0, Math.min(20, c.orders.size()));
        return orders.stream().map(o -> fixes.plan(a.fix(), o.id(), a.service(), a.pid())).toList();
    }

    /** Runs exactly the fix that was shown. Every order is checked by itself. */
    List<Fixes.Done> fix(String key, String fix, List<String> orders, String by) {
        if (by == null || by.isBlank() || by.length() > 60) throw new IllegalArgumentException("Who approves this?");
        var c = find(key);
        if (c.answer == null || !String.valueOf(c.answer.fix()).equals(fix)) throw new IllegalStateException("The suggestion has changed. Look again.");
        var plans = plans(c).stream().filter(p -> orders.contains(p.order())).toList();
        if (plans.isEmpty()) throw new IllegalStateException("These orders are no longer stuck.");
        return run(c, plans, by.strip(), "person");
    }
    List<Fixes.Done> run(Case c, List<Fixes.Plan> plans, String by, String how) {
        var decision = new Notebook.Decision(java.util.UUID.randomUUID().toString(), by, how, c.answer, java.time.Duration.between(c.since, Instant.now()).toSeconds());
        return plans.stream().map(p -> fixes.run(p, decision)).toList();
    }

    /** A person says no. The suggestion stays visible, but nothing automatic follows it any more. */
    void reject(String key, String by, String reason) {
        if (by == null || by.isBlank() || by.length() > 60) throw new IllegalArgumentException("Who says no?");
        if (reason == null || reason.isBlank() || reason.length() > 300) throw new IllegalArgumentException("Please say why, in one sentence.");
        var c = find(key);
        if (c.answer == null) throw new IllegalStateException("There is no suggestion to reject.");
        notebook.rejected(key, c.orders.stream().map(Eyes.Order::id).toList(), c.answer, by.strip(), reason.strip());
    }
}
