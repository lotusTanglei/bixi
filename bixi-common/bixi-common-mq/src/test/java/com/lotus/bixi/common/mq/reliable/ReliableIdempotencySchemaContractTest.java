package com.lotus.bixi.common.mq.reliable;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** The canonical fresh-database schema must contain every table the idempotency store queries. */
class ReliableIdempotencySchemaContractTest {

    private static final String TABLE = "reliable_idempotency";
    private static final List<String> EXPECTED_COLUMNS = List.of(
            "TENANT_ID BIGINT NOT NULL",
            "SCOPE VARCHAR(96) NOT NULL",
            "IDEMPOTENCY_KEY VARCHAR(191) NOT NULL",
            "REQUEST_HASH CHAR(64) NOT NULL",
            "STATUS VARCHAR(16) NOT NULL",
            "RESPONSE_CODE INT NULL",
            "RESPONSE_BODY LONGTEXT NULL",
            "LAST_ERROR VARCHAR(256) NULL",
            "ATTEMPTS INT NOT NULL DEFAULT 0",
            "EXPIRES_AT DATETIME(6) NOT NULL",
            "CREATED_AT DATETIME(6) NOT NULL",
            "UPDATED_AT DATETIME(6) NOT NULL");

    @Test
    void canonicalSchemaDefinesTheIdempotencyTable() throws IOException {
        Path root = repositoryRoot();
        String schema = Files.readString(root.resolve("sql/migrations/V1__schema.sql"), StandardCharsets.UTF_8);

        assertThat(schema).contains("DROP TABLE IF EXISTS `" + TABLE + "`;");
        List<String> schemaColumns = columnDefinitions(createTableBody(schema), "schema");

        assertThat(schemaColumns).isEqualTo(EXPECTED_COLUMNS);

        String normalized = createTableBody(schema).replace("`", "");
        assertThat(normalized).contains("PRIMARY KEY (tenant_id, scope, idempotency_key)");
        assertThat(normalized).contains("KEY idx_reliable_idempotency_expiry (status, expires_at)");
        assertThat(normalized).contains("DEFAULT CHARSET=utf8mb4");
        assertThat(normalized).contains("COMMENT='通用请求幂等状态'");
    }

    private static String createTableBody(String sql) {
        Matcher matcher = Pattern.compile(
                "CREATE TABLE (?:IF NOT EXISTS )?`?" + TABLE + "`?\\s*\\(([\\s\\S]*?)\\)\\s*ENGINE=[^;]*;")
                .matcher(sql);
        assertThat(matcher.find()).as("CREATE TABLE " + TABLE).isTrue();
        return matcher.group();
    }

    /** Column definitions only; index/constraint lines are asserted separately. */
    private static List<String> columnDefinitions(String ddl, String origin) {
        List<String> columns = new ArrayList<>();
        int start = ddl.indexOf('(') + 1;
        int end = ddl.lastIndexOf(')');
        for (String line : ddl.substring(start, end).split("\\n")) {
            String normalized = line.replace("`", "").trim().replaceAll("\\s+", " ")
                    .replaceAll(",$", "").toUpperCase(Locale.ROOT);
            if (normalized.isEmpty() || normalized.startsWith("PRIMARY KEY") || normalized.startsWith("KEY ")
                    || normalized.startsWith("UNIQUE ") || normalized.startsWith("CONSTRAINT ")) {
                continue;
            }
            if (!normalized.startsWith("TENANT_ID ") && !normalized.startsWith("SCOPE ")
                    && !normalized.startsWith("IDEMPOTENCY_KEY ") && !normalized.startsWith("REQUEST_HASH ")
                    && !normalized.startsWith("STATUS ") && !normalized.startsWith("RESPONSE_")
                    && !normalized.startsWith("LAST_ERROR ") && !normalized.startsWith("ATTEMPTS ")
                    && !normalized.startsWith("EXPIRES_AT ") && !normalized.startsWith("CREATED_AT ")
                    && !normalized.startsWith("UPDATED_AT ")) {
                throw new AssertionError("Unexpected column definition in " + origin + ": " + normalized);
            }
            columns.add(normalized);
        }
        return columns;
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        for (int depth = 0; current != null && depth < 8; depth++, current = current.getParent()) {
            if (Files.isRegularFile(current.resolve("sql/migrations/V1__schema.sql"))) {
                return current;
            }
        }
        throw new IllegalStateException("Cannot locate sql/migrations/V1__schema.sql from " + Path.of("").toAbsolutePath());
    }
}
