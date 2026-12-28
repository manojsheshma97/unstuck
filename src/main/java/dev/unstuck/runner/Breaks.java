package dev.unstuck.runner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;

/** What every business that can be broken has in common. Real failures. None of them is pretended inside the shop's code. */
abstract class Breaks {
    interface Act { List<String> run() throws Exception; }
    /**
     * where: the place of the fault; two where both are a fair answer. fixes: what may rightly be done about it; "none" means a person must act.
     * known: Unstuck has a rule or guide for it. exam: kept aside, never used to improve the AI, only for the final test.
     */
    record Kind(String id, String title, boolean known, Set<String> where, Set<String> fixes, Act act) {}
    final List<String> did = new CopyOnWriteArrayList<>();
    final Runner shop;
    private Connection hung;

    Breaks(Runner shop) { this.shop = shop; }

    /** Also the name of its database and of the package with its programs. */
    abstract String id();
    /** Of the page to break it. Its programs have the next four. */
    abstract int port();
    /** Goes before the names of its readers, so that two businesses with a program of the same name do not share one. */
    String readersOf() { return id().equals("shop") ? "" : id() + "-"; }
    /** Where its logs and settings are kept. */
    abstract String folder();
    /** In the order of their ports. The last one belongs to another company. */
    abstract List<String> services();
    abstract String usual(String service);
    /** Every topic, and the program that reads it. */
    abstract Map<String, String> readers();
    abstract Map<String, String> words();
    abstract void database() throws Exception;
    abstract void stock() throws SQLException;
    abstract void repairDatabase() throws SQLException;
    abstract String buy(String note, String card) throws Exception;
    /** What many people do first: everything once more. */
    abstract void retry(String id) throws Exception;
    /** Many that ended well, to measure the speed. */
    abstract void fill(int from, int to) throws SQLException;
    /** Many that wait for an answer about the money, although it was taken. */
    abstract void pile(String letter, int n) throws SQLException;
    abstract List<Kind> kinds();
    abstract Set<String> exam();

    void resendAll(String id) { for (int port = port() + 1; port < port() + 4; port++) try { Runner.post(port, "/admin/resend/" + id, Map.of()); } catch (Exception e) { /* it is not running, or has nothing to say */ } }
    String order() throws Exception { return buy(null, "good"); }

    List<Map<String, Object>> shown() {
        return kinds().stream().map(k -> Map.<String, Object>of("id", k.id, "title", k.title, "known", k.known, "exam", exam().contains(k.id))).toList();
    }

    synchronized Object run(String id) throws Exception {
        boolean surprise = id.equals("surprise");
        var kinds = kinds();
        var k = surprise ? kinds.get(ThreadLocalRandom.current().nextInt(kinds.size())) : kinds.stream().filter(x -> x.id.equals(id)).findFirst().orElseThrow(() -> new IllegalArgumentException("no such failure"));
        var orders = k.act.run();
        did.add((surprise ? "Surprise: " : "") + k.title + " (" + String.join(", ", orders) + ")");
        if (surprise) return Map.of("orders", orders);
        return Map.of("orders", orders, "where", k.where, "fixes", k.fixes, "known", k.known, "title", k.title);
    }

    Connection open(String app) throws SQLException { return open(id(), app); }
    static Connection open(String database, String app) throws SQLException {
        return DriverManager.getConnection("jdbc:postgresql://localhost:5445/" + database + "?ApplicationName=" + app, "postgres", "local");
    }
    /** Anything goes: this is how a visitor breaks the data in a way nobody prepared. */
    List<Map<String, Object>> sql(String sql) throws SQLException {
        var out = new ArrayList<Map<String, Object>>();
        try (var c = open("a-person"); var s = c.createStatement()) {
            s.setQueryTimeout(20);
            if (!s.execute(sql)) return List.of(Map.of("rows changed", s.getUpdateCount()));
            var r = s.getResultSet();
            while (r.next() && out.size() < 50) {
                var m = new LinkedHashMap<String, Object>();
                for (int i = 1; i <= r.getMetaData().getColumnCount(); i++) m.put(r.getMetaData().getColumnLabel(i), String.valueOf(r.getObject(i)));
                out.add(m);
            }
        }
        return out;
    }
    void waitFor(String sql) throws Exception { for (int i = 0; i < 80 && sql(sql).isEmpty(); i++) Thread.sleep(100); }

    void hang(String table) throws SQLException {
        hung = open("monthly-report");
        hung.setAutoCommit(false);
        try (var s = hung.createStatement()) { s.execute("lock table " + table + " in share row exclusive mode"); }
    }
    boolean end(int pid) throws SQLException {
        return "true".equals(sql("select pg_terminate_backend(" + pid + ")::text as done").getFirst().get("done"));
    }

    // Messages
    private static final Map<String, Object> KAFKA = Map.of("bootstrap.servers", "localhost:9097");
    void topics() throws Exception {
        try (var a = Admin.create(KAFKA)) {
            var there = a.listTopics().names().get();
            a.createTopics(readers().keySet().stream().filter(t -> !there.contains(t)).map(t -> new NewTopic(t, 1, (short) 1)).toList()).all().get();
        }
    }
    /** Moves a stopped reader past everything, as happens when someone resets a reader by mistake. */
    void skipAll(String group, String topic) throws Exception {
        var p = new TopicPartition(topic, 0);
        try (var a = Admin.create(KAFKA)) {
            long end = a.listOffsets(Map.of(p, OffsetSpec.latest())).partitionResult(p).get().offset();
            for (int i = 0; ; i++) try { a.alterConsumerGroupOffsets(readersOf() + group, Map.of(p, new OffsetAndMetadata(end))).all().get(); return; }
            catch (Exception e) { if (i > 40) throw e; Thread.sleep(300); } // Kafka still waits for the stopped reader
        }
    }
    void write(String topic, String text) throws Exception {
        try (var p = new KafkaProducer<String, String>(KAFKA, new StringSerializer(), new StringSerializer())) { p.send(new ProducerRecord<>(topic, text)).get(); }
    }

    /** Puts the whole shop back as new. Order numbers go on, so old cases keep their meaning. */
    synchronized void fresh() throws Exception {
        for (var s : services()) shop.stop(s);
        if (hung != null) { try { hung.close(); } catch (SQLException e) { /* already ended */ } hung = null; }
        repairDatabase();
        stock();
        try (var a = Admin.create(KAFKA)) {
            for (var t : readers().keySet()) { // empty every topic, and let every reader begin at its end
                var p = new TopicPartition(t, 0);
                long end = a.listOffsets(Map.of(p, OffsetSpec.latest())).partitionResult(p).get().offset();
                a.deleteRecords(Map.of(p, org.apache.kafka.clients.admin.RecordsToDelete.beforeOffset(end))).all().get();
            }
        }
        for (var r : readers().entrySet()) skipAll(r.getValue(), r.getKey());
        for (var s : services()) {
            Files.writeString(shop.settings(s), usual(s));
            Files.deleteIfExists(shop.before(s));
            Files.deleteIfExists(Path.of(folder(), "logs", s + ".log"));
            shop.start(s);
        }
        did.clear();
    }
}
