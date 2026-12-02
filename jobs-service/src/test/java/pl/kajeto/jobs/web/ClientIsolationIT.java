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
 * The whole stack against PostgreSQL, with two tradespeople. The core promise of the product:
 * tenant A never sees, changes or deletes what belongs to tenant B (and learns nothing: 404).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ClientIsolationIT {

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

  private JsonNode create(RequestPostProcessor as, String name, String phone) throws Exception {
    String body = "{\"name\":\"" + name + "\",\"phone\":\"" + phone + "\"}";
    String response =
        mockMvc
            .perform(post("/api/v1/clients").with(as).contentType(JSON).content(body))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return objectMapper.readTree(response);
  }

  @Test
  void tradespersonACannotSeeChangeOrDeleteTradespersonBsClient() throws Exception {
    RequestPostProcessor a = tradesperson(UUID.randomUUID());
    RequestPostProcessor b = tradesperson(UUID.randomUUID());
    String id = create(b, "Client of B", "600111222").get("id").asText();

    mockMvc.perform(get("/api/v1/clients/" + id).with(a)).andExpect(status().isNotFound());
    mockMvc
        .perform(
            put("/api/v1/clients/" + id)
                .with(a)
                .contentType(JSON)
                .content("{\"version\":0,\"name\":\"Hacked\",\"phone\":\"600111222\"}"))
        .andExpect(status().isNotFound());
    mockMvc.perform(delete("/api/v1/clients/" + id).with(a)).andExpect(status().isNotFound());
    mockMvc
        .perform(get("/api/v1/clients").with(a))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(0)));

    // B still has the client, untouched
    mockMvc
        .perform(get("/api/v1/clients/" + id).with(b))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Client of B"));
  }

  @Test
  void ownerIdInTheJsonIsIgnoredAndTheOwnerIsTheTokensSub() throws Exception {
    UUID sub = UUID.randomUUID();
    UUID forged = UUID.randomUUID();
    String body = "{\"name\":\"Jan\",\"phone\":\"600123456\",\"ownerId\":\"" + forged + "\"}";

    String id =
        objectMapper
            .readTree(
                mockMvc
                    .perform(
                        post("/api/v1/clients")
                            .with(tradesperson(sub))
                            .contentType(JSON)
                            .content(body))
                    .andExpect(status().isCreated())
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .get("id")
            .asText();

    String owner =
        jdbc.queryForObject(
            "select owner_id::text from client where id = ?::uuid", String.class, id);
    assertThat(owner).isEqualTo(sub.toString());
  }

  @Test
  void staleVersionIsRejectedWith409AndCurrentVersionWorks() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    JsonNode created = create(me, "Jan", "600123456");
    String id = created.get("id").asText();

    String edit = "{\"version\":%d,\"name\":\"Jan Nowak\",\"phone\":\"+48 600 123 456\"}";
    mockMvc
        .perform(put("/api/v1/clients/" + id).with(me).contentType(JSON).content(edit.formatted(0)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.version").value(1))
        .andExpect(jsonPath("$.name").value("Jan Nowak"));

    mockMvc
        .perform(put("/api/v1/clients/" + id).with(me).contentType(JSON).content(edit.formatted(0)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:version-conflict"));
  }

  @Test
  void deletedClientDisappearsFromTheListAndAnswers404ButTheRowStays() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    String id = create(me, "To delete", "600123456").get("id").asText();

    mockMvc.perform(delete("/api/v1/clients/" + id).with(me)).andExpect(status().isNoContent());

    mockMvc.perform(get("/api/v1/clients/" + id).with(me)).andExpect(status().isNotFound());
    mockMvc.perform(delete("/api/v1/clients/" + id).with(me)).andExpect(status().isNotFound());
    mockMvc.perform(get("/api/v1/clients").with(me)).andExpect(jsonPath("$.content", hasSize(0)));
    Integer stillThere =
        jdbc.queryForObject(
            "select count(*) from client where id = ?::uuid and deleted_at is not null",
            Integer.class,
            id);
    assertThat(stillThere).isEqualTo(1);
  }

  @Test
  void searchPagingAndSortingWorkWithinTheOwnersClients() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    create(me, "Anna Nowak", "600111222");
    create(me, "Jan Kowalski", "700333444");
    create(me, "Zofia Kowalska", "500999888");
    create(tradesperson(UUID.randomUUID()), "Kowalczyk of someone else", "600111222");

    mockMvc
        .perform(get("/api/v1/clients?size=2&sort=name,asc").with(me))
        .andExpect(jsonPath("$.content[*].name", contains("Anna Nowak", "Jan Kowalski")))
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.totalPages").value(2));
    mockMvc
        .perform(get("/api/v1/clients?size=2&page=1&sort=name,asc").with(me))
        .andExpect(jsonPath("$.content[*].name", contains("Zofia Kowalska")));
    mockMvc
        .perform(get("/api/v1/clients?q=KOWAL&sort=name,desc").with(me))
        .andExpect(jsonPath("$.content[*].name", contains("Zofia Kowalska", "Jan Kowalski")));
    mockMvc
        .perform(get("/api/v1/clients?q=600 111").with(me))
        .andExpect(jsonPath("$.content[*].name", contains("Anna Nowak")));
  }

  @Test
  void clientCanChooseTheIdAndATakenIdGives409() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());
    UUID chosen = UUID.randomUUID();
    String body = "{\"id\":\"" + chosen + "\",\"name\":\"Jan\",\"phone\":\"600123456\"}";

    mockMvc
        .perform(post("/api/v1/clients").with(me).contentType(JSON).content(body))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(chosen.toString()));
    mockMvc
        .perform(post("/api/v1/clients").with(me).contentType(JSON).content(body))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:conflict"));
  }

  @Test
  void noTokenGives401AndBadInputGives400WithFieldList() throws Exception {
    mockMvc.perform(get("/api/v1/clients")).andExpect(status().isUnauthorized());

    mockMvc
        .perform(
            post("/api/v1/clients")
                .with(tradesperson(UUID.randomUUID()))
                .contentType(JSON)
                .content("{\"name\":\"\",\"phone\":\"123\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field=='name')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field=='phone')]").exists());
  }

  @Test
  void pageSizeIsCappedAndForeignSortFieldsAreRejected() throws Exception {
    RequestPostProcessor me = tradesperson(UUID.randomUUID());

    mockMvc
        .perform(get("/api/v1/clients?size=100000").with(me))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.size").value(100));
    mockMvc
        .perform(get("/api/v1/clients?sort=ownerId").with(me))
        .andExpect(status().isBadRequest());
  }
}
