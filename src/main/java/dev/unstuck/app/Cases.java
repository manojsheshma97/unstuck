package dev.unstuck.app;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/** Orders that stopped at the same point are one case, because they probably have one cause. */
@Component
public class Cases {
    public record Case(String key, List<String> steps, List<Eyes.Order> orders, int count, long amount, Instant since, Answer answer, Notebook.No no, List<Answer.Step> looking) {}

    private static final int AT_ONCE = 6;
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
        return eyes.groups().stream().map(g -> {
            String key = String.join(" · ", g.steps());
            var first = g.orders().getFirst();
            Answer a = null;
            if (!looking.containsKey(key)) { a = rules.look(first.id()); if (a == null) a = notebook.about(key, first.id()); if (a == null) a = remembered(key, first.id()); }
            return new Case(key, g.steps(), g.orders(), g.count(), g.amount(), first.moved(), a, a == null ? null : notebook.no(key, first.id(), a), looking.get(key));
        }).sorted((a, b) -> Long.compare(b.amount, a.amount)).toList();
    }
    /** What worked the last time. It is offered only while all its checks are true, and a person always decides. */
    private Answer remembered(String key, String order) {
        var w = notebook.worked(key);
        if (w == null || shop.fix(w.fix()) == null || "pid".equals(shop.fix(w.fix()).needs()) || !fixes.plan(w.fix(), order, w.service(), null).safe()) return null;
        return new Answer("memory", w.cause(), null, w.fix(), w.service(), null, w.order(), "medium", List.of(), List.of(), 0);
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
        var wanted = new java.util.HashSet<>(orders);
        var plans = (shop.fix(fix).once() ? c.orders.subList(0, 1) : c.orders).stream().filter(o -> wanted.contains(o.id())).map(o -> fixes.unchecked(fix, o.id(), c.answer.service(), c.answer.pid())).toList();
        if (plans.isEmpty()) throw new IllegalStateException("These orders are no longer stuck.");
        return run(c, plans, by.strip(), "person");
    }
    List<Fixes.Done> run(Case c, List<Fixes.Plan> plans, String by, String how) {
        var decision = new Notebook.Decision(java.util.UUID.randomUUID().toString(), by, how, c.answer, java.time.Duration.between(c.since, Instant.now()).toSeconds(), c.key);
        var progress = new Progress(new AtomicInteger(), plans.size());
        if (running.putIfAbsent(c.key, progress) != null) throw new IllegalStateException("This is already being repaired.");
        try { return carefully(plans, p -> { var d = fixes.run(p, decision); progress.done.incrementAndGet(); return d; }); }
        finally { running.remove(c.key); }
    }
    record Progress(AtomicInteger done, int of) {}
    private final Map<String, Progress> running = new ConcurrentHashMap<>();
    Progress running(String key) { return running.get(key); }

    /** One order first. Only when that worked the rest follows, several at a time. The first that goes wrong stops all that have not begun. */
    static List<Fixes.Done> carefully(List<Fixes.Plan> plans, java.util.function.Function<Fixes.Plan, Fixes.Done> run) {
        var stop = new AtomicReference<String>();
        var next = new AtomicInteger();
        var out = new Fixes.Done[plans.size()];
        java.util.function.IntConsumer one = i -> {
            var p = plans.get(i);
            if (stop.get() != null) { out[i] = new Fixes.Done(p.order(), "stopped", List.of("Not tried, because it did not help " + stop.get() + ".")); return; }
            try { out[i] = run.apply(p); } catch (RuntimeException e) { out[i] = new Fixes.Done(p.order(), "failed", List.of("The fix did not work: " + e.getMessage())); }
            if (List.of("same", "failed").contains(out[i].ended())) stop.compareAndSet(null, p.order());
        };
        boolean worked = false;
        while (!worked && next.get() < plans.size()) { int i = next.getAndIncrement(); one.accept(i); worked = List.of("fixed", "moved").contains(out[i].ended()); }
        try (var many = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            for (int t = 0; t < AT_ONCE; t++) many.submit(() -> { for (int i; (i = next.getAndIncrement()) < plans.size(); ) one.accept(i); });
        }
        return List.of(out);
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
