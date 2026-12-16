package org.ohdsi.webapi.vocabulary;

import java.util.Arrays;
import java.util.Comparator;

import org.ohdsi.vocabulary.SearchProvider;
import org.ohdsi.vocabulary.SearchProviderConfig;
import org.springframework.stereotype.Service;

@Service
public class VocabularySearchServiceImpl implements VocabularySearchService {
    private static final String NO_PROVIDER_ERROR = "No %s for source key %s";

    private final SearchProvider[] searchProviders;

    public VocabularySearchServiceImpl(SearchProvider[] searchProviders) {
        this.searchProviders = searchProviders;
    }

    @Override
    public SearchProvider getSearchProvider(SearchProviderConfig config) {
        return getSearchProvider(config, SearchProvider.class);
    }

    @Override
    public <T extends SearchProvider> T getSearchProvider(SearchProviderConfig config, Class<T> capability) {
        return Arrays.stream(searchProviders)
                .filter(capability::isInstance)
                .map(capability::cast)
                .filter(p -> config.getVersionKey() != null || p instanceof DatabaseSearchProvider)
                .sorted(Comparator.comparingInt(SearchProvider::getPriority))
                .filter(p -> p.supports(config.getVersionKey()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(String.format(
                        NO_PROVIDER_ERROR, capability.getSimpleName(), config.getSourceKey())));
    }
}
