package dev.unstuck.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Fills the running shop with many orders and measures how fast Unstuck is, and whether two people at once can do harm. Starts the shop afresh. */
public class Speed {
    static int port;
    static void ask(String path, Map<String, ?> body) throws Exception {
        var r = Study.HTTP.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + path)).header("X-Unstuck", "1")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(Study.JSON.writeValueAsString(body))).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IllegalStateException(r.body());
    }
    static void sql(String sql) throws Exception { ask("/do/sql", Map.of("sql", sql)); }
    /** Orders whose payment waits for an answer. The money was taken. */
    static void stuck(String letter, int n) throws Exception { ask("/do/pile/" + letter, Map.of("n", n)); }
    private static double ms(long nanos) { return Math.round(nanos / 1e4) / 100.0; }
    private static double typical(int times, Callable<?> what) throws Exception {
        for (int i = 0; i < 10; i++) what.call();
        var all = new ArrayList<Long>();
        for (int i = 0; i < times; i++) { long t = System.nanoTime(); what.call(); all.add(System.nanoTime() - t); }
        all.sort(null);
        return ms(all.get(times / 2));
    }

    public static void main(String[] args) throws Exception {
        Study.alone();
        try (var app = new SpringApplicationBuilder(Unstuck.class).run("--server.port=0", "--unstuck.automatic=false", "--unstuck.notebook=speed")) {
            var eyes = app.getBean(Eyes.class); var cases = app.getBean(Cases.class); var shop = app.getBean(Shop.class);
            var db = JdbcClient.create(new org.springframework.jdbc.datasource.DriverManagerDataSource(shop.database().url() + "&options=-c%20statement_timeout=30s", shop.database().user(), shop.database().password()));
            Study.same(shop);
            port = Study.port(shop);
            Study.call(port, "/do/fresh");
            stuck("L", 100);
            var sizes = new ArrayList<Map<String, Object>>();
            int there = 0;
            for (int size : List.of(1_000, 10_000, 100_000, 1_000_000)) {
                for (; there < size; there += Math.min(size - there, 100_000)) ask("/do/fill", Map.of("from", there + 1, "to", Math.min(size, there + 100_000)));
                double all = typical(15, () -> db.sql("select * from (" + shop.journey() + ") j where not ok and moved < now() - interval '12 seconds' order by since limit 500").query().listOfRows());
                eyes.groups();
                double quick = typical(50, eyes::groups);
                sizes.add(Map.of("orders", size, "quick", quick, "all", all));
                System.out.println(sizes.getLast());
            }

            // Many people with the page open
            String page = "http://localhost:" + app.getEnvironment().getProperty("local.server.port") + "/api/home";
            var times = new ConcurrentLinkedQueue<Long>();
            long end = System.nanoTime() + 5_000_000_000L;
            try (var people = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int i = 0; i < 50; i++) people.submit(() -> { while (System.nanoTime() < end) { long t = System.nanoTime(); eyes.get(page); times.add(System.nanoTime() - t); } return null; });
            }
            var sorted = times.stream().sorted().toList();
            var viewers = Map.of("people", 50, "a_second", times.size() / 5, "slow_ms", ms(sorted.get(sorted.size() * 95 / 100)));
            System.out.println(viewers);

            // One approval for 500 orders, and at the same moment a second person approves the same
            for (var o : cases.all()) if (o.answer() != null) cases.fix(o.key(), o.answer().fix(), o.orders().stream().map(Eyes.Order::id).toList(), "test");
            stuck("M", 500);
            var c = cases.all().getFirst();
            var ids = c.orders().stream().map(Eyes.Order::id).toList();
            var second = new ArrayList<String>();
            long t = System.nanoTime();
            var other = Thread.ofVirtual().start(() -> { try { Thread.sleep(20); cases.fix(c.key(), c.answer().fix(), ids, "test"); second.add("ran"); } catch (Exception e) { second.add("refused"); } });
            var done = cases.fix(c.key(), c.answer().fix(), ids, "test");
            double seconds = Math.round((System.nanoTime() - t) / 1e7) / 100.0;
            other.join();
            int harmed = 0;
            for (var id : ids) if (eyes.get(shop.outside().charges().replace("{order}", id)).get("taken").asInt() != 1) harmed++;
            var repair = Map.of("orders", ids.size(), "fixed", done.stream().filter(d -> d.ended().equals("fixed")).count(), "seconds", seconds, "harmed", harmed, "second", second.getFirst());
            System.out.println(repair);
            Files.writeString(Path.of(args[0]), Study.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("sizes", sizes, "viewers", viewers, "repair", repair)));
        } finally { Study.call(port, "/do/fresh"); }
        System.exit(0);
    }
}
