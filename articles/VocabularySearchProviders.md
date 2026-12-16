# Vocabulary search providers

WebAPI discovers Spring beans implementing `org.ohdsi.vocabulary.SearchProvider`.
A provider compiled against the original interface can continue serving both GET
routes without recompilation. Providers can opt into either POST operation by
implementing one or both of the following interfaces from `standardized-analysis-specs`.

| Route under `/vocabulary/{sourceKey}` | Interface | Method |
| --- | --- | --- |
| GET `/search` and `/search/{query}` | `SearchProvider` | `executeSearch` |
| POST `/search` | `FilteredSearchProvider` | `executeFilteredSearch` |
| POST `/lookup/recommended` | `RecommendedConceptProvider` | `getRecommendedConcepts` |

For example, an existing provider can add filtered search by changing its
implemented interface to `FilteredSearchProvider` and implementing
`executeFilteredSearch(SearchProviderConfig config, ConceptSearch search)`.
Keep the existing simple search, priority and version support methods.
Use the request and response classes from `org.ohdsi.vocabulary`.

* Filtered search receives the original query. Honor the domain, vocabulary,
  concept class, standard concept, invalid reason and lexical options. Apply
  any backend-specific escaping inside the provider.
* Recommendations receive the input concept IDs. Return one
  `RecommendedConcept` per target concept with all matching relationships in
  `relationships`. An empty ID list returns an empty response immediately.

WebAPI selects a provider separately for each request. Among providers
implementing the operation, the lowest numeric priority supporting the
vocabulary version wins. Version keys replace spaces with underscores.
The database provider has priority `Integer.MAX_VALUE`. Both POST operations
use it when no external provider matches or vocabulary version metadata is
unavailable. An empty result is final. An exception from a selected provider
propagates for POST requests without retrying against the database.

## Building with the local shared library

Until the shared contracts are released, check out the matching
`feature/vocabulary-search-providers` branch of OHDSI/StandardizedAnalysisAPI
beside WebAPI. From the WebAPI directory, use JDK 21 and run

```sh
./mvnw -f ../StandardizedAnalysisAPI/pom.xml install
./mvnw test failsafe:verify -Dtest='Vocabulary*Test' -Dit.test=VocabularyServiceIT
```

The first command installs `org.ohdsi:standardized-analysis-specs:1.7.0-SNAPSHOT`
in the local Maven repository. No database migration or client change is needed.
