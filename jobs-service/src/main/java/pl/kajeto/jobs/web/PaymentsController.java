package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import pl.kajeto.jobs.service.PaymentService;

/** HTTP only: translates requests into {@link PaymentService} calls and back. */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasRole('OWNER')")
@SecurityRequirement(name = "bearer-jwt")
@Tag(
    name = "Payments",
    description = "Payments for the jobs of the logged-in tradesperson. Others' data answers 404.")
public class PaymentsController {

  private final PaymentService service;
  private final PaymentMapper mapper;

  public PaymentsController(PaymentService service, PaymentMapper mapper) {
    this.service = service;
    this.mapper = mapper;
  }

  @PostMapping("/jobs/{jobId}/payments")
  @Operation(
      summary = "Add a payment to a job",
      description =
          "The job must be yours (404 otherwise). The date defaults to today and must not be in"
              + " the future. 409 if the optional id is already taken.")
  public ResponseEntity<PaymentResponse> create(
      @PathVariable UUID jobId, @Valid @RequestBody PaymentRequest request) {
    PaymentResponse created =
        mapper.toResponse(service.create(request.id(), jobId, mapper.toInput(request)));
    URI location =
        ServletUriComponentsBuilder.fromCurrentContextPath()
            .path("/api/v1/payments/{id}")
            .buildAndExpand(created.id())
            .toUri();
    return ResponseEntity.created(location).body(created);
  }

  @GetMapping("/jobs/{jobId}/payments")
  @Operation(
      summary = "List the payments of a job",
      description = "Oldest first. 404 if the job does not exist or is not yours.")
  public List<PaymentResponse> list(@PathVariable UUID jobId) {
    return service.listForJob(jobId).stream().map(mapper::toResponse).toList();
  }

  @GetMapping("/payments/summary")
  @Operation(
      summary = "To collect",
      description =
          "What is still owed on all jobs that are not cancelled (a job that owes nothing, or is"
              + " overpaid, adds nothing), and by how many clients.")
  public PaymentSummaryResponse summary() {
    return mapper.toResponse(service.summary());
  }

  @GetMapping("/payments/{id}")
  @Operation(summary = "Get one payment", description = "404 if it does not exist or is not yours.")
  public PaymentResponse get(@PathVariable UUID id) {
    return mapper.toResponse(service.get(id));
  }

  @PutMapping("/payments/{id}")
  @Operation(
      summary = "Replace a payment",
      description = "409 if the version is not the current one. The job cannot be changed.")
  public PaymentResponse update(
      @PathVariable UUID id, @Valid @RequestBody PaymentUpdateRequest request) {
    return mapper.toResponse(service.update(id, request.version(), mapper.toInput(request)));
  }

  @DeleteMapping("/payments/{id}")
  @Operation(summary = "Delete a payment", description = "Soft delete; 404 if it is not yours.")
  public ResponseEntity<Void> delete(@PathVariable UUID id) {
    service.delete(id);
    return ResponseEntity.noContent().build();
  }
}
