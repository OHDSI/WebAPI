package org.ohdsi.webapi.security.authz;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Test;
import org.ohdsi.webapi.AbstractDatabaseTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class RemoveBuiltInRoleTest extends AbstractDatabaseTest {

  private static final Long ROLE_ID = 53001L;

  @Autowired
  private AuthorizationService authorizationService;

  @After
  public void deleteRole() {
    jdbcTemplate.update("DELETE FROM " + ohdsiSchema + ".sec_role WHERE id = ?", ROLE_ID);
  }

  private int countRoles(String name) {
    return jdbcTemplate.queryForObject("SELECT count(*) FROM " + ohdsiSchema + ".sec_role WHERE name = ?",
        Integer.class, name);
  }

  @Test
  public void builtInRolesCannotBeDeleted() {
    for (String name : RoleService.BUILT_IN_ROLES) {
      Long id = jdbcTemplate.queryForObject("SELECT id FROM " + ohdsiSchema + ".sec_role WHERE name = ?",
          Long.class, name);
      try {
        authorizationService.removeRole(id);
        fail("deleted built-in role " + name);
      } catch (ResponseStatusException e) {
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
      }
      assertEquals(1, countRoles(name));
    }
  }

  @Test
  public void otherRolesCanBeDeleted() {
    jdbcTemplate.update("INSERT INTO " + ohdsiSchema + ".sec_role (id, name, system_role) VALUES (?, ?, true)",
        ROLE_ID, "RemoveRoleTestRole");

    authorizationService.removeRole(ROLE_ID);

    assertEquals(0, countRoles("RemoveRoleTestRole"));
  }

  @Test
  public void personalRoleWithABuiltInNameCanBeDeleted() {
    // a user with the login "admin" has a personal (non-system) role of that name
    jdbcTemplate.update("INSERT INTO " + ohdsiSchema + ".sec_role (id, name, system_role) VALUES (?, 'admin', false)",
        ROLE_ID);

    authorizationService.removeRole(ROLE_ID);

    assertEquals(1, countRoles("admin"));
  }
}
