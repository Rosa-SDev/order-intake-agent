package io.github.rosasdev.orderintake.product;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Unit tests for the catalog rules. No Spring context and no database: these cover only
 * the guards the entity enforces in memory.
 */
class ProductTest {

	private static final BigDecimal SEVEN_THOUSAND_PESOS = new BigDecimal("7000");

	@Nested
	@DisplayName("creation")
	class Creation {

		@Test
		void startsActive() {
			Product product = new Product("Vanilla with chocolate chips", SEVEN_THOUSAND_PESOS);

			assertThat(product.isActive()).isTrue();
			assertThat(product.getName()).isEqualTo("Vanilla with chocolate chips");
			assertThat(product.getUnitPrice()).isEqualByComparingTo(SEVEN_THOUSAND_PESOS);
		}

		@Test
		void trimsSurroundingWhitespaceFromTheName() {
			Product product = new Product("  Chocolate  ", SEVEN_THOUSAND_PESOS);

			assertThat(product.getName()).isEqualTo("Chocolate");
		}

		@ParameterizedTest
		@NullAndEmptySource
		@ValueSource(strings = { " ", "\t" })
		void rejectsABlankName(String name) {
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Product(name, SEVEN_THOUSAND_PESOS))
					.withMessageContaining("name");
		}

		@Test
		void rejectsANameLongerThanTheColumn() {
			String tooLong = "x".repeat(81);

			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Product(tooLong, SEVEN_THOUSAND_PESOS))
					.withMessageContaining("80");
		}

		@Test
		void rejectsANullPrice() {
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Product("Chocolate", null))
					.withMessageContaining("must not be null");
		}

		@ParameterizedTest
		@ValueSource(strings = { "0", "-1", "-7000" })
		void rejectsAPriceThatIsNotGreaterThanZero(String price) {
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Product("Chocolate", new BigDecimal(price)))
					.withMessageContaining("greater than zero");
		}

		@Test
		void rejectsAPriceWithCentsBecauseTheColumnWouldRoundItSilently() {
			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> new Product("Chocolate", new BigDecimal("7000.50")))
					.withMessageContaining("whole number of pesos");
		}

		@Test
		void acceptsAWholePriceWrittenWithTrailingZeros() {
			Product product = new Product("Chocolate", new BigDecimal("7000.00"));

			assertThat(product.getUnitPrice()).isEqualByComparingTo(SEVEN_THOUSAND_PESOS);
		}

	}

	@Nested
	@DisplayName("price changes")
	class PriceChanges {

		@Test
		void replaceTheCurrentPrice() {
			Product product = new Product("Vanilla", new BigDecimal("6000"));

			product.changePrice(SEVEN_THOUSAND_PESOS);

			assertThat(product.getUnitPrice()).isEqualByComparingTo(SEVEN_THOUSAND_PESOS);
		}

		@ParameterizedTest
		@ValueSource(strings = { "0", "-100" })
		void areRejectedWhenNotGreaterThanZero(String price) {
			Product product = new Product("Vanilla", SEVEN_THOUSAND_PESOS);

			assertThatExceptionOfType(IllegalArgumentException.class)
					.isThrownBy(() -> product.changePrice(new BigDecimal(price)));
			assertThat(product.getUnitPrice()).isEqualByComparingTo(SEVEN_THOUSAND_PESOS);
		}

	}

	@Nested
	@DisplayName("deactivation")
	class Deactivation {

		@Test
		void takesTheFlavorOutOfTheCatalog() {
			Product product = new Product("Red Velvet", new BigDecimal("6000"));

			product.deactivate();

			assertThat(product.isActive()).isFalse();
		}

		@Test
		void isIdempotent() {
			Product product = new Product("Red Velvet", new BigDecimal("6000"));

			product.deactivate();
			product.deactivate();

			assertThat(product.isActive()).isFalse();
		}

	}

}
