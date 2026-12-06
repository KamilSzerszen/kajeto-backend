package pl.kajeto.jobs.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import pl.kajeto.jobs.config.SecurityConfig;
import pl.kajeto.jobs.domain.ConflictException;
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.ShoppingItem;
import pl.kajeto.jobs.domain.ShoppingItemData;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.service.ShoppingItemService;

@WebMvcTest(ShoppingItemsController.class)
@Import({SecurityConfig.class, ShoppingItemMapperImpl.class})
class ShoppingItemsControllerTest {

  private static final UUID OWNER = UUID.randomUUID();
  private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

  @Autowired private MockMvc mockMvc;

  @MockitoBean private ShoppingItemService service;
  @MockitoBean private JwtDecoder jwtDecoder;

  private static RequestPostProcessor owner() {
    return jwt().jwt(j -> j.subject(OWNER.toString())).authorities(() -> "ROLE_OWNER");
  }

  private static ShoppingItem item() {
    return new ShoppingItem(
        UUID.randomUUID(),
        new TenantId(OWNER),
        null,
        new ShoppingItemData("Glue", new BigDecimal("2.5"), "kg", "Obi"));
  }

  @Test
  void createReturns201WithLocationAndBody() throws Exception {
    ShoppingItem created = item();
    when(service.create(any(), isNull(), any())).thenReturn(created);

    mockMvc
        .perform(
            post("/api/v1/shopping-items")
                .with(owner())
                .contentType(JSON)
                .content("{\"name\":\"Glue\",\"quantity\":2.5,\"unit\":\"kg\",\"store\":\"Obi\"}"))
        .andExpect(status().isCreated())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                .string("Location", org.hamcrest.Matchers.endsWith("/" + created.getId())))
        .andExpect(jsonPath("$.name").value("Glue"))
        .andExpect(jsonPath("$.bought").value(false))
        .andExpect(jsonPath("$.jobId").doesNotExist());
  }

  @Test
  void invalidBodiesGive400() throws Exception {
    for (String body :
        List.of(
            "{}",
            "{\"name\":\" \"}",
            "{\"name\":\"x\",\"quantity\":0}",
            "{\"name\":\"x\",\"quantity\":-1}")) {
      mockMvc
          .perform(post("/api/v1/shopping-items").with(owner()).contentType(JSON).content(body))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.type").value("urn:kajeto:problem:validation"));
    }
  }

  @Test
  void listsGetAndOpenSearch() throws Exception {
    ShoppingItem item = item();
    UUID jobId = UUID.randomUUID();
    when(service.listForJob(jobId)).thenReturn(List.of(item));
    when(service.get(item.getId())).thenReturn(item);
    when(service.searchOpen(eq("Obi"), any())).thenReturn(new PageImpl<>(List.of(item)));

    mockMvc
        .perform(get("/api/v1/jobs/" + jobId + "/shopping-items").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].store").value("Obi"));
    mockMvc
        .perform(get("/api/v1/shopping-items/" + item.getId()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.unit").value("kg"));
    mockMvc
        .perform(get("/api/v1/shopping-items?store=Obi").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].name").value("Glue"));
  }

  @Test
  void updatePatchAndDeleteGoThroughTheService() throws Exception {
    ShoppingItem item = item();
    when(service.update(eq(item.getId()), eq(0L), isNull(), any())).thenReturn(item);
    when(service.setBought(item.getId(), 0L, true)).thenReturn(item);

    mockMvc
        .perform(
            put("/api/v1/shopping-items/" + item.getId())
                .with(owner())
                .contentType(JSON)
                .content("{\"version\":0,\"name\":\"Glue\"}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            patch("/api/v1/shopping-items/" + item.getId())
                .with(owner())
                .contentType(JSON)
                .content("{\"bought\":true,\"version\":0}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(delete("/api/v1/shopping-items/" + item.getId()).with(owner()))
        .andExpect(status().isNoContent());

    verify(service).delete(item.getId());
  }

  @Test
  void patchWithoutTheFlagOrVersionGives400() throws Exception {
    mockMvc
        .perform(
            patch("/api/v1/shopping-items/" + UUID.randomUUID())
                .with(owner())
                .contentType(JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[*].field").isArray());
  }

  @Test
  void notFoundAndConflictAreProblemDetails() throws Exception {
    UUID id = UUID.randomUUID();
    when(service.get(id)).thenThrow(new ResourceNotFoundException("Shopping item not found"));
    when(service.create(any(), any(), any())).thenThrow(new ConflictException("taken"));

    mockMvc
        .perform(get("/api/v1/shopping-items/" + id).with(owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:kajeto:problem:not-found"));
    mockMvc
        .perform(
            post("/api/v1/shopping-items")
                .with(owner())
                .contentType(JSON)
                .content("{\"name\":\"x\"}"))
        .andExpect(status().isConflict());
  }

  @Test
  void withoutTokenGives401AndWorkerRoleGives403() throws Exception {
    mockMvc.perform(get("/api/v1/shopping-items")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            post("/api/v1/shopping-items")
                .with(jwt().jwt(j -> j.subject(OWNER.toString())).authorities(() -> "ROLE_WORKER"))
                .contentType(JSON)
                .content("{\"name\":\"x\"}"))
        .andExpect(status().isForbidden());
  }
}
