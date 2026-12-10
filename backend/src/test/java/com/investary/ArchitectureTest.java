package com.investary;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Enforces the module dependency direction {@code knowledge → email → research → document → common}
 * (see AGENTS.md and docs/failures/0003-module-dependency-cycle.md) by scanning main-source imports.
 * Fix the offending dependency instead of relaxing these rules.
 */
class ArchitectureTest {

    private static final Path MAIN_SOURCES = Path.of("src/main/java/com/investary");
    private static final Pattern IMPORT = Pattern.compile("^import\\s+(?:static\\s+)?com\\.investary\\.([a-z]+)\\.([a-z]+)", Pattern.MULTILINE);

    /** Feature modules each module may depend on (common is always allowed). */
    private static final Map<String, Set<String>> ALLOWED = Map.ofEntries(
            Map.entry("common", Set.of()),
            Map.entry("document", Set.of()),
            Map.entry("research", Set.of("document")),
            Map.entry("email", Set.of("research", "document")),
            Map.entry("vault", Set.of()),
            Map.entry("knowledge", Set.of("email", "research", "document", "vault")),
            Map.entry("investor", Set.of()),
            Map.entry("portfolio", Set.of()),
            Map.entry("intelligence", Set.of("knowledge", "portfolio", "investor", "research")),
            Map.entry("automation", Set.of("email", "research", "knowledge", "intelligence", "document")),
            Map.entry("journal", Set.of("portfolio", "investor", "document", "email", "research", "knowledge", "intelligence")),
            Map.entry("notebook", Set.of("knowledge", "research", "document", "email")));

    /** Modules that may read portfolio and investor data but never change it. */
    private static final Set<String> READ_ONLY_CONSUMERS = Set.of("intelligence", "journal");

    /** The only investor/portfolio services intelligence and journal may use: read-only queries, so AI output can never change data. */
    private static final Pattern READ_ONLY_SERVICE = Pattern.compile("^[A-Za-z]*QueryService$");

    /** Packages that are internal to their module. */
    private static final Set<String> INTERNAL_LAYERS = Set.of("api", "persistence", "storage");

    private static List<Dependency> dependencies;

    @BeforeAll
    static void scan() throws IOException {
        dependencies = new ArrayList<>();
        try (Stream<Path> files = Files.walk(MAIN_SOURCES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Path relative = MAIN_SOURCES.relativize(file);
                if (relative.getNameCount() < 2) {
                    continue; // InvestaryApplication
                }
                String module = relative.getName(0).toString();
                Matcher matcher = IMPORT.matcher(Files.readString(file));
                while (matcher.find()) {
                    String target = matcher.group(1);
                    if (!target.equals(module)) {
                        dependencies.add(new Dependency(relative.toString().replace('\\', '/'), module, target, matcher.group(2)));
                    }
                }
            }
        }
        assertThat(dependencies).as("source scan found cross-module imports").isNotEmpty();
    }

    @Test
    void modulesDependOnlyInTheAllowedDirection() {
        List<String> violations = dependencies.stream()
                .filter(d -> !d.target().equals("common"))
                .filter(d -> !ALLOWED.getOrDefault(d.module(), Set.of()).contains(d.target()))
                .map(d -> d.file() + " imports com.investary." + d.target() + "." + d.layer()
                        + " (allowed for '" + d.module() + "': common" + ALLOWED.getOrDefault(d.module(), Set.of()) + ")")
                .toList();

        assertThat(violations)
                .as("Dependency direction is email -> research -> document -> common. Move shared code to common "
                        + "or call the other module's application service.")
                .isEmpty();
    }

    @Test
    void modulesDoNotReachIntoOtherModulesInternals() {
        List<String> violations = dependencies.stream()
                .filter(d -> !d.target().equals("common"))
                .filter(d -> INTERNAL_LAYERS.contains(d.layer()))
                .map(d -> d.file() + " imports com.investary." + d.target() + "." + d.layer())
                .toList();

        assertThat(violations)
                .as("Use the other module's application services instead of its api/persistence/storage packages.")
                .isEmpty();
    }

    @Test
    void intelligenceAndJournalUseOnlyReadOnlyPortfolioAndInvestorServices() throws IOException {
        Pattern imported = Pattern.compile("^import\\s+com\\.investary\\.(portfolio|investor)\\.application\\.([A-Za-z]+)", Pattern.MULTILINE);
        List<String> violations = new ArrayList<>();
        for (String consumer : READ_ONLY_CONSUMERS) {
            try (Stream<Path> files = Files.walk(MAIN_SOURCES.resolve(consumer))) {
                for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                    Matcher matcher = imported.matcher(Files.readString(file));
                    while (matcher.find()) {
                        String type = matcher.group(2);
                        if (type.endsWith("Service") && !READ_ONLY_SERVICE.matcher(type).matches()
                                || type.endsWith("Command") || type.endsWith("Commands")) {
                            violations.add(file.getFileName() + " imports " + matcher.group(1) + "." + type);
                        }
                    }
                }
            }
        }
        assertThat(violations).as("intelligence and journal must only read portfolio/investor data (use *QueryService)").isEmpty();
    }

    @Test
    void nothingImportsJournal() {
        // journal reads many modules; a reverse import would create a cycle.
        assertThat(dependencies).filteredOn(d -> d.target().equals("journal")).isEmpty();
    }

    @Test
    void nothingImportsNotebook() {
        // notebook reads knowledge and research; nothing may depend on it, and it never touches portfolio data.
        assertThat(dependencies).filteredOn(d -> d.target().equals("notebook")).isEmpty();
    }

    @Test
    void nothingImportsAutomation() {
        // automation orchestrates the other modules; a reverse import would create a cycle (briefs included).
        assertThat(dependencies).filteredOn(d -> d.target().equals("automation")).isEmpty();
    }

    @Test
    void commonDependsOnNoFeatureModule() {
        assertThat(dependencies).filteredOn(d -> d.module().equals("common")).isEmpty();
    }

    private record Dependency(String file, String module, String target, String layer) {
    }
}
