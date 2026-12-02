package pl.kajeto.jobs.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import pl.kajeto.jobs.domain.Client;
import pl.kajeto.jobs.domain.ClientData;
import pl.kajeto.jobs.domain.TenantId;

/** Real Flyway migration + PostgreSQL: lookups are scoped by owner and hide deleted rows. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class ClientRepositoryIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

  private static final TenantId ALICE = new TenantId(UUID.randomUUID());
  private static final TenantId BOB = new TenantId(UUID.randomUUID());

  @Autowired private ClientRepository repository;

  private Client save(TenantId owner, String name, String phone) {
    return repository.saveAndFlush(
        new Client(UUID.randomUUID(), owner, new ClientData(name, phone, null, null, null)));
  }

  @Test
  void savesWithDefaultsVersionAndTimestamps() {
    Client saved = save(ALICE, "Jan Kowalski", "600123456");

    Client loaded =
        repository.findByIdAndOwnerIdAndDeletedAtIsNull(saved.getId(), ALICE.value()).orElseThrow();
    assertThat(loaded.getPhone()).isEqualTo("+48600123456");
    assertThat(loaded.getVersion()).isZero();
    assertThat(loaded.getCreatedAt()).isNotNull();
    assertThat(loaded.getUpdatedAt()).isNotNull();
  }

  @Test
  void otherOwnersRowIsNotFound() {
    Client saved = save(ALICE, "Jan Kowalski", "600123456");

    assertThat(repository.findByIdAndOwnerIdAndDeletedAtIsNull(saved.getId(), BOB.value()))
        .isEmpty();
  }

  @Test
  void deletedRowIsInvisible() {
    Client saved = save(ALICE, "Jan Kowalski", "600123456");
    saved.markDeleted();
    repository.saveAndFlush(saved);

    assertThat(repository.findByIdAndOwnerIdAndDeletedAtIsNull(saved.getId(), ALICE.value()))
        .isEmpty();
  }

  @Test
  void specificationScopesToOwnerAndSearchesNameAndPhone() {
    save(ALICE, "Anna Nowak", "600111222");
    save(ALICE, "Jan Kowalski", "700333444");
    save(BOB, "Anna Bobowa", "600111222");
    var page = PageRequest.of(0, 10, Sort.by("name"));

    assertThat(repository.findAll(ClientSpecifications.forOwner(ALICE.value(), null), page))
        .extracting(Client::getName)
        .containsExactly("Anna Nowak", "Jan Kowalski");
    assertThat(repository.findAll(ClientSpecifications.forOwner(ALICE.value(), "ANN"), page))
        .extracting(Client::getName)
        .containsExactly("Anna Nowak");
    assertThat(repository.findAll(ClientSpecifications.forOwner(ALICE.value(), "333 4"), page))
        .extracting(Client::getName)
        .containsExactly("Jan Kowalski");
    assertThat(repository.findAll(ClientSpecifications.forOwner(ALICE.value(), "%"), page))
        .isEmpty();
  }
}
