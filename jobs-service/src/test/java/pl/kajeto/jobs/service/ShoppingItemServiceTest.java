package pl.kajeto.jobs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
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
import pl.kajeto.jobs.domain.Money;
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.ShoppingItem;
import pl.kajeto.jobs.domain.ShoppingItemData;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.domain.TenantProvider;
import pl.kajeto.jobs.persistence.ShoppingItemRepository;

@ExtendWith(MockitoExtension.class)
class ShoppingItemServiceTest {

  private static final TenantId ME = new TenantId(UUID.randomUUID());
  private static final ShoppingItemData DATA = new ShoppingItemData("Glue", null, null, "Obi");

  @Mock private ShoppingItemRepository repository;
  @Mock private JobService jobService;
  @Mock private TenantProvider tenantProvider;

  private ShoppingItemService service;
  private Job job;

  @BeforeEach
  void setUp() {
    service = new ShoppingItemService(repository, jobService, tenantProvider);
    lenient().when(tenantProvider.currentTenant()).thenReturn(ME);
    Client client =
        new Client(UUID.randomUUID(), ME, new ClientData("A", "600123456", null, null, null));
    job =
        new Job(
            UUID.randomUUID(),
            ME,
            client,
            new JobData("t", null, null, null, Money.of("100"), null, null));
    lenient().when(jobService.get(job.getId())).thenReturn(job);
    lenient()
        .when(repository.saveAndFlush(any(ShoppingItem.class)))
        .thenAnswer(i -> i.getArgument(0));
  }

  private ShoppingItem stored(long version) {
    ShoppingItem item = new ShoppingItem(UUID.randomUUID(), ME, null, DATA);
    ReflectionTestUtils.setField(item, "version", version);
    lenient()
        .when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(item.getId(), ME.value()))
        .thenReturn(Optional.of(item));
    return item;
  }

  @Test
  void createWithoutAJobUsesTheCallerAsOwner() {
    ShoppingItem created = service.create(null, null, DATA);

    assertThat(created.getOwnerId()).isEqualTo(ME.value());
    assertThat(created.getJob()).isNull();
    assertThat(created.isBought()).isFalse();
    assertThat(created.getId()).isNotNull();
  }

  @Test
  void createWithAJobChecksTheJobAndKeepsTheChosenId() {
    UUID id = UUID.randomUUID();

    ShoppingItem created = service.create(id, job.getId(), DATA);

    assertThat(created.getJob()).isSameAs(job);
    assertThat(created.getId()).isEqualTo(id);
  }

  @Test
  void aJobOfSomeoneElseGivesNotFound() {
    UUID foreign = UUID.randomUUID();
    when(jobService.get(foreign)).thenThrow(new ResourceNotFoundException("Job not found"));
    ShoppingItem own = stored(0);

    assertThatThrownBy(() -> service.create(null, foreign, DATA))
        .isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.update(own.getId(), 0, foreign, DATA))
        .isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.listForJob(foreign))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void aTakenIdGivesConflict() {
    when(repository.saveAndFlush(any(ShoppingItem.class)))
        .thenThrow(new DataIntegrityViolationException("duplicate"));

    assertThatThrownBy(() -> service.create(UUID.randomUUID(), null, DATA))
        .isInstanceOf(ConflictException.class);
  }

  @Test
  void anUnknownItemGivesNotFoundEverywhere() {
    UUID id = UUID.randomUUID();
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(id, ME.value()))
        .thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.get(id)).isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.delete(id)).isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.setBought(id, 0, true))
        .isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.update(id, 0, null, DATA))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void updateMovesTheItemToAnotherJobOrDetachesIt() {
    ShoppingItem item = stored(1);

    assertThat(service.update(item.getId(), 1, job.getId(), DATA).getJob()).isSameAs(job);
    assertThat(service.update(item.getId(), 1, null, DATA).getJob()).isNull();
  }

  @Test
  void setBoughtTicksOffAndPutsBack() {
    ShoppingItem item = stored(2);

    assertThat(service.setBought(item.getId(), 2, true).isBought()).isTrue();
    assertThat(service.setBought(item.getId(), 2, false).isBought()).isFalse();
  }

  @Test
  void aStaleVersionGivesAnOptimisticLockError() {
    ShoppingItem item = stored(2);

    assertThatThrownBy(() -> service.update(item.getId(), 1, null, DATA))
        .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    assertThatThrownBy(() -> service.setBought(item.getId(), 1, true))
        .isInstanceOf(ObjectOptimisticLockingFailureException.class);
  }

  @Test
  void deleteIsSoft() {
    ShoppingItem item = stored(0);

    service.delete(item.getId());

    assertThat(item.isDeleted()).isTrue();
    verify(repository).saveAndFlush(item);
  }

  @Test
  void listForJobAsksForTheOwnersRows() {
    ShoppingItem item = stored(0);
    when(repository.findByJobIdAndOwnerIdAndDeletedAtIsNullOrderByBoughtAscCreatedAtAscIdAsc(
            job.getId(), ME.value()))
        .thenReturn(List.of(item));

    assertThat(service.listForJob(job.getId())).containsExactly(item);
  }

  @Test
  void searchOpenRejectsForeignSortFieldsAndPassesOthers() {
    when(repository.findAll(
            any(Specification.class), any(org.springframework.data.domain.Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    assertThat(service.searchOpen("Obi", PageRequest.of(0, 10, Sort.by("name")))).isEmpty();
    assertThatThrownBy(() -> service.searchOpen(null, PageRequest.of(0, 10, Sort.by("ownerId"))))
        .isInstanceOf(InvalidRequestException.class);
  }
}
