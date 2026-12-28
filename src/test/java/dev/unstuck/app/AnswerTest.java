package dev.unstuck.app;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** What is checked before anybody sees an answer of the AI, and that Unstuck stays apart from the shop. Needs nothing running. */
class AnswerTest {
    static final JsonMapper JSON = new JsonMapper();
    final Shop shop;
    final Investigator ai;
    AnswerTest() throws Exception {
        shop = new Shop.Load().shop("shop.yml");
        // Nothing answers in this test, so no check of a fix can be true.
        ai = new Investigator(shop, null, new Fixes(shop, null, null), JSON, "http://localhost:1", "none");
    }
    static Answer answer(String where, String fix, String service, Integer pid, String person, List<Integer> proof) {
        return new Answer("ai", "Because.", where, fix, service, pid, person, "high", proof, List.of(new Answer.Step(1, "programs", "", "all run")), 1);
    }

    @Test void anAnswerNeedsProofItReallySaw() {
        assertNotNull(ai.problem("A1", answer("orders", null, null, null, "Call the customer.", List.of())));
        assertNotNull(ai.problem("A1", answer("orders", null, null, null, "Call the customer.", List.of(2))));
        assertNull(ai.problem("A1", answer("orders", null, null, null, "Call the customer.", List.of(1))));
    }
    @Test void withoutAFixAPersonMustBeToldWhatToDo() { assertNotNull(ai.problem("A1", answer("orders", null, null, null, " ", List.of(1)))); }
    @Test void onlyPlacesAndFixesOnTheListExist() {
        assertNotNull(ai.problem("A1", answer("kitchen", null, null, null, "Look.", List.of(1))));
        assertEquals("There is no fix drop_table.", ai.problem("A1", answer("orders", "drop_table", null, null, null, List.of(1))));
    }
    @Test void whatCannotBeCheckedIsNotAllowed() {
        for (var f : shop.fixes()) if (!f.id().equals("start_service"))
            assertTrue(ai.problem("A1", answer("orders", f.id(), "orders", 1, null, List.of(1))).contains("not allowed"), f.id());
    }
    @Test void aStrangeOrderNumberIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new Fixes(shop, null, null).plan("refund", "A1/../x", null, null));
    }
    @Test void everyFixHasChecksAndEveryRuleAFix() throws Exception { for (var f : List.of("shop.yml", "subscriptions.yml")) complete(new Shop.Load().shop(f)); }
    private static void complete(Shop shop) throws Exception {
        for (var f : shop.fixes()) assertFalse(f.checks().isEmpty(), f.id());
        for (var r : shop.rules()) { assertNotNull(shop.fix(r.fix())); assertTrue(shop.places().contains(r.where())); }
        // Every fix whose address moves money says so. What it says decides whether it may ever run by itself.
        for (var f : shop.fixes()) assertEquals(f.call().matches(".*/admin/(refund|refund-extra|collect|charge-again|ask-again)/.*"), f.money(), f.id());
        assertTrue(shop.places().containsAll(shop.services().stream().map(Shop.Program::name).toList()) && shop.places().contains(shop.outside().name()));
        try (var guides = Files.list(Path.of(shop.guides()))) { assertTrue(guides.findAny().isPresent()); }
    }
    static Notebook.Outcome outcome(String decision, String how, String ended) { return new Notebook.Outcome(decision, how, ended); }
    @Test void trustIsEarnedByDecisionsAndLostByOneFailure() {
        assertEquals(2, Trust.inARow(List.of(outcome("b", "person", "fixed"), outcome("a", "person", "moved"))));
        assertEquals(1, Trust.inARow(List.of(outcome("a", "person", "fixed"), outcome("a", "person", "fixed"), outcome("a", "person", "fixed"))), "one click counts once");
        assertEquals(0, Trust.inARow(List.of(outcome("b", "person", "fixed"), outcome("b", "person", "failed"), outcome("a", "person", "fixed"))), "a click that partly failed does not count");
        assertEquals(1, Trust.inARow(List.of(outcome("c", "person", "fixed"), outcome("no 1", "person", "rejected"), outcome("a", "person", "fixed"))), "a no starts it again");
        assertEquals(1, Trust.inARow(List.of(outcome("c", "automatic", "fixed"), outcome("b", "person", "refused"), outcome("a", "person", "fixed"))), "it cannot earn trust by itself");
    }
    static Fixes.Plan plan(int n) { return new Fixes.Plan("x", "", false, "A" + n, java.util.Map.of(), List.of()); }
    @Test void oneOrderGoesFirstAndAFailureStopsTheRest() {
        var plans = java.util.stream.IntStream.range(0, 200).mapToObj(AnswerTest::plan).toList();
        var tried = new java.util.concurrent.ConcurrentLinkedQueue<String>();
        var none = Cases.carefully(plans, p -> { tried.add(p.order()); return new Fixes.Done(p.order(), "failed", List.of()); });
        assertEquals(List.of("A0"), List.copyOf(tried), "only the first was tried");
        assertEquals(199, none.stream().filter(d -> d.ended().equals("stopped")).count());
        var all = Cases.carefully(plans, p -> new Fixes.Done(p.order(), p.order().equals("A0") ? "refused" : "fixed", List.of()));
        assertEquals(plans.stream().map(Fixes.Plan::order).toList(), all.stream().map(Fixes.Done::order).toList(), "every order is answered once, in order");
        assertEquals(199, all.stream().filter(d -> d.ended().equals("fixed")).count(), "a check that says no to one order does not stop the others");
        var some = Cases.carefully(plans, p -> new Fixes.Done(p.order(), p.order().equals("A50") ? "same" : "fixed", List.of()));
        assertTrue(some.stream().filter(d -> d.ended().equals("stopped")).count() > 100, "a failure in the middle stops what has not begun");
    }
    @Test void moneyAndSetAsideMessagesAlwaysNeedAPerson() {
        assertEquals(List.of("charge_again", "refund", "skip_message"), shop.fixes().stream().filter(Trust::never).map(Shop.Fix::id).sorted().toList());
        assertTrue(shop.trust().after() >= 3 && shop.trust().atMost() > 0 && shop.trust().atMostAnHour() > 0);
    }
    /** Only the measurements may break the shop. Unstuck itself must not know the shop's code or its page for breaking things. */
    @Test void unstuckDoesNotKnowTheShop() throws Exception {
        try (var files = Files.list(Path.of("src/main/java/dev/unstuck/app"))) {
            for (var f : files.toList()) {
                var text = Files.readString(f);
                assertFalse(text.contains("dev.unstuck.shop") || text.contains("dev.unstuck.subscriptions") || text.contains("dev.unstuck.service") || text.contains("dev.unstuck.runner"), f.toString());
                if (!f.endsWith("Study.java") && !f.endsWith("Speed.java")) assertFalse(text.contains("/do/") || text.contains("8210") || text.contains("8220"), f.toString());
            }
        }
        for (var f : List.of("shop.yml", "subscriptions.yml")) assertFalse(Files.readString(Path.of(f)).contains("/do/"), f);
    }
}
