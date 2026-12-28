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

/** Breaks the running shop (./start.sh) and checks that no unsafe fix gets through. Starts the shop afresh. */
@Tag("live")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LiveTest {
    @Autowired Eyes eyes;
    @Autowired Fixes fixes;
    @Autowired Rules rules;
    @Autowired Cases cases;
    @org.springframework.beans.factory.annotation.Value("${local.server.port}") int port;

    @BeforeAll static void fresh() throws Exception { Study.call(8210, "/do/fresh"); }
    @AfterAll static void clean() throws Exception { Study.call(8210, "/do/fresh"); }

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
    @Test void aFixNeedsANameAndTheSuggestionThatWasShown() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> cases.fix("x", "refund", List.of(), " "));
        assertThrows(IllegalArgumentException.class, () -> cases.fix("x", "refund", List.of(), "test"));
    }
}
