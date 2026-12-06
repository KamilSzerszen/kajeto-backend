package pl.kajeto.jobs.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** "Today" is the day in Poland, not in UTC: a payment taken at 00:30 belongs to the new day. */
@Configuration
public class ClockConfig {

  @Bean
  Clock clock() {
    return Clock.system(ZoneId.of("Europe/Warsaw"));
  }
}
