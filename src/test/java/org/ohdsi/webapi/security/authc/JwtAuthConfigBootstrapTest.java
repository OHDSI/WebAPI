package org.ohdsi.webapi.security.authc;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;
import java.util.UUID;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.ohdsi.webapi.security.apikey.ApiKeyAuthFilter;
import org.ohdsi.webapi.security.apikey.ApiKeyService;
import org.ohdsi.webapi.security.authz.UserRepository;
import org.ohdsi.webapi.security.session.SessionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@RunWith(SpringRunner.class)
@WebAppConfiguration
@ContextConfiguration(classes = JwtAuthConfigBootstrapTest.BootstrapTestConfig.class)
@TestPropertySource(properties = {
    "security.allowAnonymousAccess=false",
    "security.jwt.algorithm=HS256",
    "security.jwt.secret=regression-test-secret-with-at-least-32-characters"
})
public class JwtAuthConfigBootstrapTest {

  private static final UUID CODE = UUID.fromString("00000000-0000-0000-0000-000000000001");

  @Autowired
  private WebApplicationContext context;

  @Autowired
  private FilterChainProxy securityFilterChain;

  @Autowired
  private OneTimeCodeService oneTimeCodeService;

  private MockMvc mvc;

  @Before
  public void setUp() {
    reset(oneTimeCodeService);
    mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
  }

  @Test
  public void validOneTimeCodeCanBeRedeemedBeforeJwtAuthentication() throws Exception {
    OneTimeCodeEntity code = new OneTimeCodeEntity();
    code.setLogin("oidc-test-user");
    code.setJwtToken("regression-only-jwt");
    when(oneTimeCodeService.validateAndConsume(CODE)).thenReturn(Optional.of(code));

    MvcResult result = mvc.perform(get("/WebAPI/user/login/otc")
        .contextPath("/WebAPI").servletPath("/user/login/otc")
        .param("code", CODE.toString()))
        .andExpect(status().isOk()).andReturn();

    assertEquals("regression-only-jwt", new ObjectMapper()
        .readTree(result.getResponse().getContentAsString()).get("jwt").asText());
    verify(oneTimeCodeService).validateAndConsume(CODE);
  }

  @Test
  public void invalidOneTimeCodeIsRejectedByTheController() throws Exception {
    when(oneTimeCodeService.validateAndConsume(CODE)).thenReturn(Optional.empty());

    MvcResult result = mvc.perform(get("/WebAPI/user/login/otc")
        .contextPath("/WebAPI").servletPath("/user/login/otc")
        .param("code", CODE.toString()))
        .andExpect(status().isUnauthorized()).andReturn();

    assertEquals("Invalid or expired code", new ObjectMapper()
        .readTree(result.getResponse().getContentAsString()).get("message").asText());
    verify(oneTimeCodeService).validateAndConsume(CODE);
  }

  @Test
  public void otherApiEndpointsStillRequireAuthentication() throws Exception {
    mvc.perform(get("/WebAPI/user/me").contextPath("/WebAPI").servletPath("/user/me"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  public void bootstrapExceptionDoesNotAllowPostRequests() throws Exception {
    mvc.perform(post("/WebAPI/user/login/otc")
        .contextPath("/WebAPI").servletPath("/user/login/otc")
        .param("code", CODE.toString()))
        .andExpect(status().isUnauthorized());
    verify(oneTimeCodeService, never()).validateAndConsume(any(UUID.class));
  }

  @TestConfiguration
  @EnableWebMvc
  @EnableWebSecurity
  @Import({JwtAuthConfig.class, HttpSecurityShared.class})
  static class BootstrapTestConfig {
    @Bean
    SessionService sessionService() { return mock(SessionService.class); }

    @Bean
    UserRepository userRepository() { return mock(UserRepository.class); }

    @Bean
    ApiKeyService apiKeyService() { return mock(ApiKeyService.class); }

    @Bean
    ApiKeyAuthFilter apiKeyAuthFilter(ApiKeyService service) { return new ApiKeyAuthFilter(service); }

    @Bean
    OneTimeCodeService oneTimeCodeService() { return mock(OneTimeCodeService.class); }

    @Bean
    OneTimeCodeProperties oneTimeCodeProperties() { return new OneTimeCodeProperties(); }

    @Bean
    LoginController.OTC otcController(OneTimeCodeService service) {
      return new LoginController.OTC(service);
    }
  }
}
