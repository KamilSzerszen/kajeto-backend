package pl.kajeto.jobs.web;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pl.kajeto.jobs.config.SecurityConfig;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.service.JobService;

@WebMvcTest(JobsController.class)
@Import({SecurityConfig.class, JobMapperImpl.class})
class JobsControllerSecurityTest {

  private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");

  @Autowired private MockMvc mockMvc;

  @MockitoBean private JwtDecoder jwtDecoder;
  @MockitoBean private JobService jobService;

  @Test
  void withoutTokenReturns401() throws Exception {
    mockMvc
        .perform(get("/api/v1/jobs/ping"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:unauthorized"))
        .andExpect(jsonPath("$.status").value(401));
  }

  @Test
  void withTokenWithoutOwnerRoleReturns403() throws Exception {
    mockMvc
        .perform(get("/api/v1/jobs/ping").with(jwt().authorities(() -> "ROLE_WORKER")))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:forbidden"))
        .andExpect(jsonPath("$.status").value(403));
  }

  @Test
  void withOwnerRoleReturns200() throws Exception {
    when(jobService.currentOwner()).thenReturn(new TenantId(OWNER));
    mockMvc
        .perform(
            get("/api/v1/jobs/ping")
                .with(jwt().jwt(j -> j.subject(OWNER.toString())).authorities(() -> "ROLE_OWNER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ok"))
        .andExpect(jsonPath("$.subject").value(OWNER.toString()));
  }
}
