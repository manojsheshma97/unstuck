package dev.unstuck.runner;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs one of the businesses, sends it customers and breaks it on request.
 *   Runner subscriptions | shop
 * Unstuck may use only /ops, which any company has in some form.
 * What was broken is told only on this program's own page.
 */
public class Runner {
    static final JsonMapper JSON = new JsonMapper();
    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final Map<String, Process> running = new LinkedHashMap<>();
    private volatile boolean customers;
    private final Breaks breaks;
    private Runner(String business) { breaks = business.equals("shop") ? new ShopBreaks(this) : new SubscriptionBreaks(this); }

    public static void main(String[] args) throws Exception { if (args.length != 1 || !List.of("subscriptions", "shop").contains(args[0])) throw new IllegalArgumentException("subscriptions or shop?");
        new Runner(args[0]).open(); }

    interface Answer { Object give(String rest, Map<String, Object> body) throws Exception; }

    void open() throws Exception {
        Files.createDirectories(Path.of(breaks.folder(), "logs"));
        Files.createDirectories(Path.of(breaks.folder(), "settings"));
        breaks.database();
        breaks.topics();
        breaks.stock();
        for (var s : breaks.services()) { if (!Files.exists(settings(s))) Files.writeString(settings(s), breaks.usual(s)); start(s); }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> running.values().forEach(Process::destroy)));
        var http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), breaks.port()), 0);
        http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        http.createContext("/", x -> page(x));
        on(http, "/state", (r, b) -> Map.of("id", breaks.id(), "services", up(), "customers", customers, "did", breaks.did, "kinds", breaks.shown(), "words", breaks.words(), "settings", breaks.usual("payments")));
        on(http, "/ops/settings", (r, b) -> settingsOf(r));
        on(http, "/do/customers", (r, b) -> { customers = Boolean.TRUE.equals(b.get("on")); return Map.of("on", customers); });
        on(http, "/do/order", (r, b) -> Map.of("order", breaks.buy((String) b.get("note"), (String) b.getOrDefault("card", "good"))));
        on(http, "/do/break", (r, b) -> breaks.run(r));
        on(http, "/do/retry", (r, b) -> { breaks.retry(r); return Map.of("retried", r); });
        on(http, "/do/fill", (r, b) -> { breaks.fill((Integer) b.get("from"), (Integer) b.get("to")); return Map.of("filled", true); });
        on(http, "/do/pile", (r, b) -> { breaks.pile(r, (Integer) b.get("n")); return Map.of("stuck", true); });
        on(http, "/do/sql", (r, b) -> Map.of("rows", breaks.sql((String) b.get("sql"))));
        on(http, "/do/stop", (r, b) -> { stop(known(r)); breaks.did.add("You stopped " + r); return up(); });
        on(http, "/do/settings", (r, b) -> { change(known(r), (String) b.get("text")); breaks.did.add("You changed the settings of " + r); return settingsOf(r); });
        on(http, "/do/fresh", (r, b) -> { boolean c = customers; customers = false; breaks.fresh(); customers = c; return up(); });
        on(http, "/ops/start", (r, b) -> { start(known(r)); return Map.of("started", true); });
        on(http, "/ops/restore-settings", (r, b) -> restore(known(r)));
        on(http, "/ops/end-session", (r, b) -> Map.of("ended", breaks.end(Integer.parseInt(r))));
        http.start();
        Thread.ofVirtual().start(this::customers);
        System.out.println(breaks.words().get("name") + " is running. Break it at http://localhost:" + breaks.port());
        Thread.currentThread().join();
    }

    private void on(HttpServer http, String path, Answer a) {
        http.createContext(path, x -> {
            int code = 200;
            Object out;
            try {
                boolean change = path.startsWith("/do/") || path.startsWith("/ops/") && !path.equals("/ops/settings");
                // Other web pages must not be able to reach this: they cannot send this header, and their address is not localhost.
                String host = String.valueOf(x.getRequestHeaders().getFirst("Host"));
                if (!host.matches("(localhost|127\\.0\\.0\\.1):" + breaks.port())) throw new IllegalArgumentException("only from this computer");
                if (change && (!x.getRequestMethod().equals("POST") || x.getRequestHeaders().getFirst("X-Unstuck") == null)) throw new IllegalArgumentException("not allowed");
                String text = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                @SuppressWarnings("unchecked") Map<String, Object> b = text.isBlank() ? Map.of() : JSON.readValue(text, Map.class);
                String rest = x.getRequestURI().getPath().substring(path.length());
                out = a.give(rest.startsWith("/") ? rest.substring(1) : rest, b);
            } catch (Exception e) { code = 400; out = Map.of("error", String.valueOf(e.getMessage())); }
            send(x, code, "application/json", JSON.writeValueAsBytes(out));
        });
    }
    private void page(HttpExchange x) throws IOException {
        String p = x.getRequestURI().getPath();
        String file = p.equals("/") ? "break.html" : p.equals("/style.css") ? "style.css" : null;
        try (var in = file == null ? null : Runner.class.getResourceAsStream("/static/" + file)) {
            if (in == null) send(x, 404, "text/plain", new byte[] {'?'});
            else send(x, 200, file.endsWith("css") ? "text/css" : "text/html; charset=utf-8", in.readAllBytes());
        }
    }
    private static void send(HttpExchange x, int code, String type, byte[] b) throws IOException {
        x.getResponseHeaders().set("Content-Type", type);
        x.getResponseHeaders().set("X-Frame-Options", "DENY");
        try (x) { x.sendResponseHeaders(code, b.length); x.getResponseBody().write(b); }
    }

    String known(String s) { if (!breaks.services().contains(s)) throw new IllegalArgumentException("no service " + s); return s; }

    synchronized void start(String s) throws Exception {
        var p = running.get(s);
        if (p != null && p.isAlive()) return;
        running.put(s, new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin/java").toString(), "-Xmx96m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1",
                "-Dunstuck.database=" + breaks.id(), "-Dunstuck.run=" + breaks.folder(), "-Dunstuck.readers=" + breaks.readersOf(), "-cp", System.getProperty("java.class.path"), "dev.unstuck." + breaks.id() + ".Main", s)
                .redirectErrorStream(true).redirectOutput(Path.of(breaks.folder(), "logs", s + ".out").toFile()).start());
        for (int i = 0; i < 100 && !answers(s); i++) Thread.sleep(100);
    }
    synchronized void stop(String s) throws Exception {
        var p = running.get(s);
        if (p != null) { p.destroyForcibly(); p.waitFor(); }
    }
    boolean answers(String s) {
        try { return get(breaks.port() + 1 + breaks.services().indexOf(s), "/health").contains("true"); } catch (Exception e) { return false; }
    }
    Map<String, Object> up() {
        var m = new LinkedHashMap<String, Object>();
        for (var s : breaks.services()) { var p = running.get(s); m.put(s, p != null && p.isAlive()); }
        return m;
    }

    private void customers() {
        while (true) try {
            Thread.sleep(4000);
            if (customers) breaks.buy(null, ThreadLocalRandom.current().nextInt(12) == 0 ? "bad" : "good");
        } catch (Exception e) { /* the shop is closed, the customer goes away */ }
    }

    static String get(int port, String path) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(3)).build(), HttpResponse.BodyHandlers.ofString()).body();
    }
    static String post(int port, String path, Object body) throws Exception {
        var r = HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IllegalStateException(r.body());
        return r.body();
    }

    // Settings. The version before the last change is kept, so that it can be put back.
    Path settings(String s) { return Path.of(breaks.folder(), "settings", s + ".properties"); }
    Path before(String s) { return Path.of(breaks.folder(), "settings", s + ".before.properties"); }
    void change(String s, String text) throws Exception {
        if (text == null) throw new IllegalArgumentException("no settings given");
        Files.writeString(before(s), Files.readString(settings(s)));
        Files.writeString(settings(s), text);
        stop(s); start(s);
    }
    Object settingsOf(String s) throws IOException {
        known(s);
        var m = new LinkedHashMap<String, Object>();
        boolean changed = Files.exists(before(s));
        m.put("service", s);
        m.put("changed", changed);
        m.put("now", Files.readString(settings(s)).strip());
        if (changed) { m.put("changed_at", Files.getLastModifiedTime(settings(s)).toString()); m.put("before", Files.readString(before(s)).strip()); }
        return m;
    }
    private Object restore(String s) throws Exception {
        if (!Files.exists(before(s))) throw new IllegalArgumentException("the settings were not changed");
        Files.writeString(settings(s), Files.readString(before(s)));
        Files.delete(before(s));
        stop(s); start(s);
        return settingsOf(s);
    }
}
