package pl.kajeto.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ClientDataTest {

  @Test
  void trimsTextNormalizesPhoneAndTurnsBlankOptionalsIntoNull() {
    ClientData data = new ClientData("  Jan Kowalski ", "600 123 456", "  ", "", " Warszawa ");

    assertThat(data.name()).isEqualTo("Jan Kowalski");
    assertThat(data.phone()).isEqualTo("+48600123456");
    assertThat(data.email()).isNull();
    assertThat(data.address()).isNull();
    assertThat(data.note()).isEqualTo("Warszawa");
  }
}
