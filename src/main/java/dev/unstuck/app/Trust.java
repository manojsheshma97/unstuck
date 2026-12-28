package dev.unstuck.app;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Which fixes may run without asking. A fix has to earn it: people approved it several times in a row and it worked each time.
 * Then a person may allow it. One failure or one "no" takes the right away. Money, and anything found by the AI, always needs a person.
 */
@Component
public class Trust {
    public record State(String fix, String title, String why, int worked, int needed, boolean ready, boolean on) {}

    private final Shop shop;
    private final Notebook notebook;
    Trust(Shop shop, Notebook notebook) { this.shop = shop; this.notebook = notebook; }

    static boolean never(Shop.Fix f) { return f.money() || f.alwaysPerson(); }

    /** How often in a row people approved it and it worked, from the newest decision back. One click counts once, however many orders it repaired. */
    static int inARow(List<Notebook.Outcome> newestFirst) {
        var good = new HashSet<String>();
        for (var o : newestFirst) {
            if (o.ended().equals("refused")) continue; // a check said no, so nothing was changed
            if (!o.ended().equals("fixed") && !o.ended().equals("moved")) { good.remove(o.decision()); break; }
            if (o.how().equals("person")) good.add(o.decision());
        }
        return good.size();
    }
    State of(Shop.Fix f) {
        int needed = shop.trust().after(), worked = never(f) ? 0 : Math.min(needed, inARow(notebook.outcomes(f.id())));
        boolean rule = shop.rules().stream().anyMatch(r -> r.fix().equals(f.id()));
        String why = f.money() ? "Moves money" : f.alwaysPerson() ? "A person must look at what was set aside" : !rule ? "Only the AI suggests it" : null;
        boolean ready = why == null && worked >= needed;
        return new State(f.id(), f.title(), why, worked, needed, ready, ready && notebook.allowed(f.id()));
    }
    List<State> all() { return shop.fixes().stream().map(this::of).toList(); }

    void change(String fix, boolean on, String by) {
        var f = shop.fix(fix);
        if (f == null) throw new IllegalArgumentException("There is no fix " + fix + ".");
        if (on && !of(f).ready()) throw new IllegalStateException("This fix has not earned it.");
        notebook.allow(fix, on, by);
    }

    /** Runs what may run by itself. The same checks and the same lock hold as for a person. */
    @Component
    static class Automatic {
        private final Shop shop;
        private final Cases cases;
        private final Trust trust;
        private final Notebook notebook;
        private final Map<String, Long> wait = new ConcurrentHashMap<>();
        Automatic(Shop shop, Cases cases, Trust trust, Notebook notebook, @Value("${unstuck.automatic}") boolean on) {
            this.shop = shop; this.cases = cases; this.trust = trust; this.notebook = notebook;
            if (on) Thread.ofVirtual().start(() -> { while (true) try { Thread.sleep(3000); once(); } catch (InterruptedException e) { return; } catch (Exception e) { /* the shop cannot be reached, try again */ } });
        }
        /** One round. Gives back what it did, by order. */
        Map<String, String> once() {
            var did = new HashMap<String, String>();
            if (notebook.paused() || trust.all().stream().noneMatch(State::on)) return did;
            for (var c : cases.all()) {
                if (c.answer() == null || !c.answer().by().equals("rule") || c.no() != null) continue;
                String fix = c.answer().fix();
                if (!trust.of(shop.fix(fix)).on()) continue;
                // Many at once means that something bigger is wrong than this fix can repair.
                if (c.orders().size() > shop.trust().atMost() || notebook.automaticLastHour() + cases.plans(c).size() > shop.trust().atMostAnHour()) continue;
                if (wait.getOrDefault(c.key() + fix, 0L) > System.currentTimeMillis()) continue;
                for (var d : cases.run(c, cases.plans(c), "Unstuck", "automatic")) {
                    did.put(d.order(), d.ended());
                    if (d.ended().equals("refused")) wait.put(c.key() + fix, System.currentTimeMillis() + 60_000);
                }
            }
            return did;
        }
    }
}
