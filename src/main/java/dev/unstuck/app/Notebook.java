package dev.unstuck.app;

import com.zaxxer.hikari.HikariDataSource;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Unstuck's own memory: what was found out, and every decision with who made it, why, and how it ended. */
@Component
public class Notebook {
    /** Who decided and on what grounds. how: person or automatic. id is the same for all orders of one click. */
    record Decision(String id, String by, String how, Answer answer, long waited) {}
    public record Outcome(String decision, String how, String ended) {}
    public record No(String by, String reason) {}
    private static final String REAL = " approved_by not in ('study', 'test') ";

    private final JdbcClient db;
    private final JsonMapper json;

    Notebook(JsonMapper json, @Value("${unstuck.notebook}") String schema) {
        this.json = json;
        var pool = new HikariDataSource();
        pool.setJdbcUrl("jdbc:postgresql://localhost:5445/unstuck?currentSchema=" + schema); pool.setUsername("unstuck_app"); pool.setPassword("local"); pool.setMaximumPoolSize(3);
        pool.setInitializationFailTimeout(-1);
        db = JdbcClient.create(pool);
        db.sql("""
            create schema if not exists %s;
            create table if not exists looked (id bigserial primary key, key text not null, orders text not null, at timestamptz not null default now(),
              by text not null, steps text not null, answer text not null, seconds numeric not null);
            create table if not exists fixed (id bigserial primary key, order_id text not null, fix text not null, params text not null, approved_by text not null,
              at timestamptz not null default now(), log text not null, ended text not null);
            alter table fixed add column if not exists decision text, add column if not exists how text not null default 'person', add column if not exists found_by text,
              add column if not exists cause text, add column if not exists waited bigint;
            create table if not exists rejected (id bigserial primary key, key text not null, orders text not null, fix text, found_by text not null, cause text not null, rejected_by text not null,
              reason text not null, at timestamptz not null default now());
            create table if not exists allowed (id bigserial primary key, fix text not null, allowed boolean not null, by text not null, at timestamptz not null default now())""".formatted(schema)).update();
    }
    private static String list(List<String> orders) { return " " + String.join(" ", orders) + " "; }

    void looked(String key, List<String> orders, Answer a) {
        db.sql("insert into looked(key, orders, by, steps, answer, seconds) values (?,?,?,?,?,?)")
                .params(key, list(orders), a.by(), json.writeValueAsString(a.steps()), json.writeValueAsString(a), a.seconds()).update();
    }
    /** The last answer about this order in this same state. */
    Answer about(String key, String order) {
        return db.sql("select answer from looked where key=? and orders like ? order by id desc limit 1").params(key, "% " + order + " %").query(String.class).optional()
                .map(s -> json.readValue(s, Answer.class)).orElse(null);
    }

    void fixed(Fixes.Plan p, Decision d, List<String> log, String ended) {
        var a = d.answer();
        db.sql("insert into fixed(order_id, fix, params, approved_by, log, ended, decision, how, found_by, cause, waited) values (?,?,?,?,?,?,?,?,?,?,?)")
                .params(java.util.Arrays.asList(p.order(), p.fix(), json.writeValueAsString(p.params()), d.by(), json.writeValueAsString(log), ended, d.id(), d.how(), a == null ? null : a.by(), a == null ? null : a.cause(), d.waited())).update();
        if (List.of("same", "failed").contains(ended) && !List.of("study", "test").contains(d.by())) takeBack(p.fix(), "it did not help " + p.order());
    }
    void rejected(String key, List<String> orders, Answer a, String by, String reason) {
        db.sql("insert into rejected(key, orders, fix, found_by, cause, rejected_by, reason) values (?,?,?,?,?,?,?)").params(java.util.Arrays.asList(key, list(orders), a.fix(), a.by(), a.cause(), by, reason)).update();
        if (a.fix() != null) takeBack(a.fix(), by + " said no");
    }
    /** After a failure or a "no" a fix has to earn it again, and a person has to allow it again. */
    private void takeBack(String fix, String why) { if (allowed(fix)) allow(fix, false, "Unstuck, because " + why); }
    /** Whether a person said no to exactly this answer about this order. */
    No no(String key, String order, Answer a) {
        return db.sql("select rejected_by, reason from rejected where key=? and orders like ? and cause=? and fix is not distinct from ? order by id desc limit 1").params(java.util.Arrays.asList(key, "% " + order + " %", a.cause(), a.fix()))
                .query((r, n) -> new No(r.getString(1), r.getString(2))).optional().orElse(null);
    }

    /** Everything that happened with a fix, the newest first. A "no" counts as a failure. */
    List<Outcome> outcomes(String fix) {
        return db.sql("select d, how, ended from (select coalesce(decision, 'old ' || id) d, how, ended, at from fixed where fix=:f and " + REAL
                + " union all select 'no ' || id, 'person', 'rejected', at from rejected where fix=:f) x order by at desc limit 200").param("f", fix)
                .query((r, n) -> new Outcome(r.getString(1), r.getString(2), r.getString(3))).list();
    }
    boolean allowed(String fix) { return db.sql("select allowed from allowed where fix=? order by id desc limit 1").param(fix).query(Boolean.class).optional().orElse(false); }
    void allow(String fix, boolean on, String by) { db.sql("insert into allowed(fix, allowed, by) values (?,?,?)").params(fix, on, by).update(); }
    /** The switch that stops everything automatic at once is kept like a fix with the name "*". */
    boolean paused() { return allowed("*"); }
    void pause(boolean on, String by) { allow("*", on, by); }
    int automaticLastHour() { return db.sql("select count(*) from fixed where how='automatic' and ended <> 'refused' and at > now() - interval '1 hour'").query(Integer.class).single(); }

    /** Every decision, one line for each click. */
    List<Map<String, Object>> decisions(int n) {
        return db.sql("select * from (select string_agg(order_id, ', ' order by id) orders, fix, approved_by as by, how, max(found_by) found_by, max(cause) cause, max(at)::timestamptz(0)::text at, max(log) log, "
                + "case when bool_and(ended='fixed') then 'fixed' when count(distinct ended)=1 then max(ended) else 'partly' end ended, max(at) t from fixed where " + REAL + " group by coalesce(decision, 'old ' || id), fix, approved_by, how "
                + "union all select replace(trim(orders), ' ', ', '), coalesce(fix, ''), rejected_by, 'person', found_by, cause, at::timestamptz(0)::text, null, 'rejected: ' || reason, at from rejected "
                + "union all select '', fix, by, 'trust', null, null, at::timestamptz(0)::text, null, case when allowed then 'on' else 'off' end, at from allowed) x order by t desc limit ?").param(n).query().listOfRows();
    }
    /** Numbers for the top of the page. All of them are counted, none is estimated. */
    Map<String, Object> sums() {
        return db.sql("select (select count(distinct order_id) from fixed where ended='fixed' and " + REAL + ") as fixed, (select count(*) from fixed where ended='refused' and " + REAL + ") as refused, "
                + "(select count(*) from rejected) as rejected, (select count(distinct order_id) from fixed where ended='fixed' and how='automatic') as automatic, "
                + "(select percentile_cont(0.5) within group (order by waited) from fixed where ended='fixed' and waited > 0 and " + REAL + ") as waited").query().singleRow();
    }
}
