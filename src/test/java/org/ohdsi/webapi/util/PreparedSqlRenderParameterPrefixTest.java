package org.ohdsi.webapi.util;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.ohdsi.webapi.AbstractDatabaseTest;
import org.ohdsi.webapi.service.VocabularyService;
import org.ohdsi.webapi.source.Source;
import org.ohdsi.webapi.source.SourceDaimon;
import org.ohdsi.webapi.vocabulary.ConceptSearch;

/**
 * Verifies that {@link PreparedSqlRender#fixPreparedStatementSql} replaces parameter tokens on
 * word boundaries so a shorter parameter name (such as {@code @term_1} or
 * {@code @conceptIdentifierList}) does not corrupt a longer parameter sharing its prefix
 * ({@code @term_10} or {@code @conceptIdentifierListLength}).
 */
public class PreparedSqlRenderParameterPrefixTest extends AbstractDatabaseTest {

  private static final String VOCAB_SCHEMA = "vocab_lexical_prefix";

  private static class TestVocabularyService extends VocabularyService {
    PreparedStatementRenderer renderSearch(ConceptSearch search, Source source) {
      return prepareExecuteSearch(search, source);
    }
  }

  private TestVocabularyService vocabularyService;
  private Source source;

  @Before
  public void setUp() {

    vocabularyService = new TestVocabularyService();

    source = mock(Source.class);
    when(source.getTableQualifier(SourceDaimon.DaimonType.Vocabulary)).thenReturn(VOCAB_SCHEMA);
    when(source.getSourceDialect()).thenReturn("postgresql");

    jdbcTemplate.execute(String.format("DROP SCHEMA IF EXISTS %1$s CASCADE; CREATE SCHEMA %1$s;", VOCAB_SCHEMA));
    jdbcTemplate.execute(String.format("CREATE TABLE %s.concept (concept_id INT, concept_name VARCHAR(255), "
        + "domain_id VARCHAR(20), vocabulary_id VARCHAR(20), concept_class_id VARCHAR(20), "
        + "standard_concept VARCHAR(1), concept_code VARCHAR(50), valid_start_date DATE, valid_end_date DATE, "
        + "invalid_reason VARCHAR(1))", VOCAB_SCHEMA));
    jdbcTemplate.execute(String.format("CREATE TABLE %s.concept_synonym (concept_id INT, "
        + "concept_synonym_name VARCHAR(1000), language_concept_id INT)", VOCAB_SCHEMA));
    jdbcTemplate.update(String.format("INSERT INTO %s.concept (concept_id, concept_name, domain_id, vocabulary_id, "
        + "concept_class_id, standard_concept, concept_code, valid_start_date, valid_end_date) "
        + "VALUES (?, ?, 'Condition', 'SNOMED', 'Clinical Finding', 'S', '421326000', "
        + "DATE '1970-01-01', DATE '2099-12-31')", VOCAB_SCHEMA),
        443732, "Type 2 diabetes mellitus with hyperglycemia and peripheral angiopathy");
  }

  @After
  public void tearDown() {

    jdbcTemplate.execute(String.format("DROP SCHEMA IF EXISTS %s CASCADE", VOCAB_SCHEMA));
  }

  @Test
  public void lexicalSearchWithTenOrMoreTermsBindsAllParameters() {

    ConceptSearch search = new ConceptSearch();
    // 9 words including 5 of length >= 8 -> 14 terms (term_1..term_14), where HashMap visits term_1 before term_10
    search.query = "type 2 diabetes mellitus with hyperglycemia and peripheral angiopathy";
    search.isLexical = true;

    PreparedStatementRenderer psr = vocabularyService.renderSearch(search, source);
    List<Long> ids = jdbcTemplate.query(psr.getSql(), psr.getSetter(), (rs, rowNum) -> rs.getLong("concept_id"));

    assertEquals(List.of(443732L), ids);
  }

  @Test
  public void fixPreparedStatementSqlDoesNotCorruptLongerPrefixSharingParameter() {

    String sql = "SELECT ancestor_concept_id FROM concept_ancestor "
        + "WHERE descendant_concept_id IN (@conceptIdentifierList) "
        + "GROUP BY ancestor_concept_id HAVING count(ancestor_concept_id) = @conceptIdentifierListLength";
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("conceptIdentifierList", new Long[]{201826L, 443732L});
    params.put("conceptIdentifierListLength", 2);

    String fixed = PreparedSqlRender.fixPreparedStatementSql(sql, params, v -> v == null ? "NULL" : "?");

    assertEquals(
        "SELECT ancestor_concept_id FROM concept_ancestor "
            + "WHERE descendant_concept_id IN (?,?) "
            + "GROUP BY ancestor_concept_id HAVING count(ancestor_concept_id) = ?",
        fixed);
  }
}
