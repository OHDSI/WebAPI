package org.ohdsi.webapi.service;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.ohdsi.vocabulary.Concept;
import org.ohdsi.vocabulary.ConceptSearch;
import org.ohdsi.vocabulary.FilteredSearchProvider;
import org.ohdsi.vocabulary.RecommendedConcept;
import org.ohdsi.vocabulary.RecommendedConceptProvider;
import org.ohdsi.vocabulary.SearchProvider;
import org.ohdsi.vocabulary.SearchProviderConfig;
import org.ohdsi.webapi.source.Source;
import org.ohdsi.webapi.source.SourceRepository;
import org.ohdsi.webapi.vocabulary.DatabaseSearchProvider;
import org.ohdsi.webapi.vocabulary.VocabularyInfo;
import org.ohdsi.webapi.vocabulary.VocabularySearchServiceImpl;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.test.util.ReflectionTestUtils;

public class VocabularySearchProviderTest {
  private final VocabularyService service = spy(new VocabularyService());
  private final SourceRepository sources = mock(SourceRepository.class);
  private final DatabaseSearchProvider database = spy(new DatabaseSearchProvider(sources, service));
  private final SearchProvider legacy = mock(SearchProvider.class);
  private final FilteredSearchProvider filtered = mock(FilteredSearchProvider.class);
  private final RecommendedConceptProvider recommended = mock(RecommendedConceptProvider.class);

  @Before
  public void setUp() {
    Source source = mock(Source.class);
    when(source.getSourceKey()).thenReturn("test");
    when(sources.findBySourceKey("test")).thenReturn(source);
    doReturn(sources).when(service).getSourceRepository();
    VocabularyInfo info = new VocabularyInfo();
    info.version = "v5 test";
    doReturn(info).when(service).getInfo("test");
    when(legacy.supports("v5_test")).thenReturn(true);
    when(filtered.supports("v5_test")).thenReturn(true);
    when(recommended.supports("v5_test")).thenReturn(true);
    when(filtered.getPriority()).thenReturn(10);
    when(recommended.getPriority()).thenReturn(20);
    useProviders(database, recommended, filtered, legacy);
  }

  private void useProviders(SearchProvider... providers) {
    ReflectionTestUtils.setField(service, "vocabSearchService", new VocabularySearchServiceImpl(providers));
  }

  @Test
  public void legacyProviderOnlyOverridesSimpleSearch() throws Exception {
    useProviders(database, legacy);
    ConceptSearch request = new ConceptSearch();
    long[] ids = {11, 22};
    List<Concept> simple = List.of(new Concept());
    List<Concept> matches = List.of(new Concept());
    List<RecommendedConcept> suggestions = List.of(new RecommendedConcept());
    when(legacy.executeSearch(any(), eq("abc"), eq("5"))).thenReturn(simple);
    doReturn(matches).when(database).executeFilteredSearch(any(), same(request));
    doReturn(suggestions).when(database).getRecommendedConcepts(any(), same(ids));

    assertSame(simple, service.executeSearch("test", "abc", "5"));
    assertSame(matches, service.executeSearch("test", request));
    assertSame(suggestions, service.getRecommendedConceptsByList("test", ids));
  }

  @Test
  public void priorityAndVersionAreEvaluatedPerOperation() {
    FilteredSearchProvider unsupported = mock(FilteredSearchProvider.class);
    FilteredSearchProvider alternate = mock(FilteredSearchProvider.class);
    when(alternate.supports("v5_test")).thenReturn(true);
    when(alternate.getPriority()).thenReturn(15);
    VocabularySearchServiceImpl selector = new VocabularySearchServiceImpl(
        new SearchProvider[]{database, unsupported, alternate, recommended, filtered, legacy});
    SearchProviderConfig config = new SearchProviderConfig("test", "v5_test");
    assertSame(legacy, selector.getSearchProvider(config));
    assertSame(filtered, selector.getSearchProvider(config, FilteredSearchProvider.class));
    assertSame(recommended, selector.getSearchProvider(config, RecommendedConceptProvider.class));
    SearchProviderConfig other = new SearchProviderConfig("test", "other");
    assertSame(database, selector.getSearchProvider(other, FilteredSearchProvider.class));
    assertSame(database, selector.getSearchProvider(other, RecommendedConceptProvider.class));
  }

  @Test
  public void forwardsUnmodifiedFiltersAndAcceptsEmptyResults() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    String json = """
        {"QUERY":"[abc]","IS_LEXICAL":true,"DOMAIN_ID":["Drug"],"VOCABULARY_ID":["RxNorm"],
         "STANDARD_CONCEPT":"S","INVALID_REASON":"V","CONCEPT_CLASS_ID":["Ingredient"]}
        """;
    ConceptSearch request = mapper.readValue(json, ConceptSearch.class);
    when(filtered.executeFilteredSearch(any(), same(request))).thenReturn(List.of());
    assertTrue(service.executeSearch("test", request).isEmpty());
    verify(filtered).executeFilteredSearch(argThat(config -> "test".equals(config.getSourceKey())
        && "v5_test".equals(config.getVersionKey())), same(request));
    assertEquals(mapper.readTree(json), mapper.valueToTree(request));
    verify(database, never()).executeFilteredSearch(any(), any());
  }

  @Test
  public void forwardsIdsAndPreservesRelationships() throws Exception {
    long[] ids = {42, 17};
    RecommendedConcept result = new RecommendedConcept();
    result.conceptId = 99L;
    result.relationships.add("Maps to");
    when(recommended.getRecommendedConcepts(any(), same(ids))).thenReturn(List.of(result));
    ObjectMapper mapper = new ObjectMapper();
    var response = mapper.valueToTree(service.getRecommendedConceptsByList("test", ids));
    assertEquals(99L, response.at("/0/CONCEPT_ID").asLong());
    assertEquals("Maps to", response.at("/0/RELATIONSHIPS/0").asText());
    verify(database, never()).getRecommendedConcepts(any(), any());
  }

  @Test
  public void emptyIdsSkipProviderSelection() throws Exception {
    assertTrue(service.getRecommendedConceptsByList("test", new long[0]).isEmpty());
    verify(service, never()).getInfo(any());
    verifyNoInteractions(recommended);
  }

  @Test
  public void missingMetadataUsesDatabase() throws Exception {
    doThrow(new DataRetrievalFailureException("missing version")).when(service).getInfo("test");
    doReturn(List.of()).when(database).executeFilteredSearch(any(), any());
    doReturn(List.of()).when(database).getRecommendedConcepts(any(), any());
    service.executeSearch("test", new ConceptSearch());
    service.getRecommendedConceptsByList("test", new long[]{1});
    verify(database).executeFilteredSearch(any(), any());
    verify(database).getRecommendedConcepts(any(), any());
    verifyNoInteractions(legacy, filtered, recommended);
  }

  @Test
  public void providerFailureDoesNotTriggerAnotherSearch() throws Exception {
    Exception failure = new Exception("provider unavailable");
    when(filtered.executeFilteredSearch(any(), any())).thenThrow(failure);
    assertSame(failure, assertThrows(Exception.class, () -> service.executeSearch("test", new ConceptSearch())));
    verify(database, never()).executeFilteredSearch(any(), any());
  }
}
