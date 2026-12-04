package org.ohdsi.webapi.security.authz;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.ohdsi.webapi.AbstractDatabaseTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class UserControllerUpdateRoleTest extends AbstractDatabaseTest {

  private static final Long ROLE_ID = 52001L;
  private static final String ROLE_NAME = "UpdateRoleTestRole";

  @Autowired
  private UserController userController;

  @Before
  public void insertRole() {
    deleteRole();
    jdbcTemplate.update("INSERT INTO " + ohdsiSchema + ".sec_role (id, name, system_role) VALUES (?, ?, true)",
        ROLE_ID, ROLE_NAME);
  }

  @After
  public void deleteRole() {
    jdbcTemplate.update("DELETE FROM " + ohdsiSchema + ".sec_role WHERE id = ?", ROLE_ID);
  }

  private String storedName() {
    return jdbcTemplate.queryForObject("SELECT name FROM " + ohdsiSchema + ".sec_role WHERE id = ?",
        String.class, ROLE_ID);
  }

  @Test
  public void updateWithoutNameKeepsTheName() throws Exception {
    Role updated = userController.updateRole(ROLE_ID, new Role(null, null, false, false));

    assertEquals(ROLE_NAME, updated.name());
    assertEquals(ROLE_NAME, storedName());
  }

  @Test
  public void updateWithNameRenamesTheRole() throws Exception {
    Role updated = userController.updateRole(ROLE_ID, new Role(null, "RenamedRole", false, false));

    assertEquals("RenamedRole", updated.name());
    assertEquals("RenamedRole", storedName());
  }

  @Test
  public void updateWithBlankNameIsRejected() throws Exception {
    try {
      userController.updateRole(ROLE_ID, new Role(null, " ", false, false));
      fail("expected 400");
    } catch (ResponseStatusException e) {
      assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
    }
    assertEquals(ROLE_NAME, storedName());
  }
}
