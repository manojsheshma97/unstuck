package dev.unstuck.app;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Everything Unstuck can see. Nothing in here can change anything. */
@Component
public class Eyes {
    public record Order(String id, int amount, Instant since, Instant moved, List<String> steps, boolean ok, boolean ended) {}

    private final Shop shop;
    private final JsonMapper json;
    private final HikariDataSource pool = new HikariDataSource();
    private final JdbcClient db;
    private final Admin kafka;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    Eyes(Shop shop, JsonMapper json) {
        this.shop = shop;
        this.json = json;
        pool.setJdbcUrl(shop.database().url()); pool.setUsername(shop.database().user()); pool.setPassword(shop.database().password());
        pool.setMaximumPoolSize(4); pool.setReadOnly(true); pool.setConnectionTimeout(5000); pool.setInitializationFailTimeout(-1);
        db = JdbcClient.create(pool);
        kafka = Admin.create(Map.of("bootstrap.servers", shop.kafka(), "default.api.timeout.ms", "5000", "request.timeout.ms", "4000"));
    }

    List<Order> unfinished() { return journey("not ok and (moved < now() - interval '" + shop.stuckAfterSeconds() + " seconds')"); }
    Order order(String id) { var l = journeyOf(id); return l.isEmpty() ? null : l.getFirst(); }
    private List<Order> journeyOf(String id) { return db.sql("select * from (" + shop.journey() + ") j where id = :id").param("id", id).query(Eyes::read).list(); }
    private List<Order> journey(String which) { return db.sql("select * from (" + shop.journey() + ") j where " + which + " order by since limit 500").query(Eyes::read).list(); }
    private static Order read(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Order(r.getString("id"), r.getInt("amount"), r.getObject("since", OffsetDateTime.class).toInstant(), r.getObject("moved", OffsetDateTime.class).toInstant(),
                List.of(r.getString("step1"), r.getString("step2"), r.getString("step3")), r.getBoolean("ok"), r.getBoolean("ended"));
    }
    Map<String, Object> counts() { return db.sql("select count(*) as all, count(*) filter (where ok) as good from (" + shop.journey() + ") j").query().singleRow(); }

    /** The tables and columns, so that the AI does not have to guess them. */
    String tables() {
        return db.sql("select table_schema || '.' || table_name || '(' || string_agg(column_name, ', ' order by ordinal_position) || ')' from information_schema.columns where table_schema in (:s) group by table_schema, table_name order by 1")
                .param("s", shop.database().schemas()).query(String.class).list().stream().collect(Collectors.joining("\n"));
    }

    /** Any question the AI wants to ask. The database role can only read, so a wrong or tricked question does no harm. */
    String sql(String question) {
        String q = question.strip().replaceAll(";\\s*$", "");
        if (q.contains(";")) return "Error: one question at a time.";
        if (!q.toLowerCase(Locale.ROOT).matches("(?s)(select|with)\\b.*")) return "Error: only questions that begin with select or with.";
        try {
            return ask(pool.getConnection(), q);
        } catch (Exception e) { return "Error: " + String.valueOf(e.getMessage()).lines().findFirst().orElse(""); }
    }
    private String ask(java.sql.Connection c, String q) throws Exception {
        try (c; var s = c.createStatement()) {
            s.setMaxRows(20);
            var r = s.executeQuery(q);
            var out = new ArrayList<Map<String, Object>>();
            while (r.next()) {
                var m = new LinkedHashMap<String, Object>();
                for (int i = 1; i <= r.getMetaData().getColumnCount(); i++) {
                    if (r.getObject(i) == null) continue; // says nothing, and would make the answer long
                    var v = String.valueOf(r.getObject(i));
                    m.put(r.getMetaData().getColumnLabel(i), v.length() > 160 ? v.substring(0, 160) + "…" : v);
                }
                out.add(m);
            }
            return out.isEmpty() ? "No rows." : out.stream().map(Object::toString).collect(Collectors.joining("\n"));
        }
    }

    boolean yes(String sql, Map<String, Object> params) {
        var q = db.sql(sql);
        for (var p : params.entrySet()) if (sql.contains(":" + p.getKey())) q = q.param(p.getKey(), p.getValue());
        return Boolean.TRUE.equals(q.query(Boolean.class).optional().orElse(false));
    }

    String logs(String program, String contains, int last) {
        var p = shop.program(program);
        if (p == null) return "Error: no program " + program + ".";
        try (var lines = Files.lines(Path.of(p.log()))) {
            String want = contains == null ? "" : contains.toLowerCase(Locale.ROOT);
            var l = lines.filter(x -> x.toLowerCase(Locale.ROOT).contains(want)).toList();
            var shown = l.subList(Math.max(0, l.size() - last), l.size());
            return shown.isEmpty() ? "No lines" + (want.isEmpty() ? "." : " with \"" + contains + "\".") : String.join("\n", shown);
        } catch (IOException e) { return "This program has written no log."; }
    }

    boolean up(String url) {
        try { return http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(2)).build(), HttpResponse.BodyHandlers.discarding()).statusCode() == 200; }
        catch (Exception e) { return false; }
    }
    JsonNode get(String url) throws Exception {
        var r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(4)).build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IOException("answered " + r.statusCode());
        return json.readTree(r.body());
    }
    String programs() {
        return shop.services().stream().map(s -> s.name() + ": " + (up(s.health()) ? "running" : "NOT running") + ", " + waiting().getOrDefault(s.name(), 0L) + " messages waiting to be read").collect(Collectors.joining("\n"));
    }
    String settings(String program) {
        var p = shop.program(program);
        if (p == null) return "Error: no program " + program + ".";
        try { return get(p.settings()).toString(); } catch (Exception e) { return "Error: " + e.getMessage(); }
    }
    String bank(String order) {
        if (order == null || !order.matches("[A-Za-z0-9-]{1,40}")) return "Error: which order?";
        try { return get(shop.bank().replace("{order}", order)).toString(); } catch (Exception e) { return "The bank did not answer."; }
    }

    /** How many messages each program has not read yet. */
    Map<String, Long> waiting() {
        var out = new LinkedHashMap<String, Long>();
        try {
            var ends = kafka.listOffsets(shop.topics().stream().collect(Collectors.toMap(t -> new TopicPartition(t, 0), t -> OffsetSpec.latest()))).all().get();
            for (var s : shop.services()) {
                long n = 0;
                for (var e : kafka.listConsumerGroupOffsets(s.name()).partitionsToOffsetAndMetadata().get().entrySet())
                    if (e.getValue() != null && ends.containsKey(e.getKey())) n += Math.max(0, ends.get(e.getKey()).offset() - e.getValue().offset());
                out.put(s.name(), n);
            }
        } catch (Exception e) { /* the messages cannot be reached: nothing is known */ }
        return out;
    }
    public record Stop(String program, boolean up, Long waiting) {}
    /** The programs in the order in which a healthy order passes them. waiting is null when nobody knows. */
    List<Stop> stops() {
        var w = waiting();
        return shop.services().stream().map(s -> new Stop(s.name(), up(s.health()), w.get(s.name()))).toList();
    }
    /** What an engineer would put together by hand from five windows. */
    String timeline(String order) {
        if (order == null || order.length() < 3) return "Error: which " + shop.thing() + "?";
        var all = new ArrayList<Map.Entry<Instant, String>>();
        var silent = new ArrayList<String>();
        for (var t : shop.topics()) for (var l : messages(t, order).split("\n")) if (l.startsWith("message "))
            all.add(Map.entry(OffsetDateTime.parse(l.split(" ")[3].replaceFirst(":$", "")).toInstant(), "[topic " + t + "] " + l));
        for (var s : shop.services()) {
            var lines = logs(s.name(), order, 20);
            if (lines.startsWith("No lines")) silent.add(s.name());
            else for (var l : lines.split("\n")) all.add(Map.entry(OffsetDateTime.parse(l.split(" ")[0]).toInstant(), "[log of " + s.name() + "] " + l));
        }
        all.sort(Map.Entry.comparingByKey());
        return all.stream().map(Map.Entry::getValue).collect(Collectors.joining("\n")) + "\nNever mentioned in the log of: " + (silent.isEmpty() ? "nobody, all programs know it" : String.join(", ", silent));
    }
    String blocked() {
        var a = sql("select w.pid as waiting_pid, w.application_name as waiting_program, b.pid as blocking_pid, b.application_name as blocking_program, b.state as blocking_state, b.state_change as since, b.query as last_question from pg_stat_activity w join pg_stat_activity b on b.pid = any(pg_blocking_pids(w.pid))");
        return a.equals("No rows.") ? "No session waits for another." : a;
    }
    /** The sessions that hold others up. */
    List<Integer> holders() {
        return java.util.regex.Pattern.compile("blocking_pid=(\\d+)").matcher(blocked()).results().map(m -> Integer.valueOf(m.group(1))).distinct().toList();
    }
    String messages(String topic, String contains) {
        if (!shop.topics().contains(topic)) return "Error: no topic " + topic + ". There are " + shop.topics() + ".";
        try (var c = new KafkaConsumer<>(Map.<String, Object>of("bootstrap.servers", shop.kafka(), "default.api.timeout.ms", "5000"), new StringDeserializer(), new StringDeserializer())) {
            var p = new TopicPartition(topic, 0);
            long end = c.endOffsets(List.of(p)).get(p), from = Math.max(c.beginningOffsets(List.of(p)).get(p), end - 500);
            c.assign(List.of(p));
            c.seek(p, from);
            var found = new ArrayList<String>();
            long stop = System.currentTimeMillis() + 4000;
            while (c.position(p) < end && System.currentTimeMillis() < stop) for (var r : c.poll(Duration.ofMillis(200)))
                if (contains == null || r.value().contains(contains)) found.add("message " + r.offset() + " at " + OffsetDateTime.ofInstant(Instant.ofEpochMilli(r.timestamp()), java.time.ZoneId.systemDefault()) + ": " + r.value());
            return found.isEmpty() ? "No such message in " + topic + "." : String.join("\n", found.subList(Math.max(0, found.size() - 12), found.size()));
        } catch (Exception e) { return "Error: " + e.getMessage(); }
    }

    String guideTitles() {
        try (var files = Files.list(Path.of("guides"))) {
            var out = new ArrayList<String>();
            for (var f : files.filter(f -> f.toString().endsWith(".md")).sorted().toList()) out.add("- " + Files.readAllLines(f).getFirst().replaceFirst("^#\\s*", ""));
            return String.join("\n", out);
        } catch (IOException e) { return "none"; }
    }
    String guides(String words) {
        try (var files = Files.list(Path.of("guides"))) {
            var wanted = List.of(String.valueOf(words).toLowerCase(Locale.ROOT).split("\\W+"));
            record Hit(long score, String text) {}
            return files.filter(f -> f.toString().endsWith(".md")).map(f -> {
                try { var t = Files.readString(f); var low = t.toLowerCase(Locale.ROOT); return new Hit(wanted.stream().filter(w -> w.length() > 3 && low.contains(w)).count(), t); }
                catch (IOException e) { return new Hit(0, ""); }
            }).filter(h -> h.score > 0).sorted((a, b) -> Long.compare(b.score, a.score)).limit(2).map(Hit::text).collect(Collectors.collectingAndThen(Collectors.joining("\n"), s -> s.isEmpty() ? "No guide about this." : s));
        } catch (IOException e) { return "No guides."; }
    }
}
