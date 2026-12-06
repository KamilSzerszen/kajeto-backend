package pl.kajeto.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ShoppingItemTest {

  private static final TenantId OWNER = new TenantId(UUID.randomUUID());

  @Test
  void dataTrimsAndTurnsBlankOptionalFieldsIntoNull() {
    ShoppingItemData data = new ShoppingItemData("  Glue ", null, " ", "");

    assertThat(data.name()).isEqualTo("Glue");
    assertThat(data.unit()).isNull();
    assertThat(data.store()).isNull();
    assertThat(data.quantity()).isNull();
  }

  @Test
  void blankNameAndNonPositiveQuantityAreRejected() {
    assertThatThrownBy(() -> new ShoppingItemData("  ", null, null, null))
        .isInstanceOf(InvalidRequestException.class);
    assertThatThrownBy(() -> new ShoppingItemData("x", BigDecimal.ZERO, null, null))
        .isInstanceOf(InvalidRequestException.class);
    assertThatThrownBy(() -> new ShoppingItemData("x", new BigDecimal("-1"), null, null))
        .isInstanceOf(InvalidRequestException.class);
    assertThatThrownBy(() -> new ShoppingItemData(null, null, null, null))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  void newItemIsNotBoughtAndMayHaveNoJob() {
    ShoppingItem item =
        new ShoppingItem(
            UUID.randomUUID(),
            OWNER,
            null,
            new ShoppingItemData("Glue", new BigDecimal("2.5"), "kg", "Obi"));

    assertThat(item.isBought()).isFalse();
    assertThat(item.getJob()).isNull();
    assertThat(item.getQuantity()).isEqualByComparingTo("2.5");
    assertThat(item.getUnit()).isEqualTo("kg");
    assertThat(item.getStore()).isEqualTo("Obi");
    assertThat(item.getOwnerId()).isEqualTo(OWNER.value());
  }

  @Test
  void updateReplacesFieldsButNotTheBoughtFlagAndBoughtCanBeUndone() {
    ShoppingItem item =
        new ShoppingItem(
            UUID.randomUUID(), OWNER, null, new ShoppingItemData("a", null, null, null));
    item.markBought(true);

    item.update(null, new ShoppingItemData("b", null, null, "Leroy"));

    assertThat(item.getName()).isEqualTo("b");
    assertThat(item.getStore()).isEqualTo("Leroy");
    assertThat(item.isBought()).isTrue();
    item.markBought(false);
    assertThat(item.isBought()).isFalse();
  }
}
