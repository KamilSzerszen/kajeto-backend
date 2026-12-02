package pl.kajeto.jobs.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.SQLRestriction;

/** A customer of one tradesperson (the owner). Invisible once soft-deleted. */
@Entity
@Table(name = "client")
@SQLRestriction("deleted_at IS NULL")
public class Client extends BaseEntity {

  @Column(nullable = false, length = 200)
  private String name;

  @Column(nullable = false, length = 20)
  private String phone;

  @Column(length = 254)
  private String email;

  @Column(length = 300)
  private String address;

  @Column(length = 2000)
  private String note;

  protected Client() {}

  public Client(UUID id, TenantId owner, ClientData data) {
    super(id, owner);
    apply(data);
  }

  public void update(ClientData data) {
    apply(data);
  }

  private void apply(ClientData data) {
    this.name = data.name();
    this.phone = data.phone();
    this.email = data.email();
    this.address = data.address();
    this.note = data.note();
  }

  public String getName() {
    return name;
  }

  public String getPhone() {
    return phone;
  }

  public String getEmail() {
    return email;
  }

  public String getAddress() {
    return address;
  }

  public String getNote() {
    return note;
  }
}
