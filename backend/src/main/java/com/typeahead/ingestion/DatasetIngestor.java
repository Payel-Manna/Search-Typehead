package com.typeahead.ingestion;

import org.postgresql.copy.CopyManager;
import org.postgresql.core.BaseConnection;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

/**
 * Standalone, one-time dataset ingestion tool.
 *
 * WHY THIS IS A SEPARATE MAIN(), NOT A CommandLineRunner:
 *   - CommandLineRunner ties ingestion to the Spring app lifecycle. Every time
 *     you restart the app for dev/debug, you risk re-triggering a 3.6M row job.
 *   - This is a one-shot operational task, not application behavior. It belongs
 *     in its own entry point you invoke deliberately:
 *       mvn compile exec:java -Dexec.mainClass=com.typeahead.ingestion.DatasetIngestor
 *   - It still lives in the same Maven module/codebase (Option C, not Option B's
 *     separate deployable service) because there's no recurring schedule, no
 *     separate scaling needs, and no reason to manage another JVM for a job
 *     that runs once and finishes in ~30-60s.
 *
 * STRATEGY:
 *   1. Stream the AOL file line-by-line (never load 3.6M raw lines into memory).
 *   2. Aggregate counts in a HashMap<String, Long> (~bounded by unique query
 *      count, not row count -- AOL has ~1.5M unique queries, ~30-60MB, fine).
 *   3. Write the aggregated map to a temp CSV.
 *   4. Use Postgres COPY (via JDBC CopyManager) to stream that CSV into a
 *      staging table -- this is a bulk wire-protocol load, not row-by-row INSERT.
 *   5. Upsert staging -> search_queries with a single INSERT ... ON CONFLICT,
 *      done entirely inside Postgres (no JDBC round-trips per row).
 */
public class DatasetIngestor {

    private static final String DB_URL = "jdbc:postgresql://localhost:5433/typeahead";
    private static final String DB_USER = "admin";
    private static final String DB_PASSWORD = "admin";

    public static void main(String[] args) throws Exception {
        String datasetPath = args.length > 0
                ? args[0]
                : "/home/payel-manna/Desktop/Typehead/dataset/user-ct-test-collection-02.txt";

        long start = System.currentTimeMillis();
        System.out.println("[1/4] Parsing and aggregating: " + datasetPath);
        Map<String, Long> counts = parseAndAggregate(datasetPath);
        System.out.println("Unique queries: " + counts.size()
                + " (parsed in " + (System.currentTimeMillis() - start) + "ms)");

        System.out.println("[2/4] Writing temp CSV...");
        Path tempCsv = writeTempCsv(counts);

        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD)) {
            conn.setAutoCommit(false);

            System.out.println("[3/4] Creating staging table and running COPY...");
            createStagingTable(conn);
            bulkCopyIntoStaging(conn, tempCsv);

            System.out.println("[4/4] Upserting staging -> search_queries...");
            upsertFromStaging(conn);

            conn.commit();
        } finally {
            Files.deleteIfExists(tempCsv);
        }

        System.out.println("Done in " + (System.currentTimeMillis() - start) + "ms");
    }

    /** AOL format: AnonID \t Query \t QueryTime [\t ItemRank [\t ClickURL]] */
    private static Map<String, Long> parseAndAggregate(String path) throws IOException {
        Map<String, Long> counts = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(
                new FileReader(path, StandardCharsets.UTF_8))) {

            String line = reader.readLine(); // header row, skip
            long lineNum = 0;

            while ((line = reader.readLine()) != null) {
                lineNum++;
                String[] parts = line.split("\t", -1);
                if (parts.length < 2) continue;

                String query = parts[1].trim().toLowerCase();
                if (query.isEmpty()) continue;

                // Guard against the VARCHAR(255) column constraint.
                if (query.length() > 255) {
                    query = query.substring(0, 255);
                }

                counts.merge(query, 1L, Long::sum);

                if (lineNum % 500_000 == 0) {
                    System.out.println("  ...parsed " + lineNum + " rows");
                }
            }
        }
        return counts;
    }

    private static Path writeTempCsv(Map<String, Long> counts) throws IOException {
        Path path = Files.createTempFile("search_queries_staging", ".csv");
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, Long> entry : counts.entrySet()) {
                // Escape embedded quotes/commas via CSV quoting; Postgres COPY CSV
                // format handles standard RFC4180 quoting.
                String query = entry.getKey().replace("\"", "\"\"");
                writer.write("\"" + query + "\"," + entry.getValue());
                writer.newLine();
            }
        }
        return path;
    }

    private static void createStagingTable(Connection conn) throws Exception {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE IF EXISTS search_queries_staging");
            stmt.execute("""
                CREATE TABLE search_queries_staging (
                    query VARCHAR(255),
                    cnt BIGINT
                )
                """);
        }
    }

    private static void bulkCopyIntoStaging(Connection conn, Path csvPath) throws Exception {
        CopyManager copyManager = new CopyManager((BaseConnection) conn);
        try (Reader reader = Files.newBufferedReader(csvPath, StandardCharsets.UTF_8)) {
            long rows = copyManager.copyIn(
                    "COPY search_queries_staging (query, cnt) FROM STDIN WITH (FORMAT csv)",
                    reader
            );
            System.out.println("  Copied " + rows + " rows into staging");
        }
    }

    private static void upsertFromStaging(Connection conn) throws Exception {
        try (Statement stmt = conn.createStatement()) {
            // Single set-based upsert. If a query already exists (e.g. you re-run
            // ingestion after live traffic has accumulated counts), we ADD the
            // dataset counts to total_count rather than overwriting -- this keeps
            // ingestion idempotent-ish and safe to re-run for seeding/demo resets.
            stmt.execute("""
                INSERT INTO search_queries (query, total_count, recent_count, created_at, updated_at)
                SELECT query, SUM(cnt), 0, now(), now()
                FROM search_queries_staging
                GROUP BY query
                ON CONFLICT (query)
                DO UPDATE SET
                    total_count = search_queries.total_count + EXCLUDED.total_count,
                    updated_at = now()
                """);
            stmt.execute("DROP TABLE search_queries_staging");
        }
    }
}
