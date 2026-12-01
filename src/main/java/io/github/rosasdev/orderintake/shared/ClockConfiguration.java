package io.github.rosasdev.orderintake.shared;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Supplies the clock the services read "today" from.
 *
 * <p>The zone is the one the business actually operates in. Reading the date in UTC would
 * be wrong for five hours every evening: a batch that is still sellable today in Ibague
 * would look expired because UTC has already rolled over to tomorrow.
 *
 * <p>Injecting the clock instead of calling {@code LocalDate.now()} keeps every date rule
 * testable with a fixed instant.
 */
@Configuration
public class ClockConfiguration {

	public static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Bogota");

	@Bean
	public Clock clock() {
		return Clock.system(BUSINESS_ZONE);
	}

}
