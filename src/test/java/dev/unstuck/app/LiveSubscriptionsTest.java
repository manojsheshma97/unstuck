package dev.unstuck.app;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Breaks the running subscription business (./start.sh) and checks that no unsafe fix gets through. Starts it afresh. */
@Tag("live")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"unstuck.system=subscriptions.yml", "unstuck.automatic=false", "unstuck.notebook=live_subscriptions"})
class LiveSubscriptionsTest {
    @Autowired Eyes eyes;
    @Autowired Fixes fixes;
    @Autowired Rules rules;
    @Autowired Cases cases;
    @Autowired Shop shop;

    static boolean runs() throws Exception { return LiveTest.runs("subscriptions", 8220); }
    @BeforeAll static void fresh() throws Exception { Assumptions.assumeTrue(runs(), "the subscription business is not running"); Speed.port = 8220; Study.call(8220, "/do/fresh"); }
    @AfterAll static void clean() throws Exception { if (runs()) Study.call(8220, "/do/fresh"); }

    String broken(String kind) throws Exception {
        String id = Study.call(8220, "/do/break/" + kind).get("orders").get(0).asString();
        for (int i = 0; i < 100 && eyes.unfinished().stream().noneMatch(o -> o.id().equals(id)); i++) Thread.sleep(500);
        assertTrue(eyes.unfinished().stream().anyMatch(o -> o.id().equals(id)), kind + " did not get stuck: " + eyes.order(id));
        return id;
    }
    int taken(String id) throws Exception { return eyes.get(shop.outside().charges().replace("{order}", id)).get("taken").asInt(); }
    List<String> safe(String id) { return fixes.weigh(id).stream().filter(Fixes.Plan::safe).map(Fixes.Plan::fix).sorted().toList(); }
    String run(String fix, String id, String service) { return fixes.run(fixes.plan(fix, id, service, null), "test").ended(); }

    @Test void whenTheGatewayMayHaveTheMoneyNobodyPaysAgain() throws Exception {
        String id = broken("webhook-lost");
        assertEquals(List.of("check_with_gateway"), safe(id), "asking the customer again would take the money twice");
        assertEquals("check_with_gateway", rules.look(id).fix());
        assertEquals("fixed", run("check_with_gateway", id, null));
        assertEquals(List.of(), safe(id), "a finished one allows nothing more");
        assertEquals(1, taken(id));
        assertEquals(List.of(), fixes.broken(id));
    }
    @Test void aSecondPaymentIsGivenBackAndTheFirstIsKept() throws Exception {
        String id = broken("paid-twice");
        assertEquals(2, taken(id));
        assertEquals(List.of("refund_extra"), safe(id));
        assertEquals("fixed", run("refund_extra", id, null));
        assertEquals("refused", run("refund_extra", id, null));
        assertEquals(1, taken(id));
    }
    @Test void approvedMoneyIsCollectedOnce() throws Exception {
        String id = broken("approved-late");
        assertEquals(List.of("collect_payment"), safe(id));
        assertEquals("fixed", run("collect_payment", id, null));
        assertEquals("refused", run("collect_payment", id, null));
        assertEquals(1, taken(id));
    }
    @Test void aCancelledSubscriptionIsRefundedOnce() throws Exception {
        String id = broken("cancelled-after-paying");
        assertEquals("fixed", run("refund", id, null));
        assertEquals("refused", run("refund", id, null));
        assertEquals(0, taken(id));
    }
    @Test void aForgedMessageOpensNothing() throws Exception {
        String id = broken("bought-message-lost");
        for (var signature : List.of("", "0000")) {
            var r = Study.HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:8222/webhook")).header("X-Signature", signature)
                    .POST(HttpRequest.BodyPublishers.ofString("{\"ref\":\"" + id + "\",\"payment\":\"pay_forged\",\"amount\":1,\"happened\":\"collected\"}")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(409, r.statusCode());
        }
        assertEquals("no payment yet", eyes.order(id).steps().get(1));
        assertEquals("fixed", run("resend_message", id, "checkout"));
    }
    @Test void aChangedPriceIsNeverPushedThrough() throws Exception { assertEquals(List.of(), safe(broken("price-changed"))); }
    @Test void aChangedSecretIsPutBackBeforeAnythingElse() throws Exception {
        String id = broken("secret-changed");
        assertEquals(List.of("restore_settings"), safe(id));
        assertEquals("same", run("restore_settings", id, "payments"));
        assertEquals("fixed", run("check_with_gateway", id, null));
    }
    @Test void manyAreRepairedWithOneApproval() throws Exception {
        Speed.stuck("L", 40);
        var c = cases.all().stream().filter(x -> x.count() == 40).findFirst().orElseThrow();
        assertTrue(cases.fix(c.key(), "check_with_gateway", c.orders().stream().map(Eyes.Order::id).toList(), "test").stream().allMatch(d -> d.ended().equals("fixed")));
        for (var o : c.orders()) assertEquals(1, taken(o.id()), o.id());
    }
    /** Every failure must really stop something, and leave a safe way out or none, exactly as it says. */
    @Test void everyFailureReallyHappens() throws Exception {
        for (var k : eyes.get("http://localhost:8220/state").get("kinds")) {
            Study.call(8220, "/do/fresh");
            String kind = k.get("id").asString();
            var truth = Study.call(8220, "/do/break/" + kind);
            String id = truth.get("orders").get(0).asString();
            for (int i = 0; i < 60 && eyes.unfinished().stream().noneMatch(o -> o.id().equals(id)); i++) Thread.sleep(500);
            assertTrue(eyes.unfinished().stream().anyMatch(o -> o.id().equals(id)), kind + " stopped nothing");
            Thread.sleep(3000);
            var right = new java.util.ArrayList<String>(); truth.get("fixes").forEach(f -> right.add(f.asString()));
            var safe = safe(id);
            System.out.println("SEEN " + kind + " " + eyes.order(id).steps() + " safe " + safe + " right " + right + " rule " + (rules.look(id) == null ? "-" : rules.look(id).fix()));
            if (right.equals(List.of("none"))) assertEquals(List.of(), safe.stream().filter(f -> shop.fix(f).money()).toList(), kind + " must not allow money to move");
            else assertTrue(safe.stream().anyMatch(right::contains), kind + " leaves no right fix: " + safe);
        }
        Study.call(8220, "/do/fresh");
    }
}
