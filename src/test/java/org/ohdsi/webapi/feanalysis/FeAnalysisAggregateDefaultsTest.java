package org.ohdsi.webapi.feanalysis;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;
import org.ohdsi.webapi.AbstractDatabaseTest;
import org.ohdsi.webapi.feanalysis.domain.FeAnalysisAggregateEntity;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The test database is migrated from the B2.99.0006 baseline, like a fresh install, so the
 * aggregates must come from the V3.0.1 migration.
 */
public class FeAnalysisAggregateDefaultsTest extends AbstractDatabaseTest {

  @Autowired
  private FeAnalysisService feAnalysisService;

  @Test
  public void freshInstallHasTheAggregatesWithOneDefault() {
    List<FeAnalysisAggregateEntity> aggregates = feAnalysisService.findAggregates();

    assertEquals(50, aggregates.size());
    List<FeAnalysisAggregateEntity> defaults = aggregates.stream().filter(FeAnalysisAggregateEntity::isDefault).toList();
    assertEquals(1, defaults.size());
    assertEquals("Events count", defaults.get(0).getName());
  }
}
