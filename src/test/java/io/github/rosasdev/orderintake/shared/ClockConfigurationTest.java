package io.github.rosasdev.orderintake.shared;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The time zone the services read "today" from is a business decision, so it gets its own
 * test. No Spring context: the bean is a one-liner and what matters is the zone it carries.
 */
class ClockConfigurationTest {

	@Test
	void readsTodayInTheZoneTheBusinessOperatesIn() {
		assertThat(new ClockConfiguration().clock().getZone()).isEqualTo(ZoneId.of("America/Bogota"));
	}

	/**
	 * The case the zone choice exists for. At 9pm in Ibague the date in UTC is already
	 * tomorrow, so a UTC clock would report a batch as expired while the owner is still
	 * selling it.
	 */
	@Test
	void stillReportsTheLocalDateWhenUtcHasAlreadyRolledOver() {
		Instant nineInTheEvening = Instant.parse("2026-03-07T02:00:00Z");

		LocalDate inBogota = LocalDate.now(Clock.fixed(nineInTheEvening, ClockConfiguration.BUSINESS_ZONE));
		LocalDate inUtc = LocalDate.now(Clock.fixed(nineInTheEvening, ZoneId.of("UTC")));

		assertThat(inBogota).isEqualTo(LocalDate.of(2026, 3, 6));
		assertThat(inUtc).isEqualTo(LocalDate.of(2026, 3, 7));
	}

	@Test
	void agreesWithUtcDuringTheDay() {
		Instant midday = Instant.parse("2026-03-06T17:00:00Z");

		assertThat(LocalDate.now(Clock.fixed(midday, ClockConfiguration.BUSINESS_ZONE)))
				.isEqualTo(LocalDate.of(2026, 3, 6));
	}

}
