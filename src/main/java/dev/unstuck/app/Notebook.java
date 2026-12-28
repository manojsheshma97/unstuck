package dev.unstuck.app;

import com.zaxxer.hikari.HikariDataSource;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Unstuck's own memory: what was found out, and every fix with who approved it. */
@Component
public class Notebook {
    private final JdbcClient db;
    private final JsonMapper json;

    Notebook(JsonMapper json) {
        this.json = json;
        var pool = new HikariDataSource();
        pool.setJdbcUrl("jdbc:postgresql://localhost:5445/unstuck"); pool.setUsername("unstuck_app"); pool.setPassword("local"); pool.setMaximumPoolSize(3);
        pool.setInitializationFailTimeout(-1);
        db = JdbcClient.create(pool);
    }
    void looked(String key, List<String> orders, Answer a) {
        db.sql("insert into looked(key, orders, by, steps, answer, seconds) values (?,?,?,?,?,?)")
                .params(key, " " + String.join(" ", orders) + " ", a.by(), json.writeValueAsString(a.steps()), json.writeValueAsString(a), a.seconds()).update();
    }
    /** The last answer about this order in this same state. */
    Answer about(String key, String order) {
        return db.sql("select answer from looked where key=? and orders like ? order by id desc limit 1").params(key, "% " + order + " %").query(String.class).optional()
                .map(s -> json.readValue(s, Answer.class)).orElse(null);
    }
    void fixed(Fixes.Plan p, String by, List<String> log, String ended) {
        db.sql("insert into fixed(order_id, fix, params, approved_by, log, ended) values (?,?,?,?,?,?)").params(p.order(), p.fix(), json.writeValueAsString(p.params()), by, json.writeValueAsString(log), ended).update();
    }
    List<Map<String, Object>> history(int n) { return db.sql("select order_id, fix, approved_by, at::text, log, ended from fixed where approved_by not in ('study', 'test') order by id desc limit ?").param(n).query().listOfRows(); }
}
