package org.ohdsi.webapi.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.ohdsi.vocabulary.Concept;
import org.ohdsi.webapi.AbstractDatabaseTest;
import org.ohdsi.webapi.source.Source;
import org.ohdsi.webapi.source.SourceDaimon;
import org.ohdsi.webapi.util.CancelableJdbcTemplate;
import org.ohdsi.webapi.util.PreparedSqlRender;

/**
 * Verifies chunked lookups in {@link VocabularyService#executeIdentifierLookup(Source, long[])}
 * and {@link VocabularyService#executeMappedLookup(Source, long[])} against the embedded Postgres
 * instance when an earlier chunk returns no rows or only concepts already returned by a later chunk.
 */
public class VocabularyLookupChunkingTest extends AbstractDatabaseTest {

  private static final String VOCAB_SCHEMA = "vocab_lookup_chunking";
  private static final long STANDARD_CONCEPT_ID = 201826L;
  private static final long SOURCE_CONCEPT_ID = 45591031L;

  private VocabularyService vocabularyService;
  private Source source;

  @Before
  public void setUp() {

    CancelableJdbcTemplate sourceJdbcTemplate = new CancelableJdbcTemplate(getDataSource());
    vocabularyService = new VocabularyService() {
      @Override
      public CancelableJdbcTemplate getSourceJdbcTemplate(Source source) {
        return sourceJdbcTemplate;
      }
    };

    source = mock(Source.class);
    when(source.getTableQualifier(SourceDaimon.DaimonType.Vocabulary)).thenReturn(VOCAB_SCHEMA);
    when(source.getSourceDialect()).thenReturn("postgresql");

    jdbcTemplate.execute(String.format("DROP SCHEMA IF EXISTS %1$s CASCADE; CREATE SCHEMA %1$s;", VOCAB_SCHEMA));
    jdbcTemplate.execute(String.format("CREATE TABLE %s.concept (concept_id INT, concept_name VARCHAR(255), "
        + "domain_id VARCHAR(20), vocabulary_id VARCHAR(20), concept_class_id VARCHAR(20), "
        + "standard_concept VARCHAR(1), concept_code VARCHAR(50), valid_start_date DATE, valid_end_date DATE, "
        + "invalid_reason VARCHAR(1))", VOCAB_SCHEMA));
    jdbcTemplate.execute(String.format("CREATE TABLE %s.concept_relationship (concept_id_1 INT, concept_id_2 INT, "
        + "relationship_id VARCHAR(20), valid_start_date DATE, valid_end_date DATE, invalid_reason VARCHAR(1))",
        VOCAB_SCHEMA));
    jdbcTemplate.execute(String.format("CREATE TABLE %s.source_to_concept_map (source_code VARCHAR(50), "
        + "source_concept_id INT, source_vocabulary_id VARCHAR(20), source_code_description VARCHAR(255), "
        + "target_concept_id INT, target_vocabulary_id VARCHAR(20), valid_start_date DATE, valid_end_date DATE, "
        + "invalid_reason VARCHAR(1))", VOCAB_SCHEMA));

    jdbcTemplate.update(String.format("INSERT INTO %s.concept (concept_id, concept_name, domain_id, vocabulary_id, "
        + "concept_class_id, standard_concept, concept_code, valid_start_date, valid_end_date) "
        + "VALUES (?, 'Type 2 diabetes mellitus', 'Condition', 'SNOMED', 'Clinical Finding', 'S', '44054006', "
        + "DATE '1970-01-01', DATE '2099-12-31')", VOCAB_SCHEMA), STANDARD_CONCEPT_ID);
    jdbcTemplate.update(String.format("INSERT INTO %s.concept (concept_id, concept_name, domain_id, vocabulary_id, "
        + "concept_class_id, standard_concept, concept_code, valid_start_date, valid_end_date) "
        + "VALUES (?, 'Type 2 diabetes mellitus without complications', 'Condition', 'ICD10CM', '4-char billing code', "
        + "NULL, 'E11.9', DATE '1970-01-01', DATE '2099-12-31')", VOCAB_SCHEMA), SOURCE_CONCEPT_ID);
    jdbcTemplate.update(String.format("INSERT INTO %s.concept_relationship (concept_id_1, concept_id_2, "
        + "relationship_id, valid_start_date, valid_end_date) "
        + "VALUES (?, ?, 'Maps to', DATE '1970-01-01', DATE '2099-12-31')", VOCAB_SCHEMA),
        SOURCE_CONCEPT_ID, STANDARD_CONCEPT_ID);
  }

  @After
  public void tearDown() {

    jdbcTemplate.execute(String.format("DROP SCHEMA IF EXISTS %s CASCADE", VOCAB_SCHEMA));
  }

  @Test
  public void identifierLookupKeepsTailChunkResultsWhenFirstChunkIsEmpty() {

    int limit = PreparedSqlRender.getParameterLimit(source);
    long[] identifiers = new long[limit + 1];
    Arrays.fill(identifiers, 0, limit, -1L);
    identifiers[limit] = STANDARD_CONCEPT_ID;

    Collection<Concept> concepts = vocabularyService.executeIdentifierLookup(source, identifiers);

    Set<Long> ids = concepts.stream().map(c -> c.conceptId).collect(Collectors.toSet());
    assertEquals(Set.of(STANDARD_CONCEPT_ID), ids);
  }

  @Test
  public void mappedLookupKeepsTailChunkResultsWhenFirstChunkIsEmpty() {

    int limit = Math.floorDiv(PreparedSqlRender.getParameterLimit(source), 3);
    long[] identifiers = new long[limit + 1];
    Arrays.fill(identifiers, 0, limit, -1L);
    identifiers[limit] = STANDARD_CONCEPT_ID;

    Collection<Concept> concepts = vocabularyService.executeMappedLookup(source, identifiers);

    Set<Long> ids = concepts.stream().map(c -> c.conceptId).collect(Collectors.toSet());
    assertEquals(Set.of(STANDARD_CONCEPT_ID, SOURCE_CONCEPT_ID), ids);
  }

  @Test
  public void mappedLookupKeepsResultsWhenFirstChunkDuplicatesTailChunk() {

    int limit = Math.floorDiv(PreparedSqlRender.getParameterLimit(source), 3);
    long[] identifiers = new long[limit + 1];
    Arrays.fill(identifiers, STANDARD_CONCEPT_ID);

    Collection<Concept> concepts = vocabularyService.executeMappedLookup(source, identifiers);

    Set<Long> ids = concepts.stream().map(c -> c.conceptId).collect(Collectors.toSet());
    assertEquals(Set.of(STANDARD_CONCEPT_ID, SOURCE_CONCEPT_ID), ids);
  }
}
