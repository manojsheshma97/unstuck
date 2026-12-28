package dev.unstuck.service;

import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Executors;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import tools.jackson.databind.json.JsonMapper;

/** What every program of a business needs: its settings, log, database, web address and messages. */
public abstract class Service {
    public interface Handler { Object answer(String id, Map<String, Object> body) throws Exception; }
    /** An answer that is not "all went well". */
    public static class Refused extends RuntimeException { public Refused(String why) { super(why); } }

    protected static final JsonMapper JSON = new JsonMapper();
    protected final String name;
    protected final Properties settings = new Properties();
    private final Path log;
    private final HikariDataSource db;
    private final KafkaProducer<String, String> producer;
    private final HttpServer http;
    private volatile ConsumerRecord<String, String> stuckOn;
    private volatile int tries;

    protected Service(String name, int port) throws IOException {
        this.name = name;
        settings.load(new StringReader(Files.readString(Path.of(System.getProperty("unstuck.run") + "/settings/" + name + ".properties"))));
        log = Path.of(System.getProperty("unstuck.run") + "/logs/" + name + ".log");
        var c = new HikariConfig();
        c.setJdbcUrl("jdbc:postgresql://localhost:5445/" + System.getProperty("unstuck.database") + "?ApplicationName=" + name);
        c.setUsername(name + "_app"); c.setPassword("local"); c.setMaximumPoolSize(3); c.setConnectionTimeout(5000);
        db = new HikariDataSource(c);
        producer = new KafkaProducer<>(Map.of("bootstrap.servers", "localhost:9097", "linger.ms", "0"), new StringSerializer(), new StringSerializer());
        http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        on("GET", "/health", (id, body) -> Map.of("service", name, "up", true));
        on("GET", "/admin/stuck", (id, body) -> stuck());
    }

    public void start() { http.start(); info("started"); }

    /** What came in, for a program that has to check who sent it. */
    protected record Request(String signature, String text) {}
    protected static final ThreadLocal<Request> REQUEST = new ThreadLocal<>();

    protected void on(String method, String path, Handler h) {
        http.createContext(path, x -> {
            int code = 200;
            Object out;
            try {
                if (!x.getRequestMethod().equals(method)) throw new Refused("use " + method);
                String text = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                @SuppressWarnings("unchecked") Map<String, Object> body = text.isBlank() ? Map.of() : JSON.readValue(text, Map.class);
                String rest = x.getRequestURI().getPath().substring(path.length());
                REQUEST.set(new Request(x.getRequestHeaders().getFirst("X-Signature"), text));
                out = h.answer(rest.startsWith("/") ? rest.substring(1) : rest, body);
            } catch (Refused e) { code = 409; out = Map.of("error", e.getMessage());
            } catch (Exception e) { code = 500; out = Map.of("error", String.valueOf(e.getMessage())); error(e.toString()); }
            byte[] b = JSON.writeValueAsBytes(out);
            x.getResponseHeaders().set("Content-Type", "application/json");
            try (x) { x.sendResponseHeaders(code, b.length); x.getResponseBody().write(b); }
            catch (IOException e) { info("the caller had already hung up on " + path); }
        });
    }

    protected void info(String s) { line("INFO ", s); }
    protected void warn(String s) { line("WARN ", s); }
    protected void error(String s) { line("ERROR", s.replace('\n', ' ')); }
    private synchronized void line(String level, String s) {
        try { Files.writeString(log, OffsetDateTime.now().truncatedTo(ChronoUnit.MILLIS) + " " + level + " " + s + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND); }
        catch (IOException e) { System.err.println(s); }
    }

    protected int change(String sql, Object... args) throws SQLException {
        try (var c = db.getConnection(); var p = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
            return p.executeUpdate();
        }
    }
    protected Map<String, Object> row(String sql, Object... args) throws SQLException {
        var all = rows(sql, args);
        return all.isEmpty() ? null : all.getFirst();
    }
    protected List<Map<String, Object>> rows(String sql, Object... args) throws SQLException {
        try (var c = db.getConnection(); var p = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
            var out = new ArrayList<Map<String, Object>>();
            try (var r = p.executeQuery()) {
                while (r.next()) {
                    var m = new LinkedHashMap<String, Object>();
                    for (int i = 1; i <= r.getMetaData().getColumnCount(); i++) m.put(r.getMetaData().getColumnLabel(i), r.getObject(i));
                    out.add(m);
                }
            }
            return out;
        }
    }

    protected void send(String topic, String key, Map<String, ?> message) throws Exception {
        producer.send(new ProducerRecord<>(topic, key, JSON.writeValueAsString(message))).get();
        info("sent " + topic + " for " + key);
    }

    public interface Reader { void read(String topic, Map<String, Object> message) throws Exception; }

    /** Reads messages one after another. With keepTrying a bad message is tried for ever, otherwise it is skipped after three tries. */
    protected void listen(List<String> topics, boolean keepTrying, Reader reader) {
        Thread.ofPlatform().name("messages").start(() -> {
            try (var consumer = new KafkaConsumer<>(Map.<String, Object>of("bootstrap.servers", "localhost:9097", "group.id", System.getProperty("unstuck.readers", "") + name,
                    "enable.auto.commit", "false", "auto.offset.reset", "earliest", "session.timeout.ms", "6000"), new StringDeserializer(), new StringDeserializer())) {
                consumer.subscribe(topics);
                while (true) for (var r : consumer.poll(Duration.ofMillis(300))) {
                    for (tries = 1; ; tries++) {
                        try {
                            @SuppressWarnings("unchecked") Map<String, Object> m = JSON.readValue(r.value(), Map.class);
                            reader.read(r.topic(), m);
                            break;
                        } catch (Exception e) {
                            if (tries <= 3 || tries % 20 == 0) error("cannot handle message " + r.offset() + " of " + r.topic() + " (try " + tries + "): " + e.getMessage());
                            stuckOn = r;
                            if (keepTrying ? skipAsked(r) : tries >= 3) { warn("skipped message " + r.offset() + " of " + r.topic()); break; }
                            Thread.sleep(keepTrying ? 1000 : 200);
                        }
                    }
                    stuckOn = null;
                    consumer.commitSync(Map.of(new TopicPartition(r.topic(), r.partition()), new OffsetAndMetadata(r.offset() + 1)));
                }
            } catch (Exception e) { error("stopped reading messages: " + e); }
        });
    }

    private volatile long skip = -1;
    private boolean skipAsked(ConsumerRecord<String, String> r) throws SQLException {
        if (skip != r.offset()) return false;
        change("insert into " + name + ".set_aside(topic, place, body) values (?,?,?)", r.topic(), r.offset(), r.value());
        skip = -1;
        return true;
    }
    protected Object skipStuck() {
        var r = stuckOn;
        if (r == null || tries < 3) throw new Refused("no message is stuck");
        skip = r.offset();
        return Map.of("skipping", r.offset());
    }
    private Map<String, Object> stuck() {
        var r = stuckOn;
        if (r == null) return Map.of("stuck", false);
        boolean readable = true;
        try { JSON.readValue(r.value(), Map.class); } catch (Exception e) { readable = false; }
        return Map.of("stuck", tries >= 3, "topic", r.topic(), "message", r.offset(), "tries", tries, "readable", readable);
    }
}
