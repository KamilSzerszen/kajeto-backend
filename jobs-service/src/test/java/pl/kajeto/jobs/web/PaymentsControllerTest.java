package pl.kajeto.jobs.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import pl.kajeto.jobs.config.SecurityConfig;
import pl.kajeto.jobs.domain.Client;
import pl.kajeto.jobs.domain.ClientData;
import pl.kajeto.jobs.domain.ConflictException;
import pl.kajeto.jobs.domain.Job;
import pl.kajeto.jobs.domain.JobData;
import pl.kajeto.jobs.domain.Money;
import pl.kajeto.jobs.domain.Payment;
import pl.kajeto.jobs.domain.PaymentData;
import pl.kajeto.jobs.domain.PaymentKind;
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.service.PaymentService;

@WebMvcTest(PaymentsController.class)
@Import({SecurityConfig.class, PaymentMapperImpl.class})
class PaymentsControllerTest {

  private static final UUID OWNER = UUID.randomUUID();
  private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

  @Autowired private MockMvc mockMvc;

  @MockitoBean private PaymentService service;
  @MockitoBean private JwtDecoder jwtDecoder;

  private static RequestPostProcessor owner() {
    return jwt().jwt(j -> j.subject(OWNER.toString())).authorities(() -> "ROLE_OWNER");
  }

  private static Payment payment(Job job) {
    return new Payment(
        UUID.randomUUID(),
        new TenantId(OWNER),
        job,
        new PaymentData(Money.of("150.50"), LocalDate.of(2026, 12, 5), PaymentKind.ADVANCE, "n"));
  }

  private static Job job() {
    TenantId tenant = new TenantId(OWNER);
    Client client =
        new Client(UUID.randomUUID(), tenant, new ClientData("A", "600123456", null, null, null));
    return new Job(
        UUID.randomUUID(),
        tenant,
        client,
        new JobData("t", null, null, null, Money.of("1000"), null, null));
  }

  @Test
  void createReturns201WithLocationAndBody() throws Exception {
    Job job = job();
    Payment created = payment(job);
    when(service.create(any(), eq(job.getId()), any())).thenReturn(created);

    mockMvc
        .perform(
            post("/api/v1/jobs/" + job.getId() + "/payments")
                .with(owner())
                .contentType(JSON)
                .content("{\"amount\":150.50,\"paidOn\":\"2026-12-05\",\"kind\":\"ADVANCE\"}"))
        .andExpect(status().isCreated())
        .andExpect(
            header()
                .string(
                    "Location",
                    org.hamcrest.Matchers.endsWith("/api/v1/payments/" + created.getId())))
        .andExpect(jsonPath("$.jobId").value(job.getId().toString()))
        .andExpect(jsonPath("$.amount").value(150.50))
        .andExpect(jsonPath("$.kind").value("ADVANCE"));
  }

  @Test
  void invalidBodiesGive400WithTheFieldList() throws Exception {
    for (String body : List.of("{}", "{\"amount\":0}", "{\"amount\":-1}", "{\"amount\":1.234}")) {
      mockMvc
          .perform(
              post("/api/v1/jobs/" + UUID.randomUUID() + "/payments")
                  .with(owner())
                  .contentType(JSON)
                  .content(body))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.type").value("urn:kajeto:problem:validation"))
          .andExpect(jsonPath("$.errors[0].field").value("amount"));
    }
  }

  @Test
  void listGetAndSummaryReturnTheData() throws Exception {
    Job job = job();
    Payment p = payment(job);
    when(service.listForJob(job.getId())).thenReturn(List.of(p));
    when(service.get(p.getId())).thenReturn(p);
    when(service.summary()).thenReturn(new PaymentService.Summary(Money.of("7250"), 3));

    mockMvc
        .perform(get("/api/v1/jobs/" + job.getId() + "/payments").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(p.getId().toString()));
    mockMvc
        .perform(get("/api/v1/payments/" + p.getId()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.note").value("n"));
    mockMvc
        .perform(get("/api/v1/payments/summary").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.toCollect").value(7250.00))
        .andExpect(jsonPath("$.clientsCount").value(3));
  }

  @Test
  void updateAndDeleteGoThroughTheService() throws Exception {
    Payment p = payment(job());
    when(service.update(eq(p.getId()), eq(0L), any())).thenReturn(p);

    mockMvc
        .perform(
            put("/api/v1/payments/" + p.getId())
                .with(owner())
                .contentType(JSON)
                .content("{\"version\":0,\"amount\":150.50}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(delete("/api/v1/payments/" + p.getId()).with(owner()))
        .andExpect(status().isNoContent());

    verify(service).delete(p.getId());
  }

  @Test
  void notFoundAndConflictAreProblemDetails() throws Exception {
    UUID id = UUID.randomUUID();
    when(service.get(id)).thenThrow(new ResourceNotFoundException("Payment not found"));
    when(service.create(any(), any(), any())).thenThrow(new ConflictException("taken"));

    mockMvc
        .perform(get("/api/v1/payments/" + id).with(owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:not-found"));
    mockMvc
        .perform(
            post("/api/v1/jobs/" + id + "/payments")
                .with(owner())
                .contentType(JSON)
                .content("{\"amount\":1}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:conflict"));
  }

  @Test
  void withoutTokenGives401AndWorkerRoleGives403() throws Exception {
    mockMvc.perform(get("/api/v1/payments/summary")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            get("/api/v1/payments/summary")
                .with(jwt().jwt(j -> j.subject(OWNER.toString())).authorities(() -> "ROLE_WORKER")))
        .andExpect(status().isForbidden());
  }
}
