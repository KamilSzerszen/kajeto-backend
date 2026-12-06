package pl.kajeto.jobs.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.io.ClassPathResource;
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
 * Deleting a job takes its payments and shopping items with it (soft delete), touches nothing of
 * anybody else's, and the V6 migration cleans up what older deletions left behind.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class JobDeleteCascadeIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

  private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

  @MockitoBean private JwtDecoder jwtDecoder;

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private JdbcTemplate jdbc;

  private static RequestPostProcessor tradesperson(UUID sub) {
    return jwt().jwt(j -> j.subject(sub.toString())).authorities(() -> "ROLE_OWNER");
  }

  private JsonNode postJson(String url, RequestPostProcessor as, String body) throws Exception {
    String response =
        mockMvc
            .perform(post(url).with(as).contentType(JSON).content(body))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return objectMapper.readTree(response);
  }

  private JsonNode getJson(String url, RequestPostProcessor as) throws Exception {
    return objectMapper.readTree(
        mockMvc
            .perform(get(url).with(as))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString());
  }

  private String job(RequestPostProcessor as, String price) throws Exception {
    String clientId =
        postJson("/api/v1/clients", as, "{\"name\":\"Kowalski\",\"phone\":\"600123456\"}")
            .get("id")
            .asText();
    return postJson(
            "/api/v1/jobs",
            as,
            "{\"clientId\":\"" + clientId + "\",\"title\":\"Job\",\"agreedPrice\":" + price + "}")
        .get("id")
        .asText();
  }

  private String pay(RequestPostProcessor as, String jobId, String amount) throws Exception {
    return postJson("/api/v1/jobs/" + jobId + "/payments", as, "{\"amount\":" + amount + "}")
        .get("id")
        .asText();
  }

  private String item(RequestPostProcessor as, String jobId, String name) throws Exception {
    String jobPart = jobId == null ? "" : ",\"jobId\":\"" + jobId + "\"";
    return postJson("/api/v1/shopping-items", as, "{\"name\":\"" + name + "\"" + jobPart + "}")
        .get("id")
        .asText();
  }

  private long deletedRows(String table, String id) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE id = ?::uuid AND deleted_at IS NOT NULL",
        Long.class,
        id);
  }

  @Test
  void deletingAJobSoftDeletesItsPaymentsAndItemsButNotOtherJobsOrOtherTenants() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String gone = job(a, "1000");
    String stays = job(a, "500");
    String goneApayment = pay(a, gone, "100");
    String goneAitem = item(a, gone, "Glue");
    String staysApayment = pay(a, stays, "50");
    String staysAitem = item(a, stays, "Screws");
    String looseItem = item(a, null, "Tape (no job)");
    String jobOfB = job(b, "700");
    String bPayment = pay(b, jobOfB, "70");
    String bItem = item(b, jobOfB, "B's glue");
    Long versionBefore =
        jdbc.queryForObject(
            "SELECT version FROM payment WHERE id = ?::uuid", Long.class, goneApayment);

    mockMvc.perform(delete("/api/v1/jobs/" + gone).with(a)).andExpect(status().isNoContent());

    assertThat(deletedRows("payment", goneApayment)).isEqualTo(1);
    assertThat(deletedRows("shopping_item", goneAitem)).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT version FROM payment WHERE id = ?::uuid", Long.class, goneApayment))
        .isEqualTo(versionBefore + 1);
    mockMvc
        .perform(get("/api/v1/payments/" + goneApayment).with(a))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get("/api/v1/shopping-items/" + goneAitem).with(a))
        .andExpect(status().isNotFound());
    // the "in the shop" list and "To collect" show only what is left
    JsonNode open = getJson("/api/v1/shopping-items", a);
    assertThat(open.get("content")).hasSize(2);
    assertThat(getJson("/api/v1/payments/summary", a).get("toCollect").decimalValue())
        .isEqualByComparingTo("450");
    // everything else is untouched
    assertThat(deletedRows("payment", staysApayment)).isZero();
    assertThat(deletedRows("shopping_item", staysAitem)).isZero();
    assertThat(deletedRows("shopping_item", looseItem)).isZero();
    assertThat(deletedRows("payment", bPayment)).isZero();
    assertThat(deletedRows("shopping_item", bItem)).isZero();
    mockMvc
        .perform(get("/api/v1/jobs/" + jobOfB + "/payments").with(b))
        .andExpect(jsonPath("$", hasSize(1)));
    mockMvc
        .perform(get("/api/v1/jobs/" + jobOfB + "/shopping-items").with(b))
        .andExpect(jsonPath("$", hasSize(1)));
  }

  @Test
  void aForeignJobCannotBeDeletedAndNothingOfItDisappears() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String jobOfB = job(b, "700");
    String payment = pay(b, jobOfB, "70");
    String item = item(b, jobOfB, "B's glue");

    mockMvc.perform(delete("/api/v1/jobs/" + jobOfB).with(a)).andExpect(status().isNotFound());

    assertThat(deletedRows("payment", payment)).isZero();
    assertThat(deletedRows("shopping_item", item)).isZero();
  }

  @Test
  void migrationV6CleansUpRowsLeftByJobsDeletedBeforeTheCascade() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String jobId = job(a, "1000");
    String payment = pay(a, jobId, "100");
    String item = item(a, jobId, "Glue");
    String liveJob = job(a, "300");
    String livePayment = pay(a, liveJob, "30");
    // an old-style deletion: only the job row was marked
    jdbc.update("UPDATE job SET deleted_at = now() WHERE id = ?::uuid", jobId);
    assertThat(deletedRows("payment", payment)).isZero();

    String sql =
        new String(
            new ClassPathResource("db/migration/V6__cascade_deleted_jobs.sql")
                .getInputStream()
                .readAllBytes(),
            StandardCharsets.UTF_8);
    jdbc.execute(sql);

    assertThat(deletedRows("payment", payment)).isEqualTo(1);
    assertThat(deletedRows("shopping_item", item)).isEqualTo(1);
    assertThat(deletedRows("payment", livePayment)).isZero();
  }
}
