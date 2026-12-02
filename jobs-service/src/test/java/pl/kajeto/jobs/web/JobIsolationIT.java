package pl.kajeto.jobs.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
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
 * deletes what belongs to tenant B (and learns nothing: 404), also not through a foreign client.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class JobIsolationIT {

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

  private String client(RequestPostProcessor as, String name, String address) throws Exception {
    String addr = address == null ? "" : ",\"address\":\"" + address + "\"";
    return postJson(
            "/api/v1/clients",
            as,
            "{\"name\":\"" + name + "\",\"phone\":\"600123456\"" + addr + "}",
            201)
        .get("id")
        .asText();
  }

  private JsonNode job(RequestPostProcessor as, String clientId, String title) throws Exception {
    return postJson(
        "/api/v1/jobs", as, "{\"clientId\":\"" + clientId + "\",\"title\":\"" + title + "\"}", 201);
  }

  @Test
  void tradespersonACannotSeeChangeOrDeleteTradespersonBsJob() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String clientOfA = client(a, "Client of A", null);
    String id = job(b, client(b, "Client of B", null), "Job of B").get("id").asText();

    mockMvc.perform(get("/api/v1/jobs/" + id).with(a)).andExpect(status().isNotFound());
    mockMvc
        .perform(
            put("/api/v1/jobs/" + id)
                .with(a)
                .contentType(JSON)
                .content("{\"version\":0,\"clientId\":\"" + clientOfA + "\",\"title\":\"Hacked\"}"))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(
            post("/api/v1/jobs/" + id + "/status")
                .with(a)
                .contentType(JSON)
                .content("{\"status\":\"IN_PROGRESS\",\"version\":0}"))
        .andExpect(status().isNotFound());
    mockMvc.perform(delete("/api/v1/jobs/" + id).with(a)).andExpect(status().isNotFound());
    mockMvc
        .perform(get("/api/v1/jobs").with(a))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(0)));

    // B still has the job, untouched
    mockMvc
        .perform(get("/api/v1/jobs/" + id).with(b))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("Job of B"))
        .andExpect(jsonPath("$.status").value("PLANNED"));
  }

  @Test
  void aJobCannotBeCreatedOrMovedToSomeoneElsesClient() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String clientOfB = client(b, "Client of B", null);
    String ownClient = client(a, "Own client", null);
    String id = job(a, ownClient, "Job of A").get("id").asText();

    postJson("/api/v1/jobs", a, "{\"clientId\":\"" + clientOfB + "\",\"title\":\"Sneaky\"}", 404);
    mockMvc
        .perform(
            put("/api/v1/jobs/" + id)
                .with(a)
                .contentType(JSON)
                .content(
                    "{\"version\":0,\"clientId\":\"" + clientOfB + "\",\"title\":\"Job of A\"}"))
        .andExpect(status().isNotFound());

    mockMvc
        .perform(get("/api/v1/jobs/" + id).with(a))
        .andExpect(jsonPath("$.clientId").value(ownClient));
    Integer sneaky =
        jdbc.queryForObject("select count(*) from job where title = 'Sneaky'", Integer.class);
    assertThat(sneaky).isZero();
  }

  @Test
  void ownerIdAndStatusInTheJsonAreIgnored() throws Exception {
    UUID sub = UUID.randomUUID();
    RequestPostProcessor me = tradesperson(sub);
    String body =
        "{\"clientId\":\""
            + client(me, "Jan", null)
            + "\",\"title\":\"Job\",\"ownerId\":\""
            + UUID.randomUUID()
            + "\",\"status\":\"DONE\"}";

    JsonNode created = postJson("/api/v1/jobs", me, body, 201);

    assertThat(created.get("status").asText()).isEqualTo("PLANNED");
    String owner =
        jdbc.queryForObject(
            "select owner_id::text from job where id = ?::uuid",
            String.class,
            created.get("id").asText());
    assertThat(owner).isEqualTo(sub.toString());
  }

  @Test
  void amountsAreComputedAndTheAddressComesFromTheClient() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    String client = client(me, "Jan", "ul. Długa 5");

    JsonNode created =
        postJson(
            "/api/v1/jobs",
            me,
            "{\"clientId\":\""
                + client
                + "\",\"title\":\"Bathroom\",\"agreedPrice\":6000,\"deposit\":2000}",
            201);

    assertThat(created.get("address").asText()).isEqualTo("ul. Długa 5");
    assertThat(created.get("clientName").asText()).isEqualTo("Jan");
    assertThat(created.get("agreedPrice").decimalValue()).isEqualByComparingTo("6000.00");
    assertThat(created.get("paidTotal").decimalValue()).isEqualByComparingTo("2000.00");
    assertThat(created.get("toPay").decimalValue()).isEqualByComparingTo("4000.00");
    assertThat(created.get("version").asLong()).isZero();
  }

  @Test
  void jobWithoutAPriceOwesNothing() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());

    JsonNode created = job(me, client(me, "Jan", null), "No price yet");

    assertThat(created.get("agreedPrice").decimalValue()).isEqualByComparingTo("0");
    assertThat(created.get("toPay").decimalValue()).isEqualByComparingTo("0");
  }

  @Test
  void businessRulesAreAnswered400WithAClearMessage() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    String client = client(me, "Jan", null);

    JsonNode depositTooHigh =
        postJson(
            "/api/v1/jobs",
            me,
            "{\"clientId\":\"" + client + "\",\"title\":\"J\",\"agreedPrice\":100,\"deposit\":200}",
            400);
    JsonNode datesReversed =
        postJson(
            "/api/v1/jobs",
            me,
            "{\"clientId\":\""
                + client
                + "\",\"title\":\"J\",\"plannedStart\":\"2026-12-10\","
                + "\"plannedEnd\":\"2026-12-09\"}",
            400);

    assertThat(depositTooHigh.get("detail").asText()).contains("deposit");
    assertThat(datesReversed.get("detail").asText()).contains("start");
  }

  @Test
  void statusFollowsTheAllowedTransitionsAndVersionsAdvance() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    JsonNode created = job(me, client(me, "Jan", null), "Bathroom");
    String id = created.get("id").asText();
    String url = "/api/v1/jobs/" + id + "/status";

    // PLANNED -> DONE is not allowed
    mockMvc
        .perform(
            post(url).with(me).contentType(JSON).content("{\"status\":\"DONE\",\"version\":0}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:conflict"));

    // PLANNED -> IN_PROGRESS -> DONE -> IN_PROGRESS (fixes after hand-over)
    mockMvc
        .perform(
            post(url)
                .with(me)
                .contentType(JSON)
                .content("{\"status\":\"IN_PROGRESS\",\"version\":0}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
        .andExpect(jsonPath("$.version").value(1));
    mockMvc
        .perform(
            post(url).with(me).contentType(JSON).content("{\"status\":\"DONE\",\"version\":1}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.version").value(2));
    mockMvc
        .perform(
            post(url)
                .with(me)
                .contentType(JSON)
                .content("{\"status\":\"IN_PROGRESS\",\"version\":2}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
  }

  @Test
  void cancelledJobCanBeRestoredButNotFinished() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    String id = job(me, client(me, "Jan", null), "Bathroom").get("id").asText();
    String url = "/api/v1/jobs/" + id + "/status";

    mockMvc
        .perform(
            post(url)
                .with(me)
                .contentType(JSON)
                .content("{\"status\":\"CANCELLED\",\"version\":0}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(url).with(me).contentType(JSON).content("{\"status\":\"DONE\",\"version\":1}"))
        .andExpect(status().isConflict());
    mockMvc
        .perform(
            post(url).with(me).contentType(JSON).content("{\"status\":\"PLANNED\",\"version\":1}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PLANNED"));
  }

  @Test
  void staleVersionIsRejectedWith409ForEditAndForStatus() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    String client = client(me, "Jan", null);
    String id = job(me, client, "Bathroom").get("id").asText();
    String edit = "{\"version\":%d,\"clientId\":\"" + client + "\",\"title\":\"Bathroom 2\"}";

    mockMvc
        .perform(put("/api/v1/jobs/" + id).with(me).contentType(JSON).content(edit.formatted(0)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.version").value(1))
        .andExpect(jsonPath("$.title").value("Bathroom 2"));
    mockMvc
        .perform(put("/api/v1/jobs/" + id).with(me).contentType(JSON).content(edit.formatted(0)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:version-conflict"));
    mockMvc
        .perform(
            post("/api/v1/jobs/" + id + "/status")
                .with(me)
                .contentType(JSON)
                .content("{\"status\":\"IN_PROGRESS\",\"version\":0}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:version-conflict"));
  }

  @Test
  void editKeepsTheStatusAndCanMoveTheJobToAnotherOwnClient() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    String first = client(me, "First", null);
    String second = client(me, "Second", "ul. Nowa 1");
    String id = job(me, first, "Bathroom").get("id").asText();
    mockMvc
        .perform(
            post("/api/v1/jobs/" + id + "/status")
                .with(me)
                .contentType(JSON)
                .content("{\"status\":\"IN_PROGRESS\",\"version\":0}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            put("/api/v1/jobs/" + id)
                .with(me)
                .contentType(JSON)
                .content("{\"version\":1,\"clientId\":\"" + second + "\",\"title\":\"Bathroom\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
        .andExpect(jsonPath("$.clientName").value("Second"))
        .andExpect(jsonPath("$.address").value("ul. Nowa 1"));
  }

  @Test
  void deletedJobDisappearsFromTheListAndAnswers404ButTheRowStays() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    String id = job(me, client(me, "Jan", null), "To delete").get("id").asText();

    mockMvc.perform(delete("/api/v1/jobs/" + id).with(me)).andExpect(status().isNoContent());

    mockMvc.perform(get("/api/v1/jobs/" + id).with(me)).andExpect(status().isNotFound());
    mockMvc.perform(delete("/api/v1/jobs/" + id).with(me)).andExpect(status().isNotFound());
    mockMvc.perform(get("/api/v1/jobs").with(me)).andExpect(jsonPath("$.content", hasSize(0)));
    Integer stillThere =
        jdbc.queryForObject(
            "select count(*) from job where id = ?::uuid and deleted_at is not null",
            Integer.class,
            id);
    assertThat(stillThere).isEqualTo(1);
  }

  @Test
  void clientWithAJobCannotBeDeletedUntilTheJobIsGone() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    String client = client(me, "Jan", null);
    String jobId = job(me, client, "Bathroom").get("id").asText();

    mockMvc
        .perform(delete("/api/v1/clients/" + client).with(me))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:conflict"));
    mockMvc.perform(get("/api/v1/clients/" + client).with(me)).andExpect(status().isOk());

    mockMvc.perform(delete("/api/v1/jobs/" + jobId).with(me)).andExpect(status().isNoContent());
    mockMvc.perform(delete("/api/v1/clients/" + client).with(me)).andExpect(status().isNoContent());
  }

  @Test
  void anotherTradespersonsJobsDoNotBlockMyClientDeletionAndViceVersa() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String clientOfA = client(a, "Client of A", null);

    // B has jobs, A has none: A's client is free to go
    job(b, client(b, "Client of B", null), "Job of B");

    mockMvc
        .perform(delete("/api/v1/clients/" + clientOfA).with(a))
        .andExpect(status().isNoContent());
  }

  @Test
  void listFiltersByStatusSearchesTitleAndClientNameAndPagesAndSorts() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    String kowalski = client(me, "Jan Kowalski", null);
    String nowak = client(me, "Anna Nowak", null);
    job(me, kowalski, "Bathroom renovation");
    String kitchen = job(me, nowak, "Kitchen").get("id").asText();
    String roof = job(me, nowak, "Roof").get("id").asText();
    mockMvc
        .perform(
            post("/api/v1/jobs/" + roof + "/status")
                .with(me)
                .contentType(JSON)
                .content("{\"status\":\"IN_PROGRESS\",\"version\":0}"))
        .andExpect(status().isOk());
    // someone else's job with similar words must never show up
    RequestPostProcessor other = tradesperson(UUID.randomUUID());
    job(other, client(other, "Jan Kowalski", null), "Bathroom of someone else");

    mockMvc
        .perform(get("/api/v1/jobs?sort=title,asc&size=2").with(me))
        .andExpect(jsonPath("$.content[*].title", contains("Bathroom renovation", "Kitchen")))
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.totalPages").value(2));
    mockMvc
        .perform(get("/api/v1/jobs?sort=title,asc&size=2&page=1").with(me))
        .andExpect(jsonPath("$.content[*].title", contains("Roof")));
    mockMvc
        .perform(get("/api/v1/jobs?status=IN_PROGRESS").with(me))
        .andExpect(jsonPath("$.content[*].id", contains(roof)));
    mockMvc
        .perform(get("/api/v1/jobs?status=PLANNED&sort=title,desc").with(me))
        .andExpect(jsonPath("$.content[*].title", contains("Kitchen", "Bathroom renovation")));
    mockMvc
        .perform(get("/api/v1/jobs?q=BATH").with(me))
        .andExpect(jsonPath("$.content[*].title", contains("Bathroom renovation")));
    mockMvc
        .perform(get("/api/v1/jobs?q=nowak&sort=title,asc").with(me))
        .andExpect(jsonPath("$.content[*].id", contains(kitchen, roof)))
        .andExpect(jsonPath("$.content[0].clientName").value("Anna Nowak"));
    mockMvc
        .perform(get("/api/v1/jobs?q=nowak&status=IN_PROGRESS").with(me))
        .andExpect(jsonPath("$.content[*].id", contains(roof)));
  }

  @Test
  void newestJobComesFirstByDefault() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    String client = client(me, "Jan", null);
    job(me, client, "Older");
    Thread.sleep(5);
    job(me, client, "Newer");

    mockMvc
        .perform(get("/api/v1/jobs").with(me))
        .andExpect(jsonPath("$.content[*].title", contains("Newer", "Older")));
  }

  @Test
  void appCanChooseTheIdAndATakenIdGives409() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    String client = client(me, "Jan", null);
    UUID chosen = UUID.randomUUID();
    String body =
        "{\"id\":\"" + chosen + "\",\"clientId\":\"" + client + "\",\"title\":\"Bathroom\"}";

    JsonNode first = postJson("/api/v1/jobs", me, body, 201);
    JsonNode second = postJson("/api/v1/jobs", me, body, 409);

    assertThat(first.get("id").asText()).isEqualTo(chosen.toString());
    assertThat(second.get("type").asText()).isEqualTo("urn:kajeto:problem:conflict");
  }

  @Test
  void noTokenGives401WorkerGives403AndBadInputGives400WithFieldList() throws Exception {
    mockMvc.perform(get("/api/v1/jobs")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            get("/api/v1/jobs")
                .with(
                    jwt()
                        .jwt(j -> j.subject(UUID.randomUUID().toString()))
                        .authorities(() -> "ROLE_WORKER")))
        .andExpect(status().isForbidden());

    JsonNode problem =
        postJson("/api/v1/jobs", tradesperson(UUID.randomUUID()), "{\"title\":\"\"}", 400);
    assertThat(problem.get("errors").findValuesAsText("field")).contains("clientId", "title");
  }

  @Test
  void pageSizeIsCappedAndForeignSortFieldsAreRejected() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());

    mockMvc
        .perform(get("/api/v1/jobs?size=100000").with(me))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.size").value(100));
    mockMvc.perform(get("/api/v1/jobs?sort=ownerId").with(me)).andExpect(status().isBadRequest());
    mockMvc
        .perform(get("/api/v1/jobs?sort=client.name").with(me))
        .andExpect(status().isBadRequest());
    mockMvc.perform(get("/api/v1/jobs?status=NEW").with(me)).andExpect(status().isBadRequest());
  }

  @Test
  void pingStillWorksForAnOwner() throws Exception {
    UUID sub = UUID.randomUUID();

    mockMvc
        .perform(get("/api/v1/jobs/ping").with(tradesperson(sub)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subject").value(sub.toString()));
  }
}
