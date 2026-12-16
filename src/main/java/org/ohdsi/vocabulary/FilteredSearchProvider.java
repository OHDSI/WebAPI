package org.ohdsi.vocabulary;

import java.util.Collection;

/** Optional support for the complete concept search request, including lexical searches. */
public interface FilteredSearchProvider extends SearchProvider {
    Collection<Concept> executeFilteredSearch(SearchProviderConfig config, ConceptSearch search) throws Exception;
}
