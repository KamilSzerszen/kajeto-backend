package pl.kajeto.jobs.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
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
 * The whole stack against PostgreSQL, with two tradespeople: tenant A never sees, changes, ticks
 * off or deletes the shopping items of tenant B, and cannot attach an item to B's job.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ShoppingIsolationIT {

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

  private String job(RequestPostProcessor as) throws Exception {
    String clientId =
        postJson("/api/v1/clients", as, "{\"name\":\"Kowalski\",\"phone\":\"600123456\"}", 201)
            .get("id")
            .asText();
    return postJson(
            "/api/v1/jobs", as, "{\"clientId\":\"" + clientId + "\",\"title\":\"Job\"}", 201)
        .get("id")
        .asText();
  }

  private JsonNode item(RequestPostProcessor as, String name, String store, String jobId)
      throws Exception {
    String storePart = store == null ? "" : ",\"store\":\"" + store + "\"";
    String jobPart = jobId == null ? "" : ",\"jobId\":\"" + jobId + "\"";
    return postJson(
        "/api/v1/shopping-items",
        as,
        "{\"name\":\"" + name + "\"" + storePart + jobPart + "}",
        201);
  }

  private List<String> names(JsonNode page) {
    List<String> result = new ArrayList<>();
    page.get("content").forEach(n -> result.add(n.get("name").asText()));
    return result;
  }

  @Test
  void tradespersonACannotSeeChangeTickOffOrDeleteBsItem() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String id = item(b, "Glue of B", "Obi", null).get("id").asText();
    String url = "/api/v1/shopping-items/" + id;

    mockMvc.perform(get(url).with(a)).andExpect(status().isNotFound());
    mockMvc
        .perform(put(url).with(a).contentType(JSON).content("{\"version\":0,\"name\":\"Hacked\"}"))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(patch(url).with(a).contentType(JSON).content("{\"bought\":true,\"version\":0}"))
        .andExpect(status().isNotFound());
    mockMvc.perform(delete(url).with(a)).andExpect(status().isNotFound());
    mockMvc
        .perform(get("/api/v1/shopping-items").with(a))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(0)));

    // B still has the item, untouched
    mockMvc
        .perform(get(url).with(b))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Glue of B"))
        .andExpect(jsonPath("$.bought").value(false));
  }

  @Test
  void anItemCannotBeCreatedOrMovedToSomeoneElsesJobNorListedFromIt() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String jobOfB = job(b);
    item(b, "Tiles", "Obi", jobOfB);
    String own = item(a, "Own", null, null).get("id").asText();

    postJson(
        "/api/v1/shopping-items", a, "{\"name\":\"Sneaky\",\"jobId\":\"" + jobOfB + "\"}", 404);
    mockMvc
        .perform(
            put("/api/v1/shopping-items/" + own)
                .with(a)
                .contentType(JSON)
                .content("{\"version\":0,\"name\":\"Own\",\"jobId\":\"" + jobOfB + "\"}"))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get("/api/v1/jobs/" + jobOfB + "/shopping-items").with(a))
        .andExpect(status().isNotFound());

    mockMvc
        .perform(get("/api/v1/shopping-items/" + own).with(a))
        .andExpect(jsonPath("$.jobId").doesNotExist());
    mockMvc
        .perform(get("/api/v1/jobs/" + jobOfB + "/shopping-items").with(b))
        .andExpect(jsonPath("$", hasSize(1)));
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM shopping_item WHERE job_id = ?::uuid", Long.class, jobOfB))
        .isEqualTo(1);
  }

  @Test
  void ownerAndBoughtInTheJsonAreIgnored() throws Exception {
    UUID me = UUID.randomUUID();
    RequestPostProcessor a = tradesperson(me);

    JsonNode created =
        postJson(
            "/api/v1/shopping-items",
            a,
            "{\"name\":\"Glue\",\"bought\":true,\"ownerId\":\"" + UUID.randomUUID() + "\"}",
            201);

    assertThat(created.get("bought").asBoolean()).isFalse();
    assertThat(
            jdbc.queryForObject(
                "SELECT owner_id::text FROM shopping_item WHERE id = ?::uuid",
                String.class,
                created.get("id").asText()))
        .isEqualTo(me.toString());
  }

  @Test
  void theOpenListShowsOnlyMyUnboughtItemsFilteredByStoreAndNeverB() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String jobId = job(a);
    item(a, "Adhesive", "Castorama", jobId);
    item(a, "Grout", "castorama", null);
    item(a, "Screws", "Obi", jobId);
    item(a, "Tape", null, null);
    String bought = item(a, "Bought already", "Castorama", jobId).get("id").asText();
    String deleted = item(a, "Deleted", "Castorama", null).get("id").asText();
    item(b, "Secret of B", "Castorama", null);
    mockMvc
        .perform(
            patch("/api/v1/shopping-items/" + bought)
                .with(a)
                .contentType(JSON)
                .content("{\"bought\":true,\"version\":0}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.bought").value(true))
        .andExpect(jsonPath("$.version").value(1));
    mockMvc.perform(delete("/api/v1/shopping-items/" + deleted).with(a));

    assertThat(names(getJson("/api/v1/shopping-items", a)))
        .containsExactlyInAnyOrder("Adhesive", "Grout", "Screws", "Tape");
    assertThat(names(getJson("/api/v1/shopping-items?store=CASTORAMA", a)))
        .containsExactlyInAnyOrder("Adhesive", "Grout");
    assertThat(names(getJson("/api/v1/shopping-items?store=Leroy", a))).isEmpty();
    assertThat(names(getJson("/api/v1/shopping-items?store=Castorama", b)))
        .containsExactly("Secret of B");
  }

  @Test
  void theJobListShowsNotBoughtFirstAndTickingOffCanBeUndone() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String jobId = job(a);
    String first = item(a, "First", null, jobId).get("id").asText();
    item(a, "Second", null, jobId);

    mockMvc
        .perform(
            patch("/api/v1/shopping-items/" + first)
                .with(a)
                .contentType(JSON)
                .content("{\"bought\":true,\"version\":0}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(get("/api/v1/jobs/" + jobId + "/shopping-items").with(a))
        .andExpect(jsonPath("$[0].name").value("Second"))
        .andExpect(jsonPath("$[1].name").value("First"))
        .andExpect(jsonPath("$[1].bought").value(true));

    mockMvc
        .perform(
            patch("/api/v1/shopping-items/" + first)
                .with(a)
                .contentType(JSON)
                .content("{\"bought\":false,\"version\":1}"))
        .andExpect(jsonPath("$.bought").value(false));
    assertThat(names(getJson("/api/v1/shopping-items", a)))
        .containsExactlyInAnyOrder("First", "Second");
  }

  @Test
  void staleVersionGives409ForPutAndPatch() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String id = item(a, "Glue", null, null).get("id").asText();
    String url = "/api/v1/shopping-items/" + id;
    mockMvc
        .perform(patch(url).with(a).contentType(JSON).content("{\"bought\":true,\"version\":0}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(patch(url).with(a).contentType(JSON).content("{\"bought\":false,\"version\":0}"))
        .andExpect(status().isConflict());
    mockMvc
        .perform(put(url).with(a).contentType(JSON).content("{\"version\":0,\"name\":\"X\"}"))
        .andExpect(status().isConflict());
  }

  @Test
  void deletedItemDisappearsButTheRowStays() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String jobId = job(a);
    String id = item(a, "Glue", "Obi", jobId).get("id").asText();

    mockMvc
        .perform(delete("/api/v1/shopping-items/" + id).with(a))
        .andExpect(status().isNoContent());

    mockMvc.perform(get("/api/v1/shopping-items/" + id).with(a)).andExpect(status().isNotFound());
    mockMvc
        .perform(get("/api/v1/jobs/" + jobId + "/shopping-items").with(a))
        .andExpect(jsonPath("$", hasSize(0)));
    assertThat(names(getJson("/api/v1/shopping-items", a))).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM shopping_item WHERE id = ?::uuid AND deleted_at IS NOT NULL",
                Long.class,
                id))
        .isEqualTo(1);
  }

  @Test
  void putReplacesTheFieldsAndMovesTheItemBetweenOwnJobs() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    String job1 = job(a);
    String job2 = job(a);
    String id = item(a, "Glue", "Obi", job1).get("id").asText();

    mockMvc
        .perform(
            put("/api/v1/shopping-items/" + id)
                .with(a)
                .contentType(JSON)
                .content(
                    "{\"version\":0,\"name\":\"Glue XL\",\"quantity\":2.5,\"unit\":\"kg\","
                        + "\"jobId\":\""
                        + job2
                        + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Glue XL"))
        .andExpect(jsonPath("$.quantity").value(2.5))
        .andExpect(jsonPath("$.store").doesNotExist())
        .andExpect(jsonPath("$.jobId").value(job2))
        .andExpect(jsonPath("$.version").value(1));
    mockMvc
        .perform(get("/api/v1/jobs/" + job1 + "/shopping-items").with(a))
        .andExpect(jsonPath("$", hasSize(0)));
  }

  @Test
  void pagingAndSortingWorkAndForeignSortFieldsAreRejected() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    for (String n : List.of("C", "A", "B")) {
      item(a, n, "Obi", null);
    }

    JsonNode page = getJson("/api/v1/shopping-items?size=2&sort=name,asc", a);
    assertThat(names(page)).containsExactly("A", "B");
    assertThat(page.get("totalElements").asLong()).isEqualTo(3);
    assertThat(names(getJson("/api/v1/shopping-items?size=2&page=1&sort=name,asc", a)))
        .containsExactly("C");
    mockMvc
        .perform(get("/api/v1/shopping-items?sort=ownerId").with(a))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(get("/api/v1/shopping-items?size=500").with(a))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.size").value(100));
  }

  @Test
  void appCanChooseTheIdAndATakenIdGives409() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    UUID id = UUID.randomUUID();
    String body = "{\"id\":\"" + id + "\",\"name\":\"Glue\"}";

    JsonNode created = postJson("/api/v1/shopping-items", a, body, 201);
    postJson("/api/v1/shopping-items", a, body, 409);

    assertThat(created.get("id").asText()).isEqualTo(id.toString());
  }

  @Test
  void badInputGives400() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());

    postJson("/api/v1/shopping-items", a, "{}", 400);
    postJson("/api/v1/shopping-items", a, "{\"name\":\" \"}", 400);
    postJson("/api/v1/shopping-items", a, "{\"name\":\"x\",\"quantity\":0}", 400);
    postJson("/api/v1/shopping-items", a, "{\"name\":\"x\",\"quantity\":1.2345}", 400);
  }

  @Test
  void noTokenGives401AndWorkerGives403() throws Exception {
    mockMvc.perform(get("/api/v1/shopping-items")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(post("/api/v1/shopping-items").contentType(JSON).content("{\"name\":\"x\"}"))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            get("/api/v1/shopping-items")
                .with(
                    jwt()
                        .jwt(j -> j.subject(UUID.randomUUID().toString()))
                        .authorities(() -> "ROLE_WORKER")))
        .andExpect(status().isForbidden());
  }
}
