package org.ohdsi.vocabulary;

import java.util.Collection;

/** Optional support for recommendations grouped by concept, with all matching relationships. */
public interface RecommendedConceptProvider extends SearchProvider {
    Collection<RecommendedConcept> getRecommendedConcepts(SearchProviderConfig config, long[] conceptIds) throws Exception;
}
