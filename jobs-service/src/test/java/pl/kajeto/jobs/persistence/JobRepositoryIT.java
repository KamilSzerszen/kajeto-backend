package pl.kajeto.jobs.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import pl.kajeto.jobs.domain.Client;
import pl.kajeto.jobs.domain.ClientData;
import pl.kajeto.jobs.domain.Job;
import pl.kajeto.jobs.domain.JobData;
import pl.kajeto.jobs.domain.JobStatus;
import pl.kajeto.jobs.domain.Money;
import pl.kajeto.jobs.domain.TenantId;

/** Runs the real Flyway migrations against PostgreSQL; Hibernate validates the schema. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class JobRepositoryIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

  private static final TenantId ALICE = new TenantId(UUID.randomUUID());
  private static final TenantId BOB = new TenantId(UUID.randomUUID());

  @Autowired private JobRepository repository;
  @Autowired private ClientRepository clients;
  @Autowired private EntityManager entityManager;
  @Autowired private JdbcTemplate jdbc;

  private Client client(TenantId owner, String name, String address) {
    return clients.saveAndFlush(
        new Client(
            UUID.randomUUID(), owner, new ClientData(name, "600123456", null, address, null)));
  }

  private Job job(TenantId owner, Client client, String title, String price, String deposit) {
    return repository.saveAndFlush(
        new Job(
            UUID.randomUUID(),
            owner,
            client,
            new JobData(title, null, null, null, Money.of(price), Money.of(deposit), null)));
  }

  @Test
  void savesWithDefaultsVersionAndTheClientsAddress() {
    Client client = client(ALICE, "Jan Kowalski", "ul. Długa 5");
    Job saved = job(ALICE, client, "Bathroom", "6000", "2000");
    entityManager.clear();

    Job loaded =
        repository.findByIdAndOwnerIdAndDeletedAtIsNull(saved.getId(), ALICE.value()).orElseThrow();
    assertThat(loaded.getStatus()).isEqualTo(JobStatus.PLANNED);
    assertThat(loaded.getAddress()).isEqualTo("ul. Długa 5");
    assertThat(loaded.getAgreedPrice()).isEqualByComparingTo("6000.00");
    assertThat(loaded.getDeposit()).isEqualByComparingTo("2000.00");
    assertThat(loaded.getClient().getName()).isEqualTo("Jan Kowalski");
    assertThat(loaded.getVersion()).isZero();
    assertThat(loaded.getCreatedAt()).isNotNull();
  }

  @Test
  void otherOwnersJobIsNotFound() {
    Job saved = job(ALICE, client(ALICE, "Jan", null), "Bathroom", "0", "0");

    assertThat(repository.findByIdAndOwnerIdAndDeletedAtIsNull(saved.getId(), BOB.value()))
        .isEmpty();
  }

  @Test
  void deletedJobIsInvisible() {
    Job saved = job(ALICE, client(ALICE, "Jan", null), "Bathroom", "0", "0");
    saved.markDeleted();
    repository.saveAndFlush(saved);

    assertThat(repository.findByIdAndOwnerIdAndDeletedAtIsNull(saved.getId(), ALICE.value()))
        .isEmpty();
  }

  @Test
  void existsByClientOnlyForNotDeletedJobsOfTheOwner() {
    Client client = client(ALICE, "Jan", null);
    Job saved = job(ALICE, client, "Bathroom", "0", "0");

    assertThat(
            repository.existsByClientIdAndOwnerIdAndDeletedAtIsNull(client.getId(), ALICE.value()))
        .isTrue();
    assertThat(repository.existsByClientIdAndOwnerIdAndDeletedAtIsNull(client.getId(), BOB.value()))
        .isFalse();

    saved.markDeleted();
    repository.saveAndFlush(saved);
    assertThat(
            repository.existsByClientIdAndOwnerIdAndDeletedAtIsNull(client.getId(), ALICE.value()))
        .isFalse();
  }

  @Test
  void specificationScopesToOwnerFiltersByStatusAndSearchesTitleAndClientName() {
    UUID owner = UUID.randomUUID();
    TenantId carol = new TenantId(owner);
    Client kowalski = client(carol, "Jan Kowalski", null);
    Client nowak = client(carol, "Anna Nowak", null);
    Job bathroom = job(carol, kowalski, "Bathroom renovation", "0", "0");
    job(carol, nowak, "Kitchen", "0", "0");
    Job roof = job(carol, nowak, "Roof", "0", "0");
    roof.changeStatus(JobStatus.IN_PROGRESS);
    repository.saveAndFlush(roof);
    job(BOB, client(BOB, "Jan Kowalski", null), "Bathroom of Bob", "0", "0");
    var page = PageRequest.of(0, 10, Sort.by("title"));

    assertThat(repository.findAll(JobSpecifications.forOwner(owner, null, null), page))
        .extracting(Job::getTitle)
        .containsExactly("Bathroom renovation", "Kitchen", "Roof");
    assertThat(
            repository.findAll(
                JobSpecifications.forOwner(owner, JobStatus.IN_PROGRESS, null), page))
        .extracting(Job::getTitle)
        .containsExactly("Roof");
    assertThat(repository.findAll(JobSpecifications.forOwner(owner, null, "BATH"), page))
        .extracting(Job::getId)
        .containsExactly(bathroom.getId());
    assertThat(repository.findAll(JobSpecifications.forOwner(owner, null, "nowak"), page))
        .extracting(Job::getTitle)
        .containsExactly("Kitchen", "Roof");
    assertThat(repository.findAll(JobSpecifications.forOwner(owner, null, "%"), page)).isEmpty();
  }

  @Test
  void aPageOfJobsIsOneSelectNotOnePerRow() {
    UUID owner = UUID.randomUUID();
    TenantId carol = new TenantId(owner);
    for (int i = 0; i < 5; i++) {
      job(carol, client(carol, "Client " + i, null), "Job " + i, "0", "0");
    }
    entityManager.clear();
    Statistics statistics =
        entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
    statistics.setStatisticsEnabled(true);
    statistics.clear();

    Page<Job> page =
        repository.findAll(
            JobSpecifications.forOwner(owner, null, null), PageRequest.of(0, 10, Sort.by("title")));
    page.forEach(j -> j.getClient().getName());

    // one query for the page, one for the total: the clients came with the jobs
    assertThat(page.getContent()).hasSize(5);
    assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(2);
  }

  @Test
  void databaseRefusesADepositAbovePrice() {
    Job saved = job(ALICE, client(ALICE, "Jan", null), "Bathroom", "100", "0");
    entityManager.clear();

    assertThatThrownBy(
            () -> jdbc.update("update job set deposit = 200 where id = ?", saved.getId()))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void databaseRefusesEndBeforeStart() {
    Job saved = job(ALICE, client(ALICE, "Jan", null), "Bathroom", "0", "0");
    entityManager.clear();

    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update job set planned_start = ?, planned_end = ? where id = ?",
                    LocalDate.of(2026, 12, 10),
                    LocalDate.of(2026, 12, 9),
                    saved.getId()))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  // one statement per test: after a refused statement PostgreSQL aborts the transaction
  @Test
  void databaseRefusesAnUnknownStatus() {
    Job saved = job(ALICE, client(ALICE, "Jan", null), "Bathroom", "0", "0");
    entityManager.clear();

    assertThatThrownBy(
            () -> jdbc.update("update job set status = 'NEW' where id = ?", saved.getId()))
        .isInstanceOf(DataIntegrityViolationException.class);
  }
}
