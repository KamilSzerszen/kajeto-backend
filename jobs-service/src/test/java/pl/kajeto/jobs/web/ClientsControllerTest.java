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
import pl.kajeto.jobs.domain.InvalidRequestException;
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.service.ClientService;

@WebMvcTest(ClientsController.class)
@Import({SecurityConfig.class, ClientMapperImpl.class})
class ClientsControllerTest {

  private static final UUID OWNER = UUID.randomUUID();
  private static final String BODY =
      "{\"name\":\"Jan Kowalski\",\"phone\":\"600 123 456\",\"email\":\"jan@example.com\"}";

  @Autowired private MockMvc mockMvc;

  @MockitoBean private ClientService service;
  @MockitoBean private JwtDecoder jwtDecoder;

  private static RequestPostProcessor owner() {
    return jwt().jwt(j -> j.subject(OWNER.toString())).authorities(() -> "ROLE_OWNER");
  }

  private static Client client() {
    Client client =
        new Client(
            UUID.randomUUID(),
            new TenantId(OWNER),
            new ClientData("Jan Kowalski", "600123456", "jan@example.com", null, null));
    ReflectionTestUtils.setField(client, "version", 0L);
    return client;
  }

  @Test
  void withoutTokenReturns401() throws Exception {
    mockMvc
        .perform(get("/api/v1/clients"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
  }

  @Test
  void workerRoleReturns403() throws Exception {
    mockMvc
        .perform(
            get("/api/v1/clients")
                .with(jwt().jwt(j -> j.subject(OWNER.toString())).authorities(() -> "ROLE_WORKER")))
        .andExpect(status().isForbidden());
  }

  @Test
  void createReturns201WithLocationAndNormalizedPhone() throws Exception {
    Client created = client();
    when(service.create(any(), any())).thenReturn(created);

    mockMvc
        .perform(
            post("/api/v1/clients")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
        .andExpect(status().isCreated())
        .andExpect(
            header().string("Location", "http://localhost/api/v1/clients/" + created.getId()))
        .andExpect(jsonPath("$.id").value(created.getId().toString()))
        .andExpect(jsonPath("$.version").value(0))
        .andExpect(jsonPath("$.phone").value("+48600123456"));

    ArgumentCaptor<ClientData> data = ArgumentCaptor.forClass(ClientData.class);
    verify(service).create(eq(null), data.capture());
    org.assertj.core.api.Assertions.assertThat(data.getValue().phone()).isEqualTo("+48600123456");
  }

  @Test
  void ownerIdInTheBodyIsIgnored() throws Exception {
    when(service.create(any(), any())).thenReturn(client());
    String body =
        "{\"name\":\"Jan\",\"phone\":\"600123456\",\"ownerId\":\"" + UUID.randomUUID() + "\"}";

    mockMvc
        .perform(
            post("/api/v1/clients")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isCreated());
  }

  @Test
  void invalidBodyReturns400WithFieldList() throws Exception {
    String body = "{\"name\":\"\",\"phone\":\"48600123456\",\"email\":\"not-an-email\"}";

    mockMvc
        .perform(
            post("/api/v1/clients")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:validation"))
        .andExpect(
            jsonPath("$.errors[*].field")
                .value(org.hamcrest.Matchers.containsInAnyOrder("name", "phone", "email")));
  }

  @Test
  void getReturnsTheClient() throws Exception {
    Client client = client();
    when(service.get(client.getId())).thenReturn(client);

    mockMvc
        .perform(get("/api/v1/clients/" + client.getId()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Jan Kowalski"))
        .andExpect(jsonPath("$.ownerId").doesNotExist());
  }

  @Test
  void unknownClientReturns404ProblemDetails() throws Exception {
    UUID id = UUID.randomUUID();
    when(service.get(id)).thenThrow(new ResourceNotFoundException("Client not found"));

    mockMvc
        .perform(get("/api/v1/clients/" + id).with(owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:not-found"));
  }

  @Test
  void putWithoutVersionReturns400() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/clients/" + UUID.randomUUID())
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("version"));
  }

  @Test
  void putWithStaleVersionReturns409() throws Exception {
    UUID id = UUID.randomUUID();
    when(service.update(eq(id), eq(0L), any()))
        .thenThrow(new ObjectOptimisticLockingFailureException(Client.class, id));

    mockMvc
        .perform(
            put("/api/v1/clients/" + id)
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"name\":\"Jan\",\"phone\":\"600123456\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:version-conflict"));
  }

  @Test
  void deleteReturns204() throws Exception {
    UUID id = UUID.randomUUID();

    mockMvc
        .perform(delete("/api/v1/clients/" + id).with(owner()))
        .andExpect(status().isNoContent());

    verify(service).delete(id);
  }

  @Test
  void listPassesQueryAndPagingAndReturnsAStablePageShape() throws Exception {
    when(service.search(eq("kow"), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(client()), PageRequest.of(1, 5), 6));

    mockMvc
        .perform(get("/api/v1/clients?q=kow&page=1&size=5&sort=name,desc").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.size").value(5))
        .andExpect(jsonPath("$.totalElements").value(6))
        .andExpect(jsonPath("$.totalPages").value(2));

    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
    verify(service).search(eq("kow"), pageable.capture());
    org.assertj.core.api.Assertions.assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
    org.assertj.core.api.Assertions.assertThat(
            pageable.getValue().getSort().getOrderFor("name").isDescending())
        .isTrue();
  }

  @Test
  void forbiddenSortFieldReturns400() throws Exception {
    when(service.search(any(), any(Pageable.class)))
        .thenThrow(new InvalidRequestException("Cannot sort by 'ownerId'"));

    mockMvc
        .perform(get("/api/v1/clients?sort=ownerId").with(owner()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:validation"));
  }
}
