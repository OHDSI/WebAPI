package org.ohdsi.webapi.cohortdefinition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.After;
import org.junit.Test;
import org.ohdsi.circe.cohortdefinition.CohortExpression;
import org.ohdsi.webapi.AbstractDatabaseTest;
import org.ohdsi.webapi.cohortdefinition.dto.CohortDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class GenerateCohortRequestTest extends AbstractDatabaseTest {

  @Autowired
  private CohortDefinitionService cohortDefinitionService;
  @Autowired
  private CohortDefinitionRepository cohortDefinitionRepository;

  @After
  public void deleteCohorts() {
    cohortDefinitionRepository.deleteAll();
  }

  private int createCohort(CohortExpression expression) {
    CohortDTO dto = new CohortDTO();
    dto.setName("Generate request test");
    dto.setExpression(expression);
    return cohortDefinitionService.createCohortDefinition(dto).getId();
  }

  private void assertRejected(int id, HttpStatus status, String reason) {
    assertThatThrownBy(() -> cohortDefinitionService.generateCohort(id, "NO_SUCH_SOURCE", false))
            .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
              assertThat(e.getStatusCode()).isEqualTo(status);
              assertThat(e.getReason()).isEqualTo(reason);
            });
  }

  @Test
  public void unknownSourceIsNotFound() {
    assertRejected(createCohort(new CohortExpression()), HttpStatus.NOT_FOUND, "Source with key 'NO_SUCH_SOURCE' not found");
  }

  @Test
  public void unknownCohortIsNotFound() {
    assertRejected(-1, HttpStatus.NOT_FOUND, "Cohort definition with id = -1 not found");
  }

  @Test
  public void cohortWithoutExpressionIsRejected() {
    int id = createCohort(null);

    assertRejected(id, HttpStatus.BAD_REQUEST, "Cohort definition with id = " + id + " has no expression to generate");
  }
}
