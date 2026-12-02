package pl.kajeto.jobs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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
import org.springframework.data.domain.Page;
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
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.domain.TenantProvider;
import pl.kajeto.jobs.persistence.ClientRepository;
import pl.kajeto.jobs.persistence.JobRepository;

@ExtendWith(MockitoExtension.class)
class ClientServiceTest {

  private static final TenantId ME = new TenantId(UUID.randomUUID());
  private static final ClientData DATA =
      new ClientData("Jan Kowalski", "600123456", null, null, null);

  @Mock private ClientRepository repository;
  @Mock private JobRepository jobRepository;
  @Mock private TenantProvider tenantProvider;

  private ClientService service;

  @BeforeEach
  void setUp() {
    service = new ClientService(repository, jobRepository, tenantProvider);
    when(tenantProvider.currentTenant()).thenReturn(ME);
  }

  private Client existing(long version) {
    Client client = new Client(UUID.randomUUID(), ME, DATA);
    ReflectionTestUtils.setField(client, "version", version);
    return client;
  }

  @Test
  void createUsesTheOwnerFromTheTenantProvider() {
    when(repository.saveAndFlush(any(Client.class))).thenAnswer(i -> i.getArgument(0));

    Client created = service.create(null, DATA);

    assertThat(created.getOwnerId()).isEqualTo(ME.value());
    assertThat(created.getId()).isNotNull();
  }

  @Test
  void createKeepsTheIdChosenByTheClient() {
    UUID chosen = UUID.randomUUID();
    when(repository.saveAndFlush(any(Client.class))).thenAnswer(i -> i.getArgument(0));

    assertThat(service.create(chosen, DATA).getId()).isEqualTo(chosen);
  }

  @Test
  void createWithTakenIdIsAConflict() {
    when(repository.saveAndFlush(any(Client.class)))
        .thenThrow(new DataIntegrityViolationException("duplicate key"));

    assertThatThrownBy(() -> service.create(UUID.randomUUID(), DATA))
        .isInstanceOf(ConflictException.class);
  }

  @Test
  void getAsksOnlyForTheCurrentOwnersRow() {
    Client client = existing(0);
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(client.getId(), ME.value()))
        .thenReturn(Optional.of(client));

    assertThat(service.get(client.getId())).isSameAs(client);
  }

  @Test
  void missingForeignOrDeletedClientIsNotFound() {
    UUID id = UUID.randomUUID();
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(id, ME.value()))
        .thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.get(id)).isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.update(id, 0, DATA))
        .isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.delete(id)).isInstanceOf(ResourceNotFoundException.class);
    verify(repository, never()).saveAndFlush(any());
  }

  @Test
  void updateWithCurrentVersionChangesTheClient() {
    Client client = existing(3);
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(client.getId(), ME.value()))
        .thenReturn(Optional.of(client));
    when(repository.saveAndFlush(client)).thenReturn(client);

    Client updated =
        service.update(
            client.getId(), 3, new ClientData("Jan Nowak", "700111222", "a@b.pl", null, null));

    assertThat(updated.getName()).isEqualTo("Jan Nowak");
    assertThat(updated.getPhone()).isEqualTo("+48700111222");
    assertThat(updated.getEmail()).isEqualTo("a@b.pl");
  }

  @Test
  void updateWithStaleVersionIsAVersionConflictAndChangesNothing() {
    Client client = existing(3);
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(client.getId(), ME.value()))
        .thenReturn(Optional.of(client));

    ClientData other = new ClientData("Other", "600123456", null, null, null);

    assertThatThrownBy(() -> service.update(client.getId(), 2, other))
        .isInstanceOf(ObjectOptimisticLockingFailureException.class);

    assertThat(client.getName()).isEqualTo("Jan Kowalski");
    verify(repository, never()).saveAndFlush(any());
  }

  @Test
  void deleteWithActiveJobsIsAConflictAndKeepsTheClient() {
    Client client = existing(0);
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(client.getId(), ME.value()))
        .thenReturn(Optional.of(client));
    when(jobRepository.existsByClientIdAndOwnerIdAndDeletedAtIsNull(client.getId(), ME.value()))
        .thenReturn(true);

    assertThatThrownBy(() -> service.delete(client.getId()))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("jobs");

    assertThat(client.isDeleted()).isFalse();
    verify(repository, never()).saveAndFlush(any());
  }

  @Test
  void deleteMarksTheClientDeleted() {
    Client client = existing(0);
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(client.getId(), ME.value()))
        .thenReturn(Optional.of(client));

    service.delete(client.getId());

    assertThat(client.isDeleted()).isTrue();
    verify(repository).saveAndFlush(client);
  }

  @Test
  void searchDefaultsToNameOrderWithTheIdAsTieBreaker() {
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    Page<Client> page = service.search("kow", PageRequest.of(1, 5));

    ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
    verify(repository).findAll(any(Specification.class), captor.capture());
    assertThat(page).isEmpty();
    assertThat(captor.getValue().getPageNumber()).isEqualTo(1);
    assertThat(captor.getValue().getPageSize()).isEqualTo(5);
    assertThat(captor.getValue().getSort()).isEqualTo(Sort.by("name").and(Sort.by("id")));
  }

  @Test
  void searchKeepsAnAllowedSortAndAddsTheTieBreaker() {
    when(repository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    service.search(null, PageRequest.of(0, 5, Sort.by(Sort.Direction.DESC, "createdAt")));

    ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
    verify(repository).findAll(any(Specification.class), captor.capture());
    assertThat(captor.getValue().getSort())
        .isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id")));
  }

  @Test
  void searchRejectsSortingByAnyOtherField() {
    assertThatThrownBy(() -> service.search(null, PageRequest.of(0, 5, Sort.by("ownerId"))))
        .isInstanceOf(InvalidRequestException.class)
        .hasMessageContaining("ownerId");
    verify(repository, never()).findAll(any(Specification.class), eq(PageRequest.of(0, 5)));
  }
}
