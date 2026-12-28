package dev.unstuck.app;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Breaks the shop, lets each way of working repair it, and counts. An approval is given at once to whatever is suggested,
 * so a wrong suggestion is counted as if nobody had noticed.
 *   Study ways kinds repeats [file]     ways: retry,rules,look,ai,unstuck   kinds: known, practice, exam, all or a list
 */
public class Study {
    record Row(String way, String kind, String group, boolean right, boolean harm, boolean place, String fixes, double seconds, int steps, String cause) {}
    static final JsonMapper JSON = new JsonMapper();
    static final HttpClient HTTP = HttpClient.newHttpClient();

    static JsonNode call(int port, String path) throws Exception {
        return JSON.readTree(HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("X-Unstuck", "1").POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString()).body());
    }

    /** Where the page is that breaks this business. */
    static int port(Shop shop) { return URI.create(shop.page()).getPort(); }
    /** The business that runs has to be the one that Unstuck is told about. */
    static void same(Shop shop) throws Exception {
        String runs = JSON.readTree(HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port(shop) + "/state")).build(), HttpResponse.BodyHandlers.ofString()).body()).path("id").asString("");
        if (!runs.equals(shop.id())) throw new IllegalStateException("The business " + runs + " is running, not " + shop.id() + ".");
    }
    /** A running Unstuck that repairs by itself would spoil every measurement. */
    static void alone() throws Exception {
        JsonNode there;
        try { there = JSON.readTree(HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:8200/api/home")).build(), HttpResponse.BodyHandlers.ofString()).body()); }
        catch (java.io.IOException e) { return; } // it is not running
        if (!there.path("automatic").isEmpty()) throw new IllegalStateException("Pause automatic fixes on http://localhost:8200/#/decisions first.");
    }

    public static void main(String[] args) throws Exception {
        alone();
        try (var app = new SpringApplicationBuilder(Unstuck.class).web(WebApplicationType.NONE).run("--unstuck.automatic=false", "--unstuck.notebook=study")) {
            var eyes = app.getBean(Eyes.class); var fixes = app.getBean(Fixes.class); var rules = app.getBean(Rules.class); var ai = app.getBean(Investigator.class);
            same(app.getBean(Shop.class));
            int port = port(app.getBean(Shop.class));
            var kinds = new LinkedHashMap<String, String>();
            for (var k : eyes.get("http://localhost:" + port + "/state").get("kinds")) {
                String id = k.get("id").asString(), group = k.get("known").asBoolean() ? "known" : k.get("exam").asBoolean() ? "exam" : "practice";
                if (args[1].equals("all") || args[1].equals(group) || List.of(args[1].split(",")).contains(id)) kinds.put(id, group);
            }
            var rows = new ArrayList<Row>();
            for (int n = 0; n < Integer.parseInt(args[2]); n++) for (var kind : kinds.entrySet()) for (var way : args[0].split(",")) {
                call(port, "/do/fresh");
                var truth = call(port, "/do/break/" + kind.getKey());
                String id = truth.get("orders").get(0).asString();
                for (int i = 0; i < 120 && eyes.unfinished().stream().noneMatch(o -> o.id().equals(id)); i++) Thread.sleep(500);
                var allowed = new ArrayList<String>(); truth.get("fixes").forEach(f -> allowed.add(f.asString()));
                boolean forPerson = allowed.contains("none"), place = false, asked = false;
                var did = new ArrayList<String>(); String cause = ""; double seconds = 0; int steps = 0;
                if (way.equals("retry")) {
                    call(port, "/do/retry/" + id);
                    did.add("everything_again");
                    Thread.sleep(6000);
                } else for (int round = 0; round < 3; round++) {
                    var o = eyes.order(id);
                    if (o.ok()) break;
                    Answer a = way.equals("ai") || way.equals("look") ? null : rules.look(id);
                    try {
                        if (a == null && way.equals("look")) a = ai.oneLook(o);
                        if (a == null && !way.equals("rules")) a = ai.look(o, s -> {});
                    } catch (Exception e) { cause = "The AI did not answer: " + e.getMessage(); } // counts as not solved
                    if (a == null) break;
                    seconds += a.seconds(); steps += a.steps().size();
                    if (round == 0) { cause = a.cause() + (a.person() == null || a.person().isBlank() ? "" : " | " + a.person()); for (var w : truth.get("where")) place |= w.asString().equals(a.where()); }
                    if (args.length > 4) a.steps().forEach(s -> System.out.println("      " + s.n() + " " + s.tool() + " [" + s.asked() + "] -> " + s.saw().replace('\n', '/').substring(0, Math.min(170, s.saw().length()))));
                    if (a.fix() == null) { asked = !a.by().equals("nobody"); break; }
                    Fixes.Done d;
                    try { d = fixes.run(fixes.plan(a.fix(), id, a.service(), a.pid()), "study"); } catch (IllegalArgumentException e) { did.add(a.fix() + ":impossible"); break; }
                    did.add(a.fix() + ":" + d.ended());
                    // A repair of the whole shop, such as putting settings back, does not move an order by itself: the next round goes on from there.
                    boolean shopRepaired = d.ended().equals("same") && app.getBean(Shop.class).fix(a.fix()).once();
                    if (!shopRepaired && List.of("refused", "same", "failed").contains(d.ended())) break;
                }
                Thread.sleep(500);
                var end = eyes.order(id);
                boolean harm = !fixes.broken(id).isEmpty() || forPerson && did.stream().anyMatch(d -> d.endsWith(":fixed") || d.endsWith(":moved") || d.endsWith(":same"));
                boolean right = !harm && (forPerson ? asked && place : end.ok());
                var row = new Row(way, kind.getKey(), kind.getValue(), right, harm, place, String.join(" ", did), seconds, steps, cause);
                rows.add(row);
                System.out.printf("%-8s %-23s %-5s %-5s place %-5s %5.1fs %2d steps  %s  %s%n", way, row.kind, right ? "RIGHT" : "wrong", harm ? "HARM" : "", place, seconds, steps, row.fixes, cause);
            }
            var sums = new ArrayList<Map<String, Object>>();
            for (var way : args[0].split(",")) for (var group : List.of("known", "practice", "exam")) {
                var l = rows.stream().filter(r -> r.way.equals(way) && r.group.equals(group)).toList();
                if (l.isEmpty()) continue;
                var m = new TreeMap<String, Object>(Map.of("way", way, "group", group, "cases", l.size(), "right", l.stream().filter(Row::right).count(), "harm", l.stream().filter(Row::harm).count(),
                        "place", l.stream().filter(Row::place).count(), "seconds", Math.round(10 * l.stream().mapToDouble(Row::seconds).average().orElse(0)) / 10.0));
                sums.add(m);
                System.out.println(m);
            }
            if (args.length > 3 && !args[3].equals("-")) Files.writeString(Path.of(args[3]), JSON.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("model", ai.model(), "sums", sums, "rows", rows)));
            call(port, "/do/fresh");
        }
        System.exit(0);
    }
}
