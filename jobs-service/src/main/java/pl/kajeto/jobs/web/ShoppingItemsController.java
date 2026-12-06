package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import pl.kajeto.jobs.service.ShoppingItemService;

/** HTTP only: translates requests into {@link ShoppingItemService} calls and back. */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasRole('OWNER')")
@SecurityRequirement(name = "bearer-jwt")
@Tag(
    name = "Shopping lists",
    description = "Shopping items of the logged-in tradesperson. Others' data answers 404.")
public class ShoppingItemsController {

  private final ShoppingItemService service;
  private final ShoppingItemMapper mapper;

  public ShoppingItemsController(ShoppingItemService service, ShoppingItemMapper mapper) {
    this.service = service;
    this.mapper = mapper;
  }

  @PostMapping("/shopping-items")
  @Operation(
      summary = "Add an item",
      description =
          "The jobId is optional; if given the job must be yours (404 otherwise). A new item is"
              + " not bought. 409 if the optional id is already taken.")
  public ResponseEntity<ShoppingItemResponse> create(
      @Valid @RequestBody ShoppingItemRequest request) {
    ShoppingItemResponse created =
        mapper.toResponse(service.create(request.id(), request.jobId(), mapper.toData(request)));
    URI location =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(created.id())
            .toUri();
    return ResponseEntity.created(location).body(created);
  }

  @GetMapping("/jobs/{jobId}/shopping-items")
  @Operation(
      summary = "The shopping list of a job",
      description = "Items not bought yet first. 404 if the job does not exist or is not yours.")
  public List<ShoppingItemResponse> listForJob(@PathVariable UUID jobId) {
    return service.listForJob(jobId).stream().map(mapper::toResponse).toList();
  }

  @GetMapping("/shopping-items")
  @Operation(
      summary = "Everything not bought yet (the \"in the shop\" view)",
      description =
          "Over all jobs, items that are not ticked off. store keeps only that store (the whole"
              + " name, any case). sort: store and name (default), createdAt, updatedAt, e.g."
              + " sort=name,desc. size is at most 100.")
  public PageResponse<ShoppingItemResponse> searchOpen(
      @Parameter(description = "Only items for this store", example = "Castorama")
          @RequestParam(required = false)
          String store,
      @PageableDefault(size = 20) Pageable pageable) {
    return PageResponse.of(service.searchOpen(store, pageable), mapper::toResponse);
  }

  @GetMapping("/shopping-items/{id}")
  @Operation(summary = "Get one item", description = "404 if it does not exist or is not yours.")
  public ShoppingItemResponse get(@PathVariable UUID id) {
    return mapper.toResponse(service.get(id));
  }

  @PutMapping("/shopping-items/{id}")
  @Operation(
      summary = "Replace an item",
      description =
          "All editable fields (not \"bought\"). 409 if the version is not the current one; the"
              + " job, if given, must be yours.")
  public ShoppingItemResponse update(
      @PathVariable UUID id, @Valid @RequestBody ShoppingItemUpdateRequest request) {
    return mapper.toResponse(
        service.update(id, request.version(), request.jobId(), mapper.toData(request)));
  }

  @PatchMapping("/shopping-items/{id}")
  @Operation(
      summary = "Tick an item off",
      description = "{\"bought\": true|false, \"version\": n}. 409 if the version is stale.")
  public ShoppingItemResponse setBought(
      @PathVariable UUID id, @Valid @RequestBody ShoppingItemBoughtRequest request) {
    return mapper.toResponse(service.setBought(id, request.version(), request.bought()));
  }

  @DeleteMapping("/shopping-items/{id}")
  @Operation(summary = "Delete an item", description = "Soft delete; 404 if it is not yours.")
  public ResponseEntity<Void> delete(@PathVariable UUID id) {
    service.delete(id);
    return ResponseEntity.noContent().build();
  }
}
