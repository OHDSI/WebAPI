package org.ohdsi.webapi.service;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Checks that the Achilles DDL endpoint qualifies emulated temp tables with a schema, as the results DDL
 * endpoint does.
 */
public class DDLServiceAchillesTest {

    private final DDLService ddlService = new DDLService();

    @Test
    public void generateAchillesSQL_usesGivenTempSchema() {

        String sql = ddlService.generateAchillesSQL("oracle", "cdm", "achilles_results", "scratch");

        assertTrue(sql, sql.contains("scratch."));
        assertFalse(sql, sql.toLowerCase().contains("oracle_temp_schema"));
    }

    @Test
    public void generateAchillesSQL_defaultsTempSchemaToResultsSchema() {

        String sql = ddlService.generateAchillesSQL("oracle", "cdm", "achilles_results", null);

        assertFalse(sql, sql.toLowerCase().contains("oracle_temp_schema"));
        assertFalse(sql, sql.contains("null."));
        assertTrue(sql, sql.matches("(?s).*achilles_results\\.\\w*tmp_counts.*"));
    }
}
