package org.ohdsi.webapi.security.authz;

import org.ohdsi.webapi.arachne.logging.event.*;
import org.ohdsi.webapi.security.authz.access.UserAuthorizations;
import org.ohdsi.webapi.util.UseEtag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 *
 * @author gennadiy.anisimov
 */

@RestController
@RequestMapping("")
public class UserController {

  private record UserInfo (
    User user,
    UserAuthorizations authz
  ){};

  @Autowired
  private AuthorizationService authorizer;

  @Value("${security.auth.ad.default.import.group}#{T(java.util.Collections).emptyList()}")
  private List<String> defaultRoles;


  @GetMapping(value = "/user", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isPermitted('list')")
  public ArrayList<User> getUsers() {
    Iterable<User> userDtos = this.authorizer.getUsers();
    ArrayList<User> users = new ArrayList<>();
    for (User u : userDtos) {
      users.add(u);
    }
    return users;
  }

  @UseEtag
  @GetMapping(value = "/user/me", produces = MediaType.APPLICATION_JSON_VALUE)
  // Open: returns the current principal's context (the anonymous principal when not logged in).
  // The UI relies on this to discover who-am-i and what-can-i-do, so it must not require login.
  public UserInfo getCurrentUser() throws Exception {
    User currentUser = this.authorizer.getCurrentUser();
    UserAuthorizations authz = this.authorizer.getUserAuthorizations(currentUser.id());
    return new UserInfo(currentUser, authz);
  }

  @GetMapping(value = "/user/{userId}/permissions", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isPermitted('list')")
  public List<Permission> getUsersPermissions(@PathVariable("userId") Long userId) throws Exception {
    List<Permission> permissions = this.authorizer.getUserPermissions(userId);
    return permissions;
  }

  @GetMapping(value = "/user/{userId}/roles", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isPermitted('list')")
  public ArrayList<Role> getUserRoles(@PathVariable("userId") Long userId) throws Exception {
    List<Role> roleList = this.authorizer.getUserRoles(userId);
    ArrayList<Role> roles = new ArrayList<>(roleList);
    Collections.sort(roles);
    return roles;
  }

  @PostMapping(value = "/role", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isPermitted('admin:security')")
  public Role createRole(@RequestBody Role role) throws Exception {
    RoleEntity roleEntity = this.authorizer.addRole(role.name(), true);
    Role newRole = Role.fromEntity(roleEntity);
    return newRole;
  }

  @PutMapping(value = "/role/{roleId}", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isPermitted('admin:security')")
  public Role updateRole(@PathVariable("roleId") Long id, @RequestBody Role role) throws Exception {
    RoleEntity roleEntity = this.authorizer.getRole(id);
    if (roleEntity == null) {
      throw new Exception("Role doesn't exist");
    }
    // a body without a name (for example one that only changes other fields) keeps the current name
    if (role.name() != null) {
      if (role.name().isBlank()) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role name must not be empty");
      }
      roleEntity.setName(role.name());
    }
    roleEntity = this.authorizer.updateRole(roleEntity);
    return Role.fromEntity(roleEntity);
  }

  @GetMapping(value = "/role", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isPermitted('list')")
  public ArrayList<Role> getRoles(
          @RequestParam(value = "include_personal", defaultValue = "false") boolean includePersonalRoles) {
    List<Role> roleList = this.authorizer.getRoles(includePersonalRoles);
    ArrayList<Role> roles = new ArrayList<>(roleList);
    return roles;
  }

  @GetMapping(value = "/role/{roleId}", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isPermitted('admin:security')")
  public Role getRole(@PathVariable("roleId") Long id) {
    RoleEntity roleEntity = this.authorizer.getRole(id);
    Role role = Role.fromEntity(roleEntity);
    return role;
  }

  @DeleteMapping(value = "/role/{roleId}")
  @PreAuthorize("isPermitted('admin:security')")
  public void removeRole(@PathVariable("roleId") Long roleId) {
    this.authorizer.removeRole(roleId);
  }

  @GetMapping(value = "/role/{roleId}/permissions", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isPermitted('list')")
  public List<Permission> getRolePermissions(@PathVariable("roleId") Long roleId) throws Exception {
    List<Permission> permissions = this.authorizer.getRolePermissions(roleId);
    return permissions;
  }

  @PutMapping(value = "/role/{roleId}/permissions")
  @PreAuthorize("isPermitted('admin:security')")
  public void addPermissionToRole(
          @PathVariable("roleId") Long roleId,
          @RequestParam List<Long> permissionIds) throws Exception {
    for (Long permissionId : permissionIds) {
      this.authorizer.addPermission(roleId, permissionId);
    }
  }

  @PutMapping(value = "/role/{roleId}/permissions/{permissionIdList}")
  @PreAuthorize("isPermitted('admin:security')")
  public void addPermissionToRole(
          @PathVariable("roleId") Long roleId,
          @PathVariable("permissionIdList") String permissionIdList) {
    String[] ids = permissionIdList.split("\\+");
    for (String permissionIdString : ids) {
      Long permissionId = Long.parseLong(permissionIdString);
      this.authorizer.addPermission(roleId, permissionId);
    }
  }

  @DeleteMapping(value = "/role/{roleId}/permissions/{permissionIdList}")
  @PreAuthorize("isPermitted('admin:security')")
  public void removePermissionFromRole(
          @PathVariable("roleId") Long roleId,
          @PathVariable("permissionIdList") String permissionIdList) {
    String[] ids = permissionIdList.split("\\+");
    for (String permissionIdString : ids) {
      Long permissionId = Long.parseLong(permissionIdString);
      this.authorizer.removePermission(roleId, permissionId);
    }
  }

  @GetMapping(value = "/role/{roleId}/users", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isPermitted('list')")
  public ArrayList<User> getRoleUsers(@PathVariable("roleId") Long roleId) throws Exception {
    List<User> users = this.authorizer.getRoleUsers(roleId);
    return new ArrayList<>(users);
  }

  @PutMapping(value = "/role/{roleId}/users/{userIdList}")
  @PreAuthorize("isPermitted('admin:security')")
  public void addUserToRole(
          @PathVariable("roleId") Long roleId,
          @PathVariable("userIdList") String userIdList) throws Exception {
    String[] ids = userIdList.split("\\+");
    for (String userIdString : ids) {
      Long userId = Long.parseLong(userIdString);
      this.authorizer.addUser(userId, roleId);
    }
  }

  @DeleteMapping(value = "/role/{roleId}/users/{userIdList}")
  @PreAuthorize("isPermitted('admin:security')")
  public void removeUserFromRole(
          @PathVariable("roleId") Long roleId,
          @PathVariable("userIdList") String userIdList) {
    String[] ids = userIdList.split("\\+");
    for (String userIdString : ids) {
      Long userId = Long.parseLong(userIdString);
      this.authorizer.removeUser(userId, roleId);
    }
  }
  
}
