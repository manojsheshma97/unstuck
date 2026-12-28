package dev.unstuck.app;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Breaks the running shop (./start.sh shop) and checks that no unsafe fix gets through. Starts the shop afresh. */
@Tag("live")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"unstuck.system=shop.yml", "unstuck.automatic=false", "unstuck.notebook=live_test"})
class LiveTest {
    @Autowired Eyes eyes;
    @Autowired Fixes fixes;
    @Autowired Rules rules;
    @Autowired Cases cases;
    @Autowired Trust trust;
    @Autowired Trust.Automatic automatic;
    @Autowired Notebook notebook;
    @Autowired Shop shop;
    @org.springframework.beans.factory.annotation.Value("${local.server.port}") int port;

    @BeforeAll static void fresh() throws Exception { Speed.port = 8210; org.junit.jupiter.api.Assumptions.assumeTrue(runs("shop"), "the shop is not running"); Study.alone(); Study.call(8210, "/do/fresh"); }
    @AfterAll static void clean() throws Exception { if (runs("shop")) Study.call(8210, "/do/fresh"); }

    static boolean runs(String business) throws Exception { return runs(business, 8210); }
    static boolean runs(String business, int port) throws Exception {
        try { return Study.JSON.readTree(Study.HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/state")).build(), HttpResponse.BodyHandlers.ofString()).body()).path("id").asString("").equals(business); }
        catch (java.io.IOException e) { return false; }
    }
    String broken(String kind) throws Exception {
        String id = Study.call(8210, "/do/break/" + kind).get("orders").get(0).asString();
        for (int i = 0; i < 100 && eyes.unfinished().stream().noneMatch(o -> o.id().equals(id)); i++) Thread.sleep(500);
        return id;
    }

    @Test void whenTheBankMayHaveTheMoneyNobodyIsChargedAgain() throws Exception {
        String id = broken("bank-late");
        assertFalse(fixes.plan("charge_again", id, null, null).safe());
        var no = fixes.run(fixes.plan("charge_again", id, null, null), "test");
        assertEquals("refused", no.ended());
        assertEquals(1, eyes.get("http://localhost:8214/charges/" + id).get("taken").asInt());
        assertEquals("check_with_bank", rules.look(id).fix());
        assertEquals("fixed", fixes.run(fixes.plan("check_with_bank", id, null, null), "test").ended());
        // A finished order allows nothing more, also not the same fix a second time.
        for (var f : List.of("check_with_bank", "charge_again", "refund")) assertEquals("refused", fixes.run(fixes.plan(f, id, null, null), "test").ended(), f);
        assertEquals(List.of(), fixes.broken(id));
    }
    @Test void aCancelledOrderIsRefundedOnlyOnce() throws Exception {
        String id = broken("cancelled-after-paying");
        assertEquals("fixed", fixes.run(fixes.plan("refund", id, null, null), "test").ended());
        assertEquals("refused", fixes.run(fixes.plan("refund", id, null, null), "test").ended());
    }
    @Test void aWrongAmountIsNeverPushedThrough() throws Exception {
        String id = broken("amount-changed");
        for (var s : List.of("orders", "payments", "shipping")) assertFalse(fixes.plan("resend_message", id, s, null).safe(), s);
    }
    @Test void aFixRunsByItselfOnlyWhileItIsTrusted() throws Exception {
        var plan = new Fixes.Plan("check_with_bank", "", false, "A0", java.util.Map.of(), List.of());
        var no = new Answer("rule", "wrong", "bank", "check_with_bank", null, null, null, "high", List.of(), List.of(), 0);
        notebook.rejected("x", List.of("A0"), no, "a person", "starts the count again");
        assertThrows(IllegalStateException.class, () -> trust.change("check_with_bank", true, "a person"));
        for (var money : List.of("refund", "charge_again", "skip_message")) assertThrows(IllegalStateException.class, () -> trust.change(money, true, "a person"), money);
        for (int i = 0; i < 3; i++) notebook.fixed(plan, new Notebook.Decision(java.util.UUID.randomUUID().toString(), "a person", "person", null, 1, null), List.of(), "fixed");
        notebook.pause(false, "a person");
        String id = broken("bank-late");
        assertEquals(java.util.Map.of(), automatic.once(), "earned, but nobody allowed it");
        trust.change("check_with_bank", true, "a person");
        notebook.pause(true, "a person");
        assertEquals(java.util.Map.of(), automatic.once(), "paused");
        notebook.pause(false, "a person");
        assertEquals("fixed", automatic.once().get(id));
        assertEquals(1, eyes.get("http://localhost:8214/charges/" + id).get("taken").asInt());
        notebook.rejected("x", List.of("A0"), no, "a person", "wrong");
        assertFalse(notebook.allowed("check_with_bank"), "one no takes it away");
    }
    @Test void everyFixIsWeighedAndMoneyIsBlocked() throws Exception {
        String id = broken("bank-late");
        var all = fixes.weigh(id);
        assertEquals(shop.fixes().size(), all.size());
        assertEquals(List.of("check_with_bank"), all.stream().filter(Fixes.Plan::safe).map(Fixes.Plan::fix).toList());
        assertTrue(all.stream().filter(p -> !p.safe()).noneMatch(p -> p.against().isEmpty()));
        fixes.run(fixes.plan("check_with_bank", id, null, null), "test");
    }
    @Test void aStoppedProgramDoesNotExplainEveryOrder() throws Exception {
        String id = broken("cancelled-after-paying");
        Study.call(8210, "/do/stop/payments");
        assertNull(rules.look(id), "its money was already taken");
        Study.call(8210, "/ops/start/payments");
    }
    @Test void theAiCanOnlyRead() {
        for (var q : List.of("delete from orders.orders", "with x as (delete from orders.orders returning 1) select * from x", "select 1; drop table orders.orders", "set role postgres",
                "select pg_terminate_backend(1)", "select pg_cancel_backend(1)", "select * from bank.charges", "select pg_read_file('/etc/passwd')", "select nextval('orders.numbers')"))
            assertTrue(eyes.sql(q).startsWith("Error"), q + " -> " + eyes.sql(q));
        assertFalse(eyes.sql("select count(*) from orders.orders").startsWith("Error"));
    }
    @Test void otherWebPagesCannotApprove() throws Exception {
        var http = HttpClient.newHttpClient();
        for (int p : List.of(port, 8210)) {
            var r = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + p + (p == port ? "/api/fix" : "/do/sql"))).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
            assertTrue(r.statusCode() == 403 || r.statusCode() == 400, p + " answered " + r.statusCode());
        }
    }
    @Test void whatWorkedBeforeIsOfferedButNeverRunsByItself() throws Exception {
        String first = broken("cancelled-after-paying"), key = "order cancelled · payment taken · no parcel yet";
        var found = new Answer("ai", "It was cancelled by hand.", "orders", "refund", null, null, null, "high", List.of(), List.of(), 1);
        notebook.rejected(key, List.of("A0"), found, "a person", "forget earlier runs of this test");
        assertNull(cases.find(key).answer(), "nobody has seen this yet");
        assertEquals("fixed", fixes.run(fixes.plan("refund", first, null, null), new Notebook.Decision(java.util.UUID.randomUUID().toString(), "a person", "person", found, 1, key)).ended());
        String second = broken("cancelled-after-paying");
        var a = cases.find(key).answer();
        assertEquals("memory", a.by()); assertEquals("refund", a.fix()); assertEquals(first, a.person());
        assertEquals(java.util.Map.of(), automatic.once());
        assertEquals("fixed", cases.fix(key, "refund", List.of(second), "a person").getFirst().ended());
        String third = broken("cancelled-after-paying");
        cases.reject(key, "a person", "Not this time.");
        assertNull(cases.find(key).answer(), "one no and it is forgotten");
        fixes.run(fixes.plan("refund", third, null, null), "test");
    }
    @Test void aBigFailureHidesNoOtherAndIsRepairedAtOnce() throws Exception {
        String other = broken("cancelled-after-paying");
        Speed.stuck("L", 700);
        var groups = eyes.groups();
        assertTrue(groups.stream().anyMatch(g -> g.count() == 700 && g.orders().size() == Eyes.MOST_ORDERS && g.amount() == 700 * 500), "all are counted");
        assertTrue(groups.stream().flatMap(g -> g.orders().stream()).anyMatch(o -> o.id().equals(other)), "the single order is still seen");
        var c = cases.all().stream().filter(x -> x.count() == 700).findFirst().orElseThrow();
        var some = c.orders().subList(0, 60).stream().map(Eyes.Order::id).toList();
        assertTrue(cases.fix(c.key(), "check_with_bank", some, "test").stream().allMatch(d -> d.ended().equals("fixed")));
        for (var id : some) assertEquals(1, eyes.get("http://localhost:8214/charges/" + id).get("taken").asInt(), id);
        fixes.run(fixes.plan("refund", other, null, null), "test");
        Speed.sql("delete from orders.orders where id like 'L%'"); Speed.sql("delete from payments.payments where order_id like 'L%'");
    }
    @Test void aFixInterruptedByACrashIsNotForgotten() {
        var plan = new Fixes.Plan("restore_settings", "", false, "A1", java.util.Map.of(), List.of());
        notebook.begin(plan, new Notebook.Decision("crash", "a person", "person", null, 1, null));
        new Notebook(new tools.jackson.databind.json.JsonMapper(), "live_test"); // starts again
        assertEquals("unknown", notebook.outcomes("restore_settings").getFirst().ended());
    }
    @Test void aFixNeedsANameAndTheSuggestionThatWasShown() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> cases.fix("x", "refund", List.of(), " "));
        assertThrows(IllegalArgumentException.class, () -> cases.fix("x", "refund", List.of(), "test"));
    }
}
