package org.ohdsi.webapi.vocabulary;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import org.ohdsi.vocabulary.Concept;
import org.ohdsi.vocabulary.ConceptSearch;
import org.ohdsi.vocabulary.FilteredSearchProvider;
import org.ohdsi.vocabulary.RecommendedConcept;
import org.ohdsi.vocabulary.RecommendedConceptProvider;
import org.ohdsi.vocabulary.SearchProviderConfig;
import org.ohdsi.webapi.service.VocabularyService;
import org.ohdsi.webapi.source.Source;
import org.ohdsi.webapi.source.SourceDaimon;
import org.ohdsi.webapi.source.SourceRepository;
import org.ohdsi.webapi.util.PreparedStatementRenderer;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

@Component
public class DatabaseSearchProvider implements FilteredSearchProvider, RecommendedConceptProvider {
    private final SourceRepository sourceRepository;
    private final VocabularyService vocabService;

    public DatabaseSearchProvider(SourceRepository sourceRepository, VocabularyService vocabService) {
        this.sourceRepository = sourceRepository;
        this.vocabService = vocabService;
    }

    @Override
    public boolean supports(String vocabularyVersionKey) {
        return true;
    }

    @Override
    public int getPriority() {
        return Integer.MAX_VALUE;
    }

    @Override
    public Collection<Concept> executeSearch(SearchProviderConfig config, String query, String rows) {
        ConceptSearch search = new ConceptSearch();
        search.query = query;
        return executeFilteredSearch(config, search);
    }

    @Override
    public Collection<Concept> executeFilteredSearch(SearchProviderConfig config, ConceptSearch search) {
        Source source = sourceRepository.findBySourceKey(config.getSourceKey());
        PreparedStatementRenderer psr = vocabService.prepareExecuteSearch(search, source);
        return vocabService.getSourceJdbcTemplate(source).query(psr.getSql(), psr.getSetter(), vocabService.getRowMapper());
    }

    @Override
    public Collection<RecommendedConcept> getRecommendedConcepts(SearchProviderConfig config, long[] conceptIds) {
        Source source = sourceRepository.findBySourceKey(config.getSourceKey());
        Map<Long, RecommendedConcept> concepts = new HashMap<>();
        PreparedStatementRenderer psr = new PreparedStatementRenderer(source,
                "/resources/vocabulary/sql/getRecommendConcepts.sql", "CDM_schema",
                source.getTableQualifier(SourceDaimon.DaimonType.Vocabulary), "conceptList", conceptIds);
        try {
            vocabService.getSourceJdbcTemplate(source).query(psr.getSql(), psr.getSetter(), rs -> {
                long id = rs.getLong("CONCEPT_ID");
                RecommendedConcept concept = concepts.get(id);
                if (concept == null) {
                    concept = new RecommendedConcept();
                    VocabularyService.mapConceptFields(rs, concept);
                    concepts.put(id, concept);
                }
                concept.relationships.add(rs.getString("RELATIONSHIP_ID"));
            });
        } catch (DataAccessException ex) {
            String message = ex.getMostSpecificCause().getMessage();
            if (message != null && message.contains("concept_recommended")) {
                throw new ConceptRecommendedNotInstalledException();
            }
            throw ex;
        }
        return concepts.values();
    }
}
