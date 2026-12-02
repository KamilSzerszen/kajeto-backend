package pl.kajeto.jobs.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import pl.kajeto.jobs.config.SecurityConfig;
import pl.kajeto.jobs.domain.Client;
import pl.kajeto.jobs.domain.ClientData;
import pl.kajeto.jobs.domain.ConflictException;
import pl.kajeto.jobs.domain.InvalidRequestException;
import pl.kajeto.jobs.domain.Job;
import pl.kajeto.jobs.domain.JobData;
import pl.kajeto.jobs.domain.JobStatus;
import pl.kajeto.jobs.domain.Money;
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.service.JobService;

@WebMvcTest(JobsController.class)
@Import({SecurityConfig.class, JobMapperImpl.class})
class JobsControllerTest {

  private static final UUID OWNER = UUID.randomUUID();
  private static final UUID CLIENT_ID = UUID.randomUUID();
  private static final String BODY =
      "{\"clientId\":\""
          + CLIENT_ID
          + "\",\"title\":\"Bathroom\",\"agreedPrice\":6000,"
          + "\"deposit\":2000.5}";

  @Autowired private MockMvc mockMvc;

  @MockitoBean private JobService service;
  @MockitoBean private JwtDecoder jwtDecoder;

  private static RequestPostProcessor owner() {
    return jwt().jwt(j -> j.subject(OWNER.toString())).authorities(() -> "ROLE_OWNER");
  }

  private static Job job() {
    Client client =
        new Client(
            CLIENT_ID,
            new TenantId(OWNER),
            new ClientData("Jan Kowalski", "600123456", null, "ul. Długa 5", null));
    Job job =
        new Job(
            UUID.randomUUID(),
            new TenantId(OWNER),
            client,
            new JobData("Bathroom", null, null, null, Money.of("6000"), Money.of("2000"), null));
    ReflectionTestUtils.setField(job, "version", 0L);
    return job;
  }

  @Test
  void withoutTokenReturns401() throws Exception {
    mockMvc
        .perform(get("/api/v1/jobs"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
  }

  @Test
  void workerRoleReturns403() throws Exception {
    mockMvc
        .perform(
            get("/api/v1/jobs")
                .with(jwt().jwt(j -> j.subject(OWNER.toString())).authorities(() -> "ROLE_WORKER")))
        .andExpect(status().isForbidden());
  }

  @Test
  void createReturns201WithLocationAndComputedAmounts() throws Exception {
    Job created = job();
    when(service.create(any(), any(), any())).thenReturn(created);

    mockMvc
        .perform(
            post("/api/v1/jobs")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "http://localhost/api/v1/jobs/" + created.getId()))
        .andExpect(jsonPath("$.id").value(created.getId().toString()))
        .andExpect(jsonPath("$.clientId").value(CLIENT_ID.toString()))
        .andExpect(jsonPath("$.clientName").value("Jan Kowalski"))
        .andExpect(jsonPath("$.status").value("PLANNED"))
        .andExpect(jsonPath("$.address").value("ul. Długa 5"))
        .andExpect(jsonPath("$.agreedPrice").value(6000.00))
        .andExpect(jsonPath("$.paidTotal").value(2000.00))
        .andExpect(jsonPath("$.toPay").value(4000.00))
        .andExpect(jsonPath("$.version").value(0))
        .andExpect(jsonPath("$.ownerId").doesNotExist());

    ArgumentCaptor<JobData> data = ArgumentCaptor.forClass(JobData.class);
    verify(service).create(eq(null), eq(CLIENT_ID), data.capture());
    assertThat(data.getValue().deposit().amount()).isEqualByComparingTo("2000.50");
  }

  @Test
  void ownerIdAndStatusInTheBodyAreIgnored() throws Exception {
    when(service.create(any(), any(), any())).thenReturn(job());
    String body =
        "{\"clientId\":\""
            + CLIENT_ID
            + "\",\"title\":\"Job\",\"ownerId\":\""
            + UUID.randomUUID()
            + "\",\"status\":\"DONE\"}";

    mockMvc
        .perform(
            post("/api/v1/jobs")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("PLANNED"));
  }

  @Test
  void invalidBodyReturns400WithFieldList() throws Exception {
    String body = "{\"title\":\"\",\"agreedPrice\":-1,\"deposit\":1.234}";

    mockMvc
        .perform(
            post("/api/v1/jobs")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:validation"))
        .andExpect(
            jsonPath("$.errors[*].field")
                .value(containsInAnyOrder("clientId", "title", "agreedPrice", "deposit")));
  }

  @Test
  void depositAbovePriceReturns400() throws Exception {
    when(service.create(any(), any(), any())).thenReturn(job());
    String body =
        "{\"clientId\":\""
            + CLIENT_ID
            + "\",\"title\":\"Job\",\"agreedPrice\":100,\"deposit\":200}";

    mockMvc
        .perform(
            post("/api/v1/jobs")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:validation"))
        .andExpect(
            jsonPath("$.detail").value("The deposit must not be higher than the agreed price"));
  }

  @Test
  void getReturnsTheJob() throws Exception {
    Job job = job();
    when(service.get(job.getId())).thenReturn(job);

    mockMvc
        .perform(get("/api/v1/jobs/" + job.getId()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("Bathroom"));
  }

  @Test
  void unknownJobReturns404ProblemDetails() throws Exception {
    UUID id = UUID.randomUUID();
    when(service.get(id)).thenThrow(new ResourceNotFoundException("Job not found"));

    mockMvc
        .perform(get("/api/v1/jobs/" + id).with(owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:not-found"));
  }

  @Test
  void putWithoutVersionReturns400() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/jobs/" + UUID.randomUUID())
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("version"));
  }

  @Test
  void putWithStaleVersionReturns409() throws Exception {
    UUID id = UUID.randomUUID();
    when(service.update(eq(id), eq(0L), eq(CLIENT_ID), any()))
        .thenThrow(new ObjectOptimisticLockingFailureException(Job.class, id));

    mockMvc
        .perform(
            put("/api/v1/jobs/" + id)
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"version\":0,\"clientId\":\"" + CLIENT_ID + "\",\"title\":\"Bathroom\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:version-conflict"));
  }

  @Test
  void statusChangeReturnsTheJob() throws Exception {
    Job job = job();
    when(service.changeStatus(job.getId(), 0L, JobStatus.IN_PROGRESS)).thenReturn(job);

    mockMvc
        .perform(
            post("/api/v1/jobs/" + job.getId() + "/status")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"IN_PROGRESS\",\"version\":0}"))
        .andExpect(status().isOk());
  }

  @Test
  void forbiddenTransitionReturns409() throws Exception {
    UUID id = UUID.randomUUID();
    when(service.changeStatus(eq(id), eq(0L), eq(JobStatus.DONE)))
        .thenThrow(new ConflictException("A job cannot move from PLANNED to DONE"));

    mockMvc
        .perform(
            post("/api/v1/jobs/" + id + "/status")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"DONE\",\"version\":0}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:conflict"));
  }

  @Test
  void statusRequestNeedsAKnownStatusAndAVersion() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/jobs/" + UUID.randomUUID() + "/status")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"NEW\",\"version\":0}"))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            post("/api/v1/jobs/" + UUID.randomUUID() + "/status")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("status", "version")));
  }

  @Test
  void deleteReturns204() throws Exception {
    UUID id = UUID.randomUUID();

    mockMvc.perform(delete("/api/v1/jobs/" + id).with(owner())).andExpect(status().isNoContent());

    verify(service).delete(id);
  }

  @Test
  void listPassesFiltersAndPagingAndReturnsAStablePageShape() throws Exception {
    when(service.search(eq(JobStatus.DONE), eq("bath"), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(job()), PageRequest.of(1, 5), 6));

    mockMvc
        .perform(get("/api/v1/jobs?status=DONE&q=bath&page=1&size=5&sort=title,desc").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.size").value(5))
        .andExpect(jsonPath("$.totalElements").value(6))
        .andExpect(jsonPath("$.totalPages").value(2));

    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
    verify(service).search(eq(JobStatus.DONE), eq("bath"), pageable.capture());
    assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
    assertThat(pageable.getValue().getSort().getOrderFor("title").isDescending()).isTrue();
  }

  @Test
  void unknownStatusFilterReturns400() throws Exception {
    mockMvc
        .perform(get("/api/v1/jobs?status=NEW").with(owner()))
        .andExpect(status().isBadRequest());
  }

  @Test
  void forbiddenSortFieldReturns400() throws Exception {
    when(service.search(any(), any(), any(Pageable.class)))
        .thenThrow(new InvalidRequestException("Cannot sort by 'ownerId'"));

    mockMvc
        .perform(get("/api/v1/jobs?sort=ownerId").with(owner()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:validation"));
  }
}
