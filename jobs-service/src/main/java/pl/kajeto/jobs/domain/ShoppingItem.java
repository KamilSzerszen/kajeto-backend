package pl.kajeto.jobs.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.annotations.SQLRestriction;

/** One thing to buy, optionally for a job. Invisible once deleted. */
@Entity
@Table(name = "shopping_item")
@SQLRestriction("deleted_at IS NULL")
public class ShoppingItem extends BaseEntity {

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "job_id")
  private Job job;

  @Column(nullable = false, length = 200)
  private String name;

  @Column(precision = 10, scale = 3)
  private BigDecimal quantity;

  @Column(length = 20)
  private String unit;

  @Column(length = 100)
  private String store;

  @Column(nullable = false)
  private boolean bought;

  protected ShoppingItem() {}

  /** A new item is always "not bought yet". {@code job} may be {@code null}. */
  public ShoppingItem(UUID id, TenantId owner, Job job, ShoppingItemData data) {
    super(id, owner);
    this.job = job;
    apply(data);
  }

  /** Replaces the editable fields and the job (not "bought", see {@link #markBought}). */
  public void update(Job job, ShoppingItemData data) {
    this.job = job;
    apply(data);
  }

  public void markBought(boolean bought) {
    this.bought = bought;
  }

  private void apply(ShoppingItemData data) {
    this.name = data.name();
    this.quantity = data.quantity();
    this.unit = data.unit();
    this.store = data.store();
  }

  public Job getJob() {
    return job;
  }

  public String getName() {
    return name;
  }

  public BigDecimal getQuantity() {
    return quantity;
  }

  public String getUnit() {
    return unit;
  }

  public String getStore() {
    return store;
  }

  public boolean isBought() {
    return bought;
  }
}
