package dev.unstuck.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

/** What Unstuck is told about the company it helps: a shop, a subscription business, or another. It all comes from one file. */
public record Shop(String id, String name, String thing, String about, Database database, String kafka, List<String> topics, List<Program> services, Outside outside, String guides, String page,
                   String journey, int stuckAfterSeconds, List<String> places, List<Fix> fixes, List<Rule> rules, List<Check> never, Limits trust) {
    public record Database(String url, String user, String password, List<String> schemas) {}
    /** Another company that can only be asked, such as a bank. charges is the address that tells what it did for one order, by the program that talks to it. */
    public record Outside(String name, String by, String charges) {}
    public record Program(String name, String health, String log, String settings, String reader) {
        /** Under which name it reads its messages. */
        String readsAs() { return reader == null ? name : reader; }
    }
    public record Fix(String id, String title, String about, String needs, boolean once, boolean money, boolean alwaysPerson, List<Check> checks, String call) {}
    /** When a fix may run by itself: after how many approvals in a row, and never for more orders than this. */
    public record Limits(int after, int atMost, int atMostAnHour) {}
    /** One thing that must be true. Exactly one of sql, http, up, down, allUp and nothingWaiting says how to find out. */
    public record Check(String says, String sql, String http, String field, String is, Integer atMost, String up, String down, boolean allUp, boolean nothingWaiting) {}
    public record Rule(String fix, String service, String where, String onlyIf, String cause) {}

    String a() { return ("aeiou".indexOf(thing.charAt(0)) < 0 ? "a " : "an ") + thing; }
    Fix fix(String id) { return fixes.stream().filter(f -> f.id.equals(id)).findFirst().orElse(null); }
    Program program(String name) { return services.stream().filter(s -> s.name.equals(name)).findFirst().orElse(null); }

    @Configuration static class Load {
        @Bean JsonMapper plain() { return new JsonMapper(); }
        @Bean Shop shop(@Value("${unstuck.system}") String file) throws Exception {
            var json = JsonMapper.builder().propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                    .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build();
            return json.convertValue(new Yaml().load(Files.readString(Path.of(file))), Shop.class);
        }
    }
}
