package org.ohdsi.webapi.security.authc;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.Filter;

import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.ohdsi.webapi.security.authz.mapping.ExternalRoleMapService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import com.unboundid.ldap.listener.InMemoryDirectoryServer;
import com.unboundid.ldap.listener.InMemoryDirectoryServerConfig;
import com.unboundid.ldap.listener.InMemoryListenerConfig;

/**
 * LDAP login through the real LdapAuthConfig filter chain and LoginController.Ldap,
 * against an embedded UnboundID directory. LoginService and the role-map table are mocked.
 */
public class LdapLoginTest {

  private static final String BASE_DN = "dc=example,dc=org";
  private static final String ALICE_DN = "uid=alice,ou=people," + BASE_DN;

  private static InMemoryDirectoryServer ldap;
  private static AnnotationConfigWebApplicationContext context;
  private static MockMvc mvc;
  private static LoginService loginService;
  private static ExternalRoleMapService externalRoleMapService;

  @Configuration
  @EnableWebMvc
  @EnableWebSecurity
  @Import({ HttpSecurityShared.class, LdapAuthConfig.class, LoginController.Ldap.class })
  static class TestConfig {
    @Bean
    LoginService loginService() {
      return mock(LoginService.class);
    }

    @Bean
    ExternalRoleMapService externalRoleMapService() {
      return mock(ExternalRoleMapService.class);
    }
  }

  @BeforeClass
  public static void startLdapAndContext() throws Exception {
    InMemoryDirectoryServerConfig config = new InMemoryDirectoryServerConfig(BASE_DN);
    config.setListenerConfigs(InMemoryListenerConfig.createLDAPConfig("default", 0));
    config.setSchema(null);
    ldap = new InMemoryDirectoryServer(config);
    ldap.add("dn: " + BASE_DN, "objectClass: top", "objectClass: domain", "dc: example");
    ldap.add("dn: ou=people," + BASE_DN, "objectClass: organizationalUnit", "ou: people");
    ldap.add("dn: " + ALICE_DN, "objectClass: inetOrgPerson", "uid: alice", "cn: Alice", "sn: Smith",
        "userPassword: alice-secret");
    ldap.add("dn: ou=groups," + BASE_DN, "objectClass: organizationalUnit", "ou: groups");
    ldap.add("dn: cn=researchers,ou=groups," + BASE_DN, "objectClass: groupOfNames", "cn: researchers",
        "member: " + ALICE_DN);
    ldap.startListening();

    context = new AnnotationConfigWebApplicationContext();
    context.setServletContext(new MockServletContext());
    context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("ldap-test", Map.of(
        "security.auth.ldap.enabled", "true",
        "security.auth.ldap.url", "ldap://localhost:" + ldap.getListenPort(),
        "security.auth.ldap.base-dn", BASE_DN,
        "security.auth.ldap.bind-dn", "",
        "security.auth.ldap.bind-password", "",
        "security.auth.ldap.user-search-base", "ou=people",
        "security.auth.ldap.user-filter", "(uid={0})",
        "security.auth.ldap.group-search-base", "ou=groups",
        "security.auth.ldap.group-filter", "(member={0})",
        "security.auth.ldap.group-role-attr", "cn")));
    context.register(TestConfig.class);
    context.refresh();

    loginService = context.getBean(LoginService.class);
    externalRoleMapService = context.getBean(ExternalRoleMapService.class);
    mvc = MockMvcBuilders.webAppContextSetup(context)
        .addFilters(context.getBean("springSecurityFilterChain", Filter.class))
        .build();
  }

  @AfterClass
  public static void stop() {
    if (context != null) {
      context.close();
    }
    if (ldap != null) {
      ldap.shutDown(true);
    }
  }

  @Before
  public void stubLogin() {
    reset(loginService, externalRoleMapService);
    when(externalRoleMapService.resolveRoleNames(eq(UserOrigin.LDAP), anyCollection()))
        .thenReturn(Set.of("researcher"));
    when(loginService.onSuccess(any(AuthenticatedLogin.class))).thenAnswer(inv -> {
      AuthenticatedLogin login = inv.getArgument(0);
      return new LoginService.Result(login.getLogin(), "test-jwt", new String[0], "Login successful");
    });
  }

  @Test
  public void formPostWithGoodCredentialsReturnsToken() throws Exception {
    mvc.perform(post("/user/login/ldap")
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .param("login", "alice")
            .param("password", "alice-secret"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.login").value("alice"))
        .andExpect(jsonPath("$.jwt").value("test-jwt"));

    ArgumentCaptor<AuthenticatedLogin> captor = ArgumentCaptor.forClass(AuthenticatedLogin.class);
    verify(loginService).onSuccess(captor.capture());
    assertEquals(UserOrigin.LDAP, captor.getValue().getOrigin());
    assertEquals(Set.of("researcher"), captor.getValue().getRoles());
    verify(externalRoleMapService).resolveRoleNames(UserOrigin.LDAP, Set.of("ROLE_RESEARCHERS"));
  }

  @Test
  public void formPostWithBadPasswordReturns401WithoutBasicChallenge() throws Exception {
    mvc.perform(post("/user/login/ldap")
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .param("login", "alice")
            .param("password", "wrong"))
        .andExpect(status().isUnauthorized())
        .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
        .andExpect(jsonPath("$.jwt").doesNotExist())
        .andExpect(jsonPath("$.message").value("Invalid credentials"));
  }

  @Test
  public void formPostWithMissingPasswordReturns401WithoutBasicChallenge() throws Exception {
    mvc.perform(post("/user/login/ldap")
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .param("login", "alice"))
        .andExpect(status().isUnauthorized())
        .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
        .andExpect(jsonPath("$.message").value("Missing credentials"));
  }

  @Test
  public void getWithBasicAuthStillReturnsToken() throws Exception {
    String basic = Base64.getEncoder().encodeToString("alice:alice-secret".getBytes(StandardCharsets.UTF_8));
    mvc.perform(get("/user/login/ldap").header(HttpHeaders.AUTHORIZATION, "Basic " + basic))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.login").value("alice"))
        .andExpect(jsonPath("$.jwt").value("test-jwt"));
  }

  @Test
  public void getWithoutCredentialsStillChallengesForBasic() throws Exception {
    mvc.perform(get("/user/login/ldap"))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, org.hamcrest.Matchers.startsWith("Basic")));
  }
}
