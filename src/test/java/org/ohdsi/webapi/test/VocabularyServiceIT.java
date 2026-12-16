package org.ohdsi.webapi.test;

import static org.junit.Assert.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.ohdsi.webapi.common.DBMSType;
import org.junit.Before;
import org.junit.Test;
import org.ohdsi.circe.helper.ResourceHelper;
import org.ohdsi.sql.SqlRender;
import org.ohdsi.sql.SqlTranslate;
import org.ohdsi.webapi.source.SourceRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;

public class VocabularyServiceIT extends WebApiIT {
    private static final String CONCEPT_FILE_PATH = "/database/concept.sql";

    @Value("${vocabularyservice.endpoint.vocabularies}")
    private String endpointVocabularies;

    @Value("${vocabularyservice.endpoint.concept}")
    private String endpointConcept;

    @Value("${vocabularyservice.endpoint.domains}")
    private String endpointDomains;

    @Value("${vocabularyservice.endpoint.search}")
    private String endpointSearch;

    @Value("${vocabularyservice.endpoint}/{sourceKey}/lookup/recommended")
    private String endpointRecommended;

    @Autowired
    private SourceRepository sourceRepository;

    @Before
    public void init() throws Exception {
        truncateTable(String.format("%s.%s", getOhdsiSchema(), "source"));
        resetSequence(String.format("%s.%s", getOhdsiSchema(), "source_sequence"));
        sourceRepository.saveAndFlush(getCdmSource());
        prepareCdmSchema();
        prepareResultSchema();
        addConcept();
    }

    private String withSourceKey(String endpoint) {
        return endpoint.replace("{sourceKey}", SOURCE_KEY);
    }

    private void addConcept() {
        String resultSql = SqlRender.renderSql(ResourceHelper.GetResourceAsString(CONCEPT_FILE_PATH),
                new String[]{"cdm_database_schema"}, new String[]{CDM_SCHEMA_NAME});
        String sql = SqlTranslate.translateSql(resultSql, DBMSType.POSTGRESQL.getOhdsiDB());
        jdbcTemplate.execute(sql);
    }

    @Test
    public void canGetConcept() {

        //Action
        final ResponseEntity<String> entity = getRestTemplate().getForEntity(withSourceKey(this.endpointConcept), String.class);
        
        //Assertion
        assertOK(entity);
    }

    @Test
    public void canGetVocabularies() {

        //Action
        final ResponseEntity<String> entity = getRestTemplate().getForEntity(withSourceKey(this.endpointVocabularies), String.class);
        
        //Assertion
        assertOK(entity);
    }

    @Test
    public void canGetDomains() {

        //Action
        final ResponseEntity<String> entity = getRestTemplate().getForEntity(withSourceKey(this.endpointDomains), String.class);

        //Assertion
        assertOK(entity);
    }

    @Test
    public void canSearchConceptsWithQueryParam() {
        // Test the GET /{sourceKey}/search?query=... endpoint format
        String searchUrl = withSourceKey(this.endpointSearch) + "?query=test";

        //Action
        final ResponseEntity<String> entity = getRestTemplate().getForEntity(searchUrl, String.class);

        //Assertion
        assertOK(entity);
    }

    @Test
    public void filteredSearchAppliesDomainFilter() {
        String url = withSourceKey(endpointSearch);
        var match = getRestTemplate().postForEntity(url,
                Map.of("QUERY", "Sample", "DOMAIN_ID", List.of("Metadata")), JsonNode.class);
        assertOK(match);
        assertEquals(1, match.getBody().at("/0/CONCEPT_ID").asInt());

        var excluded = getRestTemplate().postForEntity(url,
                Map.of("QUERY", "Sample", "DOMAIN_ID", List.of("Drug")), JsonNode.class);
        assertOK(excluded);
        assertEquals(0, excluded.getBody().size());
    }

    @Test
    public void recommendedConceptsGroupRelationships() {
        jdbcTemplate.execute("CREATE TABLE cdm.concept_recommended "
                + "(concept_id_1 INT, concept_id_2 INT, relationship_id VARCHAR(30))");
        jdbcTemplate.execute("INSERT INTO cdm.concept_recommended VALUES "
                + "(2, 1, 'Maps to'), (3, 1, 'Is a'), (4, 1, 'Excluded')");
        var response = getRestTemplate().postForEntity(withSourceKey(endpointRecommended),
                new long[]{2, 3}, JsonNode.class);
        assertOK(response);
        assertEquals(1, response.getBody().size());
        assertEquals(1, response.getBody().at("/0/CONCEPT_ID").asInt());
        JsonNode relationships = response.getBody().at("/0/RELATIONSHIPS");
        assertEquals(2, relationships.size());
        assertEquals(Set.of("Maps to", "Is a"), Set.of(relationships.get(0).asText(), relationships.get(1).asText()));
    }

    @Test
    public void missingRecommendationTableReturnsNotImplemented() {
        var response = getRestTemplate().postForEntity(withSourceKey(endpointRecommended),
                new long[]{1}, String.class);
        assertEquals(501, response.getStatusCode().value());
    }
}
