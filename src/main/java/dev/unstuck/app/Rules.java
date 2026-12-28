package dev.unstuck.app;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** The problems everybody knows. Free and instant. A rule fits when all checks of its fix are true. */
@Component
public class Rules {
    private final Shop shop;
    private final Fixes fixes;
    private final Eyes eyes;
    Rules(Shop shop, Fixes fixes, Eyes eyes) { this.eyes = eyes; this.shop = shop; this.fixes = fixes; }

    Answer look(String order) {
        for (var r : shop.rules()) if ((r.onlyIf() == null || eyes.yes(r.onlyIf(), Map.of("order", order))) && fixes.plan(r.fix(), order, r.service(), null).safe())
            return new Answer("rule", r.cause(), r.where(), r.fix(), r.service(), null, null, "high", List.of(), List.of(), 0);
        return null;
    }
}
