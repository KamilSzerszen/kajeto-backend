package pl.kajeto.jobs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import pl.kajeto.jobs.domain.Client;
import pl.kajeto.jobs.domain.ClientData;
import pl.kajeto.jobs.domain.ConflictException;
import pl.kajeto.jobs.domain.InvalidRequestException;
import pl.kajeto.jobs.domain.Job;
import pl.kajeto.jobs.domain.JobData;
import pl.kajeto.jobs.domain.JobStatus;
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.domain.TenantProvider;
import pl.kajeto.jobs.persistence.JobRepository;

@ExtendWith(MockitoExtension.class)
class JobServiceTest {

  private static final TenantId ME = new TenantId(UUID.randomUUID());
  private static final JobData DATA = new JobData("Bathroom", null, null, null, null, null, null);

  @Mock private JobRepository repository;
  @Mock private ClientService clientService;
  @Mock private TenantProvider tenantProvider;
  @Mock private pl.kajeto.jobs.persistence.PaymentRepository paymentRepository;
  @Mock private pl.kajeto.jobs.persistence.ShoppingItemRepository shoppingItemRepository;

  private static final java.time.Instant NOW = java.time.Instant.parse("2026-12-06T10:00:00Z");

  private JobService service;
  private Client client;

  @Test
  void currentOwnerComesFromTheTenantProvider() {
    assertThat(service.currentOwner()).isEqualTo(ME);
  }

  @BeforeEach
  void setUp() {
    service =
        new JobService(
            repository,
            clientService,
            paymentRepository,
            shoppingItemRepository,
            tenantProvider,
            java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));
    lenient().when(tenantProvider.currentTenant()).thenReturn(ME);
    client =
        new Client(
            UUID.randomUUID(),
            ME,
            new ClientData("Jan Kowalski", "600123456", null, "ul. Długa 5", null));
    lenient().when(clientService.get(client.getId())).thenReturn(client);
  }

  private Job existing(long version) {
    Job job = new Job(UUID.randomUUID(), ME, client, DATA);
    ReflectionTestUtils.setField(job, "version", version);
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(job.getId(), ME.value()))
        .thenReturn(Optional.of(job));
    return job;
  }

  @Test
  void createUsesTheOwnerFromTheTenantProviderAndTheClientsAddress() {
    when(repository.saveAndFlush(any(Job.class))).thenAnswer(i -> i.getArgument(0));

    Job created = service.create(null, client.getId(), DATA);

    assertThat(created.getOwnerId()).isEqualTo(ME.value());
    assertThat(created.getId()).isNotNull();
    assertThat(created.getStatus()).isEqualTo(JobStatus.PLANNED);
    assertThat(created.getAddress()).isEqualTo("ul. Długa 5");
  }

  @Test
  void createKeepsTheIdChosenByTheApp() {
    UUID chosen = UUID.randomUUID();
    when(repository.saveAndFlush(any(Job.class))).thenAnswer(i -> i.getArgument(0));

    assertThat(service.create(chosen, client.getId(), DATA).getId()).isEqualTo(chosen);
  }

  @Test
  void createWithSomeoneElsesClientIsNotFoundAndSavesNothing() {
    UUID foreign = UUID.randomUUID();
    when(clientService.get(foreign)).thenThrow(new ResourceNotFoundException("Client not found"));

    assertThatThrownBy(() -> service.create(null, foreign, DATA))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(repository, never()).saveAndFlush(any());
  }

  @Test
  void createWithTakenIdIsAConflict() {
    when(repository.saveAndFlush(any(Job.class)))
        .thenThrow(new DataIntegrityViolationException("duplicate key"));

    assertThatThrownBy(() -> service.create(UUID.randomUUID(), client.getId(), DATA))
        .isInstanceOf(ConflictException.class);
  }

  @Test
  void getAsksOnlyForTheCurrentOwnersRow() {
    Job job = existing(0);

    assertThat(service.get(job.getId())).isSameAs(job);
  }

  @Test
  void missingForeignOrDeletedJobIsNotFoundEverywhere() {
    UUID id = UUID.randomUUID();
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(id, ME.value()))
        .thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.get(id)).isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.update(id, 0, client.getId(), DATA))
        .isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.changeStatus(id, 0, JobStatus.IN_PROGRESS))
        .isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.delete(id)).isInstanceOf(ResourceNotFoundException.class);
    verify(repository, never()).saveAndFlush(any());
    verifyNoInteractions(paymentRepository, shoppingItemRepository);
  }

  @Test
  void updateWithCurrentVersionChangesTheJobButNotTheStatus() {
    Job job = existing(3);
    when(repository.saveAndFlush(job)).thenReturn(job);

    Job updated =
        service.update(
            job.getId(),
            3,
            client.getId(),
            new JobData("Kitchen", null, null, null, null, null, null));

    assertThat(updated.getTitle()).isEqualTo("Kitchen");
    assertThat(updated.getStatus()).isEqualTo(JobStatus.PLANNED);
  }

  @Test
  void updateWithStaleVersionIsAVersionConflictAndChangesNothing() {
    Job job = existing(3);

    assertThatThrownBy(() -> service.update(job.getId(), 2, client.getId(), DATA))
        .isInstanceOf(ObjectOptimisticLockingFailureException.class);

    verify(repository, never()).saveAndFlush(any());
  }

  @Test
  void updateToSomeoneElsesClientIsNotFound() {
    Job job = existing(0);
    UUID foreign = UUID.randomUUID();
    when(clientService.get(foreign)).thenThrow(new ResourceNotFoundException("Client not found"));

    assertThatThrownBy(() -> service.update(job.getId(), 0, foreign, DATA))
        .isInstanceOf(ResourceNotFoundException.class);

    assertThat(job.getClient()).isSameAs(client);
    verify(repository, never()).saveAndFlush(any());
  }

  @Test
  void allowedStatusChangeIsSaved() {
    Job job = existing(1);
    when(repository.saveAndFlush(job)).thenReturn(job);

    assertThat(service.changeStatus(job.getId(), 1, JobStatus.IN_PROGRESS).getStatus())
        .isEqualTo(JobStatus.IN_PROGRESS);
  }

  @Test
  void forbiddenStatusChangeIsAConflictAndSavesNothing() {
    Job job = existing(1);

    assertThatThrownBy(() -> service.changeStatus(job.getId(), 1, JobStatus.DONE))
        .isInstanceOf(ConflictException.class);

    assertThat(job.getStatus()).isEqualTo(JobStatus.PLANNED);
    verify(repository, never()).saveAndFlush(any());
  }

  @Test
  void statusChangeWithStaleVersionIsAVersionConflict() {
    Job job = existing(1);

    assertThatThrownBy(() -> service.changeStatus(job.getId(), 0, JobStatus.IN_PROGRESS))
        .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    assertThat(job.getStatus()).isEqualTo(JobStatus.PLANNED);
  }

  @Test
  void deleteMarksTheJobDeleted() {
    Job job = existing(0);

    service.delete(job.getId());

    assertThat(job.isDeleted()).isTrue();
    verify(repository).saveAndFlush(job);
  }

  @Test
  void deleteTakesThePaymentsAndShoppingItemsOfTheOwnersJobAlong() {
    Job job = existing(0);

    service.delete(job.getId());

    verify(paymentRepository).softDeleteByJob(job.getId(), ME.value(), NOW);
    verify(shoppingItemRepository).softDeleteByJob(job.getId(), ME.value(), NOW);
  }

  @Test
  void searchDefaultsToNewestFirstWithTheIdAsTieBreaker() {
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    service.search(JobStatus.DONE, "bath", PageRequest.of(1, 5));

    ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
    verify(repository).findAll(any(Specification.class), captor.capture());
    assertThat(captor.getValue().getPageNumber()).isEqualTo(1);
    assertThat(captor.getValue().getPageSize()).isEqualTo(5);
    assertThat(captor.getValue().getSort())
        .isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id")));
  }

  @Test
  void searchKeepsAnAllowedSortAndAddsTheTieBreaker() {
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    service.search(null, null, PageRequest.of(0, 5, Sort.by("plannedStart")));

    ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
    verify(repository).findAll(any(Specification.class), captor.capture());
    assertThat(captor.getValue().getSort()).isEqualTo(Sort.by("plannedStart").and(Sort.by("id")));
  }

  @Test
  void searchRejectsSortingByAnyOtherField() {
    assertThatThrownBy(() -> service.search(null, null, PageRequest.of(0, 5, Sort.by("ownerId"))))
        .isInstanceOf(InvalidRequestException.class)
        .hasMessageContaining("ownerId");
    verify(repository, never()).findAll(any(Specification.class), any(Pageable.class));
  }
}
