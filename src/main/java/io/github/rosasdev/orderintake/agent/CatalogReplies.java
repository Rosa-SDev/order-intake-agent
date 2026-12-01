package io.github.rosasdev.orderintake.agent;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.rosasdev.orderintake.intake.OrderDraft.Issue;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductService;
import io.github.rosasdev.orderintake.reservation.ReservationService;

import org.springframework.stereotype.Component;

/**
 * Writes what the customer is told. Prices and units come from the database and the wording
 * is fixed, so no text from a model ever reaches a customer, and neither does anything the
 * customer wrote.
 */
@Component
class CatalogReplies {

	private static final String UNKNOWN_FLAVOR = "Ese sabor no lo tengo. ";

	private final ProductService products;

	private final ReservationService reservations;

	CatalogReplies(ProductService products, ReservationService reservations) {
		this.products = products;
		this.reservations = reservations;
	}

	/**
	 * Answers a question about what there is and what it costs.
	 *
	 * @param flavor the flavor asked about, or null when the question is general
	 */
	String answer(String flavor) {
		List<Product> active = this.products.findActive();
		if (active.isEmpty()) {
			return "Por ahora no tengo galletas a la venta.";
		}
		boolean unknown = flavor != null
				&& active.stream().noneMatch(product -> product.getName().equalsIgnoreCase(flavor));
		return (unknown ? UNKNOWN_FLAVOR : "") + active.stream().map(this::describe).collect(Collectors.joining(" "));
	}

	/** Asks for what an order is missing. Only meaningful while something is on sale. */
	String question(Set<Issue> issues) {
		boolean needsFlavor = issues.contains(Issue.MISSING_PRODUCT) || issues.contains(Issue.UNKNOWN_PRODUCT)
				|| issues.contains(Issue.DISCONTINUED_PRODUCT);
		StringBuilder question = new StringBuilder();
		if (issues.contains(Issue.UNKNOWN_PRODUCT) || issues.contains(Issue.DISCONTINUED_PRODUCT)) {
			question.append(UNKNOWN_FLAVOR);
		}
		if (needsFlavor) {
			question.append("Tengo: ")
					.append(this.products.findActive().stream().map(Product::getName).collect(Collectors.joining(", ")))
					.append(". ");
		}
		if (needsFlavor && issues.contains(Issue.MISSING_QUANTITY)) {
			question.append("¿De qué sabor y cuántas quieres?");
		}
		else {
			question.append(needsFlavor ? "¿Cuál quieres?" : "¿Cuántas quieres?");
		}
		return question.toString();
	}

	boolean isAnythingOnSale() {
		return !this.products.findActive().isEmpty();
	}

	private String describe(Product product) {
		int units = this.reservations.sellableUnits(product.getId());
		return product.getName() + ": " + price(product.getUnitPrice()) + ", "
				+ ((units > 0) ? "quedan " + units + "." : "hoy no quedan.");
	}

	private static String price(BigDecimal price) {
		return "$" + String.format(Locale.ROOT, "%,d", price.longValueExact()).replace(',', '.');
	}

}
