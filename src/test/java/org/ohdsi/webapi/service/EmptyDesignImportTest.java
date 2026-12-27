package org.ohdsi.webapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.Test;
import org.ohdsi.webapi.AbstractDatabaseTest;
import org.ohdsi.webapi.cohortcharacterization.CcController;
import org.ohdsi.webapi.cohortcharacterization.dto.CcExportDTO;
import org.ohdsi.webapi.ircalc.IRAnalysisResource;
import org.ohdsi.webapi.ircalc.dto.IRAnalysisDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class EmptyDesignImportTest extends AbstractDatabaseTest {

  @Autowired
  private CcController ccController;
  @Autowired
  private IRAnalysisResource irAnalysisResource;

  private static void assertBadRequest(ThrowingCallable doImport) {
    assertThatThrownBy(doImport).isInstanceOfSatisfying(ResponseStatusException.class,
            e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
  }

  @Test
  public void emptyCharacterizationIsRejected() {
    assertBadRequest(() -> ccController.doImport(new CcExportDTO()));
  }

  @Test
  public void emptyIncidenceRateIsRejected() {
    assertBadRequest(() -> irAnalysisResource.doImport(new IRAnalysisDTO()));
  }
}
