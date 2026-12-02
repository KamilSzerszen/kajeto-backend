package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import pl.kajeto.jobs.service.ClientService;

/** HTTP only: translates requests into {@link ClientService} calls and back. */
@RestController
@RequestMapping("/api/v1/clients")
@PreAuthorize("hasRole('OWNER')")
@SecurityRequirement(name = "bearer-jwt")
@Tag(
    name = "Clients",
    description = "Clients of the logged-in tradesperson. Other people's clients answer 404.")
public class ClientsController {

  private final ClientService service;
  private final ClientMapper mapper;

  public ClientsController(ClientService service, ClientMapper mapper) {
    this.service = service;
    this.mapper = mapper;
  }

  @PostMapping
  @Operation(
      summary = "Add a client",
      description = "The owner is the caller. 409 if the optional id is already taken.")
  public ResponseEntity<ClientResponse> create(@Valid @RequestBody ClientRequest request) {
    ClientResponse created =
        mapper.toResponse(service.create(request.id(), mapper.toData(request)));
    URI location =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(created.id())
            .toUri();
    return ResponseEntity.created(location).body(created);
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get one client", description = "404 if it does not exist or is not yours.")
  public ClientResponse get(@PathVariable("id") UUID id) {
    return mapper.toResponse(service.get(id));
  }

  @PutMapping("/{id}")
  @Operation(
      summary = "Replace a client",
      description = "Send the version you last saw. 409 if the client changed meanwhile.")
  public ClientResponse update(
      @PathVariable("id") UUID id, @Valid @RequestBody ClientUpdateRequest request) {
    return mapper.toResponse(service.update(id, request.version(), mapper.toData(request)));
  }

  @DeleteMapping("/{id}")
  @Operation(
      summary = "Delete a client",
      description = "Soft delete; afterwards the client answers 404.")
  public ResponseEntity<Void> delete(@PathVariable("id") UUID id) {
    service.delete(id);
    return ResponseEntity.noContent().build();
  }

  @GetMapping
  @Operation(
      summary = "List and search clients",
      description =
          "q matches a part of the name or of the phone number. sort: name (default),"
              + " createdAt, updatedAt, e.g. sort=name,desc. size is at most 100.")
  public PageResponse<ClientResponse> search(
      @Parameter(description = "Part of a name or a phone number", example = "kowal")
          @RequestParam(name = "q", required = false)
          String q,
      @PageableDefault(size = 20) Pageable pageable) {
    return PageResponse.of(service.search(q, pageable), mapper::toResponse);
  }
}
