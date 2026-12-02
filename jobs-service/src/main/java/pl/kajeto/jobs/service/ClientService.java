package pl.kajeto.jobs.service;

import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.kajeto.jobs.domain.Client;
import pl.kajeto.jobs.domain.ClientData;
import pl.kajeto.jobs.domain.ConflictException;
import pl.kajeto.jobs.domain.InvalidRequestException;
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.domain.TenantProvider;
import pl.kajeto.jobs.persistence.ClientRepository;
import pl.kajeto.jobs.persistence.ClientSpecifications;

/**
 * Clients of the current tenant. The owner always comes from {@link TenantProvider}; a client of
 * someone else, a deleted client and an unknown id all give the same {@code 404}.
 */
@Service
public class ClientService {

  /** Fields a list may be sorted by (everything else is rejected, not silently ignored). */
  static final Set<String> SORTABLE = Set.of("name", "createdAt", "updatedAt");

  private static final Sort DEFAULT_SORT = Sort.by("name").and(Sort.by("id"));

  private final ClientRepository repository;
  private final TenantProvider tenantProvider;

  public ClientService(ClientRepository repository, TenantProvider tenantProvider) {
    this.repository = repository;
    this.tenantProvider = tenantProvider;
  }

  /**
   * @param id chosen by the client (offline apps), or {@code null} to let the server generate one
   * @throws ConflictException when the id is already taken
   */
  @Transactional
  public Client create(UUID id, ClientData data) {
    TenantId owner = tenantProvider.currentTenant();
    Client client = new Client(id != null ? id : UUID.randomUUID(), owner, data);
    try {
      return repository.saveAndFlush(client);
    } catch (DataIntegrityViolationException e) {
      throw new ConflictException("A client with this id already exists");
    }
  }

  @Transactional(readOnly = true)
  public Client get(UUID id) {
    return find(id);
  }

  /**
   * @param expectedVersion the version the caller last saw
   * @throws ObjectOptimisticLockingFailureException (409) when the client changed in the meantime
   */
  @Transactional
  public Client update(UUID id, long expectedVersion, ClientData data) {
    Client client = find(id);
    if (client.getVersion() == null || client.getVersion() != expectedVersion) {
      throw new ObjectOptimisticLockingFailureException(Client.class, id);
    }
    client.update(data);
    return repository.saveAndFlush(client);
  }

  /** Soft delete: the row stays, so that synchronization knows what disappeared. */
  @Transactional
  public void delete(UUID id) {
    Client client = find(id);
    client.markDeleted();
    repository.saveAndFlush(client);
  }

  @Transactional(readOnly = true)
  public Page<Client> search(String q, Pageable pageable) {
    TenantId owner = tenantProvider.currentTenant();
    return repository.findAll(ClientSpecifications.forOwner(owner.value(), q), checked(pageable));
  }

  private Client find(UUID id) {
    TenantId owner = tenantProvider.currentTenant();
    return repository
        .findByIdAndOwnerIdAndDeletedAtIsNull(id, owner.value())
        .orElseThrow(() -> new ResourceNotFoundException("Client not found"));
  }

  private static Pageable checked(Pageable pageable) {
    Sort sort = pageable.getSort();
    for (Sort.Order order : sort) {
      if (!SORTABLE.contains(order.getProperty())) {
        throw new InvalidRequestException(
            "Cannot sort by '" + order.getProperty() + "'; allowed: " + SORTABLE);
      }
    }
    // "id" as the last key keeps pages stable when names are equal
    Sort effective = sort.isSorted() ? sort.and(Sort.by("id")) : DEFAULT_SORT;
    return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), effective);
  }
}
