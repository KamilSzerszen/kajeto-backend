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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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
import pl.kajeto.jobs.domain.JobStatus;
import pl.kajeto.jobs.service.JobService;

/** HTTP only: translates requests into {@link JobService} calls and back. */
@RestController
@RequestMapping("/api/v1/jobs")
@PreAuthorize("hasRole('OWNER')")
@SecurityRequirement(name = "bearer-jwt")
@Tag(
    name = "Jobs",
    description = "Jobs of the logged-in tradesperson. Other people's jobs answer 404.")
public class JobsController {

  private final JobService service;
  private final JobMapper mapper;

  public JobsController(JobService service, JobMapper mapper) {
    this.service = service;
    this.mapper = mapper;
  }

  @GetMapping("/ping")
  @Operation(summary = "Check the token", description = "Returns the subject of the token.")
  public PingResponse ping(@AuthenticationPrincipal Jwt jwt) {
    return new PingResponse("ok", jwt.getSubject());
  }

  @PostMapping
  @Operation(
      summary = "Add a job",
      description =
          "The owner is the caller and the status starts as PLANNED. The client must be yours"
              + " (404 otherwise). 409 if the optional id is already taken.")
  public ResponseEntity<JobResponse> create(@Valid @RequestBody JobRequest request) {
    JobResponse created =
        mapper.toResponse(service.create(request.id(), request.clientId(), mapper.toData(request)));
    URI location =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(created.id())
            .toUri();
    return ResponseEntity.created(location).body(created);
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get one job", description = "404 if it does not exist or is not yours.")
  public JobResponse get(@PathVariable("id") UUID id) {
    return mapper.toResponse(service.get(id));
  }

  @PutMapping("/{id}")
  @Operation(
      summary = "Replace the editable fields of a job",
      description =
          "Send the version you last saw: 409 if the job changed meanwhile. The status is not"
              + " changed here, use POST /{id}/status.")
  public JobResponse update(
      @PathVariable("id") UUID id, @Valid @RequestBody JobUpdateRequest request) {
    return mapper.toResponse(
        service.update(id, request.version(), request.clientId(), mapper.toData(request)));
  }

  @PostMapping("/{id}/status")
  @Operation(
      summary = "Change the status of a job",
      description = "Only the allowed transitions work; any other gives 409.")
  public JobResponse changeStatus(
      @PathVariable("id") UUID id, @Valid @RequestBody JobStatusRequest request) {
    return mapper.toResponse(service.changeStatus(id, request.version(), request.status()));
  }

  @DeleteMapping("/{id}")
  @Operation(
      summary = "Delete a job",
      description = "Soft delete in any status; afterwards the job answers 404.")
  public ResponseEntity<Void> delete(@PathVariable("id") UUID id) {
    service.delete(id);
    return ResponseEntity.noContent().build();
  }

  @GetMapping
  @Operation(
      summary = "List and search jobs",
      description =
          "status filters by status. q matches a part of the job title or of the client's name."
              + " sort: createdAt (default, newest first), title, status, plannedStart,"
              + " plannedEnd, updatedAt, e.g. sort=plannedStart,asc. size is at most 100.")
  public PageResponse<JobResponse> search(
      @Parameter(description = "Only jobs in this status")
          @RequestParam(name = "status", required = false)
          JobStatus status,
      @Parameter(description = "Part of a job title or a client's name", example = "bath")
          @RequestParam(name = "q", required = false)
          String q,
      @PageableDefault(size = 20) Pageable pageable) {
    return PageResponse.of(service.search(status, q, pageable), mapper::toResponse);
  }
}
