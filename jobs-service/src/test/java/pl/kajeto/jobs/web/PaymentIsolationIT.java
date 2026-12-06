package pl.kajeto.jobs.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The whole stack against PostgreSQL, with two tradespeople: tenant A never sees, changes or
 * deletes the payments of tenant B, cannot attach a payment to B's job, and B's money never shows
 * up in A's amounts.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class PaymentIsolationIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

  private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

  @MockitoBean private JwtDecoder jwtDecoder;

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private JdbcTemplate jdbc;

  /** A fresh tradesperson per test, so tests do not see each other's rows. */
  private static RequestPostProcessor tradesperson(UUID sub) {
    return jwt().jwt(j -> j.subject(sub.toString())).authorities(() -> "ROLE_OWNER");
  }

  private JsonNode postJson(String url, RequestPostProcessor as, String body, int expected)
      throws Exception {
    String response =
        mockMvc
            .perform(post(url).with(as).contentType(JSON).content(body))
            .andExpect(status().is(expected))
            .andReturn()
            .getResponse()
            .getContentAsString();
    return objectMapper.readTree(response);
  }

  private JsonNode getJson(String url, RequestPostProcessor as) throws Exception {
    String response =
        mockMvc
            .perform(get(url).with(as))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return objectMapper.readTree(response);
  }

  private String client(RequestPostProcessor as, String name) throws Exception {
    return postJson(
            "/api/v1/clients", as, "{\"name\":\"" + name + "\",\"phone\":\"600123456\"}", 201)
        .get("id")
        .asText();
  }

  private String job(RequestPostProcessor as, String clientId, String price, String deposit)
      throws Exception {
    return postJson(
            "/api/v1/jobs",
            as,
            "{\"clientId\":\""
                + clientId
                + "\",\"title\":\"Job\",\"agreedPrice\":"
                + price
                + ",\"deposit\":"
                + deposit
                + "}",
            201)
        .get("id")
        .asText();
  }

  private JsonNode pay(RequestPostProcessor as, String jobId, String amount) throws Exception {
    return postJson("/api/v1/jobs/" + jobId + "/payments", as, "{\"amount\":" + amount + "}", 201);
  }

  private JsonNode summary(RequestPostProcessor as) throws Exception {
    return getJson("/api/v1/payments/summary", as);
  }

  @Test
  void tradespersonACannotSeeChangeOrDeleteTradespersonBsPayment() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String jobOfB = job(b, client(b, "Client of B"), "1000", "0");
    String id = pay(b, jobOfB, "100.00").get("id").asText();

    mockMvc.perform(get("/api/v1/payments/" + id).with(a)).andExpect(status().isNotFound());
    mockMvc
        .perform(
            put("/api/v1/payments/" + id)
                .with(a)
                .contentType(JSON)
                .content("{\"version\":0,\"amount\":1}"))
        .andExpect(status().isNotFound());
    mockMvc.perform(delete("/api/v1/payments/" + id).with(a)).andExpect(status().isNotFound());

    // B still has the payment, untouched
    mockMvc
        .perform(get("/api/v1/payments/" + id).with(b))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.amount").value(100.00));
  }

  @Test
  void aPaymentCannotBeAddedToOrListedFromSomeoneElsesJob() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String jobOfB = job(b, client(b, "Client of B"), "1000", "0");
    pay(b, jobOfB, "100");

    postJson("/api/v1/jobs/" + jobOfB + "/payments", a, "{\"amount\":50}", 404);
    mockMvc
        .perform(get("/api/v1/jobs/" + jobOfB + "/payments").with(a))
        .andExpect(status().isNotFound());

    mockMvc
        .perform(get("/api/v1/jobs/" + jobOfB + "/payments").with(b))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(1)));
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM payment WHERE job_id = ?::uuid", Long.class, jobOfB))
        .isEqualTo(1);
  }

  @Test
  void ownerAndJobInTheJsonAreIgnored() throws Exception {
    UUID me = UUID.randomUUID();
    RequestPostProcessor a = tradesperson(me);
    String mine = job(a, client(a, "Mine"), "1000", "0");
    String other = job(a, client(a, "Other"), "1000", "0");

    JsonNode created =
        postJson(
            "/api/v1/jobs/" + mine + "/payments",
            a,
            "{\"amount\":10,\"ownerId\":\"" + UUID.randomUUID() + "\",\"jobId\":\"" + other + "\"}",
            201);

    assertThat(created.get("jobId").asText()).isEqualTo(mine);
    assertThat(
            jdbc.queryForObject(
                "SELECT owner_id::text FROM payment WHERE id = ?::uuid",
                String.class,
                created.get("id").asText()))
        .isEqualTo(me.toString());
  }

  @Test
  void toPayAndPaidTotalFollowTheDepositAndEveryPaymentInDetailAndInTheList() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String jobId = job(a, client(a, "Kowalski"), "6000", "2000");

    JsonNode first = pay(a, jobId, "1000");
    pay(a, jobId, "500.50");

    JsonNode detail = getJson("/api/v1/jobs/" + jobId, a);
    assertThat(detail.get("paidTotal").decimalValue()).isEqualByComparingTo("3500.50");
    assertThat(detail.get("toPay").decimalValue()).isEqualByComparingTo("2499.50");
    assertThat(detail.get("overpaid").decimalValue()).isEqualByComparingTo("0");
    JsonNode listed = getJson("/api/v1/jobs", a).get("content").get(0);
    assertThat(listed.get("paidTotal").decimalValue()).isEqualByComparingTo("3500.50");

    // editing and deleting a payment moves the totals
    mockMvc
        .perform(
            put("/api/v1/payments/" + first.get("id").asText())
                .with(a)
                .contentType(JSON)
                .content("{\"version\":0,\"amount\":2000,\"kind\":\"ADVANCE\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.version").value(1))
        .andExpect(jsonPath("$.kind").value("ADVANCE"));
    assertThat(getJson("/api/v1/jobs/" + jobId, a).get("toPay").decimalValue())
        .isEqualByComparingTo("1499.50");
    mockMvc
        .perform(delete("/api/v1/payments/" + first.get("id").asText()).with(a))
        .andExpect(status().isNoContent());
    assertThat(getJson("/api/v1/jobs/" + jobId, a).get("toPay").decimalValue())
        .isEqualByComparingTo("3499.50");
  }

  @Test
  void overpaymentShowsZeroToPayAndTheSurplusNotANegativeAmount() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String jobId = job(a, client(a, "Nowak"), "1000", "0");
    pay(a, jobId, "1200.50");

    JsonNode detail = getJson("/api/v1/jobs/" + jobId, a);

    assertThat(detail.get("toPay").decimalValue()).isEqualByComparingTo("0");
    assertThat(detail.get("overpaid").decimalValue()).isEqualByComparingTo("200.50");
  }

  @Test
  void staleVersionGives409AndDeletedPaymentDisappearsButTheRowStays() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String jobId = job(a, client(a, "Kowalski"), "1000", "0");
    String id = pay(a, jobId, "100").get("id").asText();
    mockMvc
        .perform(
            put("/api/v1/payments/" + id)
                .with(a)
                .contentType(JSON)
                .content("{\"version\":0,\"amount\":120}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            put("/api/v1/payments/" + id)
                .with(a)
                .contentType(JSON)
                .content("{\"version\":0,\"amount\":130}"))
        .andExpect(status().isConflict());

    mockMvc.perform(delete("/api/v1/payments/" + id).with(a)).andExpect(status().isNoContent());
    mockMvc.perform(get("/api/v1/payments/" + id).with(a)).andExpect(status().isNotFound());
    mockMvc
        .perform(get("/api/v1/jobs/" + jobId + "/payments").with(a))
        .andExpect(jsonPath("$", hasSize(0)));
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM payment WHERE id = ?::uuid AND deleted_at IS NOT NULL",
                Long.class,
                id))
        .isEqualTo(1);
  }

  @Test
  void listIsOldestFirstAndDefaultsTheDateToToday() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String jobId = job(a, client(a, "Kowalski"), "1000", "0");
    postJson(
        "/api/v1/jobs/" + jobId + "/payments", a, "{\"amount\":2,\"paidOn\":\"2026-01-10\"}", 201);
    postJson(
        "/api/v1/jobs/" + jobId + "/payments", a, "{\"amount\":1,\"paidOn\":\"2026-01-05\"}", 201);

    mockMvc
        .perform(get("/api/v1/jobs/" + jobId + "/payments").with(a))
        .andExpect(jsonPath("$[0].amount").value(1.0))
        .andExpect(jsonPath("$[1].amount").value(2.0));
    JsonNode noDate = pay(a, jobId, "3");
    assertThat(LocalDate.parse(noDate.get("paidOn").asText()))
        .isBetween(LocalDate.now().minusDays(1), LocalDate.now().plusDays(1));
    assertThat(noDate.get("kind").asText()).isEqualTo("PAYMENT");
  }

  @Test
  void badInputGives400() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String jobId = job(a, client(a, "Kowalski"), "1000", "0");
    String url = "/api/v1/jobs/" + jobId + "/payments";

    postJson(url, a, "{\"amount\":0}", 400);
    postJson(url, a, "{\"amount\":-5}", 400);
    postJson(url, a, "{\"amount\":1.234}", 400);
    postJson(url, a, "{}", 400);
    postJson(url, a, "{\"amount\":1,\"paidOn\":\"" + LocalDate.now().plusDays(3) + "\"}", 400);
    postJson(url, a, "{\"amount\":1,\"kind\":\"GIFT\"}", 400);
  }

  @Test
  void appCanChooseTheIdAndATakenIdGives409() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String jobId = job(a, client(a, "Kowalski"), "1000", "0");
    UUID id = UUID.randomUUID();
    String body = "{\"id\":\"" + id + "\",\"amount\":10}";

    JsonNode created = postJson("/api/v1/jobs/" + jobId + "/payments", a, body, 201);
    postJson("/api/v1/jobs/" + jobId + "/payments", a, body, 409);

    assertThat(created.get("id").asText()).isEqualTo(id.toString());
  }

  @Test
  void toCollectSumsWhatIsOwedAndSkipsCancelledPaidAndDeletedJobsAndOtherTenants()
      throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String kowalski = client(a, "Kowalski");
    String nowak = client(a, "Nowak");
    String paidUp = client(a, "Paid up");

    String j1 = job(a, kowalski, "1000", "0"); // owes 1000 - 300 = 700
    pay(a, j1, "300");
    job(a, kowalski, "200", "0"); // owes 200, same client
    job(a, nowak, "100", "0"); // owes 100, second client
    job(a, paidUp, "500", "500"); // deposit covers everything: owes nothing
    String overpaid = job(a, paidUp, "1000", "0");
    pay(a, overpaid, "1500"); // overpaid: adds 0, not -500
    String cancelled = job(a, nowak, "900", "0");
    postJson(
        "/api/v1/jobs/" + cancelled + "/status",
        a,
        "{\"status\":\"CANCELLED\",\"version\":0}",
        200);
    String deleted = job(a, nowak, "800", "0");
    mockMvc.perform(delete("/api/v1/jobs/" + deleted).with(a)).andExpect(status().isNoContent());
    job(b, client(b, "Client of B"), "5000", "0"); // another tenant's money

    JsonNode result = summary(a);

    assertThat(result.get("toCollect").decimalValue()).isEqualByComparingTo("1000");
    assertThat(result.get("clientsCount").asLong()).isEqualTo(2);
    assertThat(summary(b).get("toCollect").decimalValue()).isEqualByComparingTo("5000");
    assertThat(summary(b).get("clientsCount").asLong()).isEqualTo(1);
  }

  @Test
  void aTradespersonWithNothingOwedGetsZeros() throws Exception {
    JsonNode result = summary(tradesperson(UUID.randomUUID()));

    assertThat(result.get("toCollect").decimalValue()).isEqualByComparingTo("0");
    assertThat(result.get("clientsCount").asLong()).isZero();
  }

  @Test
  void deletingAPaymentPutsItsAmountBackIntoToCollect() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String jobId = job(a, client(a, "Kowalski"), "1000", "0");
    String id = pay(a, jobId, "400").get("id").asText();
    assertThat(summary(a).get("toCollect").decimalValue()).isEqualByComparingTo("600");

    mockMvc.perform(delete("/api/v1/payments/" + id).with(a)).andExpect(status().isNoContent());

    assertThat(summary(a).get("toCollect").decimalValue()).isEqualByComparingTo("1000");
  }

  @Test
  void noTokenGives401AndWorkerGives403() throws Exception {
    mockMvc.perform(get("/api/v1/payments/summary")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            post("/api/v1/jobs/" + UUID.randomUUID() + "/payments")
                .contentType(JSON)
                .content("{\"amount\":1}"))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            get("/api/v1/payments/summary")
                .with(
                    jwt()
                        .jwt(j -> j.subject(UUID.randomUUID().toString()))
                        .authorities(() -> "ROLE_WORKER")))
        .andExpect(status().isForbidden());
  }
}
