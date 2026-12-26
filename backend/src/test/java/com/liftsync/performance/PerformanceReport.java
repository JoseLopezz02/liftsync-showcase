package com.liftsync.performance;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.liftsync.util.query.QueryStat;
import com.liftsync.util.query.QueryTrace;
import com.liftsync.util.query.QueryUtil;

final class PerformanceReport {

    enum Verdict { GOOD, REGULAR, FAIL, BROKEN }

    record Row(PerformanceCase performanceCase, Verdict verdict, double medianMs, double minMs, double maxMs,
               long objectiveMs, long ceilingMs, QueryTrace trace, String note) {

        int queries() {
            return trace == null ? 0 : trace.getTotal();
        }

        /** Executions belonging to a statement that ran more than once - the N+1 signal. */
        int repeated() {
            if (trace == null) {
                return 0;
            }
            return trace.getStatements().values().stream()
                    .mapToInt(QueryStat::getCount)
                    .filter(count -> count > 1)
                    .sum();
        }

        int maxExecutionsOfOneStatement() {
            return trace == null ? 0 : trace.getStatements().values().stream().mapToInt(QueryStat::getCount).max().orElse(0);
        }

        boolean timed() {
            return !Double.isNaN(medianMs);
        }
    }

    // The filter chain alone loads the caller two or three times, so a lower bar flags nearly every endpoint.
    private static final int N_PLUS_ONE_EXECUTIONS = 5;

    private final double multiplier;
    private final int timedRuns;
    private final double seedSeconds;
    private final List<Row> rows = new ArrayList<>();
    private List<String> uncovered = List.of();
    private List<String> stale = List.of();

    PerformanceReport(double multiplier, int timedRuns, double seedSeconds) {
        this.multiplier = multiplier;
        this.timedRuns = timedRuns;
        this.seedSeconds = seedSeconds;
    }

    void coverage(List<String> uncovered, List<String> stale) {
        this.uncovered = uncovered;
        this.stale = stale;
    }

    synchronized void add(Row row) {
        rows.add(row);
    }

    void print(Path fullReport) {
        StringBuilder out = new StringBuilder("\n");
        out.append(header()).append("\n");
        if (!uncovered.isEmpty()) {
            out.append("\nWARNING: ").append(uncovered.size()).append(" endpoint(s) have no performance case:\n");
            uncovered.forEach(endpoint -> out.append("  ").append(endpoint).append("\n"));
        }
        if (!stale.isEmpty()) {
            out.append("\nWARNING: cases or exclusions that match no mapping (renamed or removed?):\n");
            stale.forEach(endpoint -> out.append("  ").append(endpoint).append("\n"));
        }

        out.append(String.format(Locale.ROOT, "%n%-8s %9s %9s %9s %7s %7s %7s %8s  %s%n",
                "VERDICT", "MEDIAN", "MIN", "MAX", "OBJ", "CEIL", "QUERIES", "REPEATED", "ENDPOINT"));
        for (Row row : sorted()) {
            out.append(String.format(Locale.ROOT, "%-8s %9s %9s %9s %7d %7d %7d %8d  %s%s%n",
                    row.verdict(), ms(row.medianMs()), ms(row.minMs()), ms(row.maxMs()),
                    row.objectiveMs(), row.ceilingMs(), row.queries(), row.repeated(),
                    row.performanceCase().key(), row.note() == null ? "" : "  <- " + row.note()));
        }
        out.append(summary()).append("\n");
        out.append("Breakdowns below for non-GOOD rows and statements run ").append(N_PLUS_ONE_EXECUTIONS)
                .append("+ times in one request; every endpoint's trace is in ").append(fullReport).append("\n");

        for (Row row : sorted()) {
            boolean worthShowing = row.verdict() != Verdict.GOOD
                    || row.maxExecutionsOfOneStatement() >= N_PLUS_ONE_EXECUTIONS;
            if (worthShowing && row.trace() != null) {
                out.append(QueryUtil.report(row.trace())).append("\n");
            }
        }
        System.out.println(out);
    }

    void write(Path file) throws IOException {
        StringBuilder md = new StringBuilder("# Endpoint performance\n\n");
        md.append(header()).append("\n\n").append(summary()).append("\n\n");

        md.append("## Endpoints without a performance case\n\n");
        if (uncovered.isEmpty()) {
            md.append("None.\n\n");
        } else {
            uncovered.forEach(endpoint -> md.append("- `").append(endpoint).append("`\n"));
            md.append("\n");
        }
        if (!stale.isEmpty()) {
            md.append("## Cases or exclusions that match no mapping\n\n");
            stale.forEach(endpoint -> md.append("- `").append(endpoint).append("`\n"));
            md.append("\n");
        }

        md.append("## Excluded\n\n| Endpoint | Reason |\n|---|---|\n");
        EndpointCoverage.EXCLUDED.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> md.append("| `").append(e.getKey()).append("` | ").append(e.getValue()).append(" |\n"));

        md.append("\n## Results\n\n")
                .append("| Verdict | Endpoint | Median ms | Min | Max | Objective | Ceiling | Queries | Repeated | Note |\n")
                .append("|---|---|---:|---:|---:|---:|---:|---:|---:|---|\n");
        for (Row row : sorted()) {
            md.append(String.format(Locale.ROOT, "| %s | `%s` | %s | %s | %s | %d | %d | %d | %d | %s |%n",
                    row.verdict(), row.performanceCase().key(), ms(row.medianMs()), ms(row.minMs()), ms(row.maxMs()),
                    row.objectiveMs(), row.ceilingMs(), row.queries(), row.repeated(),
                    row.note() == null ? "" : row.note().replace("|", "\\|")));
        }

        md.append("\n## Query traces\n\nCaptured on the warm-up call, never on a timed one.\n");
        for (Row row : sorted()) {
            md.append("\n### `").append(row.performanceCase().key()).append("`\n\n");
            md.append(row.trace() == null ? "No trace.\n" : "```text" + QueryUtil.report(row.trace()) + "\n```\n");
        }

        Files.createDirectories(file.getParent());
        Files.writeString(file, md.toString());
    }

    private String header() {
        return String.format(Locale.ROOT,
                "Run %s - threshold multiplier %.2f - 1 traced warm-up + %d timed calls per endpoint, the median decides - seeding took %.1f s",
                Instant.now().truncatedTo(ChronoUnit.SECONDS), multiplier, timedRuns, seedSeconds);
    }

    private String summary() {
        long good = rows.stream().filter(r -> r.verdict() == Verdict.GOOD).count();
        long regular = rows.stream().filter(r -> r.verdict() == Verdict.REGULAR).count();
        long failed = rows.stream().filter(r -> r.verdict() == Verdict.FAIL).count();
        long broken = rows.stream().filter(r -> r.verdict() == Verdict.BROKEN).count();
        return String.format(Locale.ROOT,
                "%d endpoints: %d GOOD, %d REGULAR, %d FAIL, %d BROKEN (known bugs) - %d excluded, %d without a case",
                rows.size(), good, regular, failed, broken, EndpointCoverage.EXCLUDED.size(), uncovered.size());
    }

    private List<Row> sorted() {
        return rows.stream()
                .sorted(Comparator.comparing(Row::timed)
                        .thenComparing(Comparator.comparingDouble(Row::medianMs).reversed()))
                .toList();
    }

    private static String ms(double value) {
        return Double.isNaN(value) ? "-" : String.format(Locale.ROOT, "%.1f", value);
    }
}
