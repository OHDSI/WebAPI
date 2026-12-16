package org.ohdsi.webapi.vocabulary;

import org.ohdsi.vocabulary.SearchProvider;
import org.ohdsi.vocabulary.SearchProviderConfig;

public interface VocabularySearchService {
    SearchProvider getSearchProvider(SearchProviderConfig config);

    <T extends SearchProvider> T getSearchProvider(SearchProviderConfig config, Class<T> capability);
}
