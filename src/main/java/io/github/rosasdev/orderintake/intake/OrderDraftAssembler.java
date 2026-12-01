package io.github.rosasdev.orderintake.intake;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import io.github.rosasdev.orderintake.intake.OrderDraft.Issue;
import io.github.rosasdev.orderintake.product.Product;

/**
 * Checks an interpretation against the catalog. The model's word is never enough to decide
 * which product a customer gets: a name counts only if the catalog has it, so an invented
 * flavor ends up as an issue and not as an order.
 */
final class OrderDraftAssembler {

	private OrderDraftAssembler() {
	}

	/**
	 * Builds the draft of an order.
	 *
	 * @param catalog every product, discontinued ones included, so that a discontinued
	 * flavor can be told apart from one that never existed
	 */
	static OrderDraft assemble(MessageInterpretation interpretation, List<Product> catalog) {
		if (interpretation.intent() != Intent.RESERVE) {
			throw new IllegalArgumentException("only a RESERVE message is an order, but was " + interpretation.intent());
		}
		Set<Issue> issues = EnumSet.noneOf(Issue.class);
		if (interpretation.quantity() == null) {
			issues.add(Issue.MISSING_QUANTITY);
		}
		Product product = (interpretation.product() == null) ? onlyChoice(interpretation, catalog, issues)
				: named(interpretation.product(), catalog, issues);
		return new OrderDraft((product == null) ? null : product.getId(), interpretation.product(),
				interpretation.quantity(), interpretation.fulfillment(), interpretation.location(),
				interpretation.timeWindow(), interpretation.paymentMethod(), interpretation.creditRequested(), issues);
	}

	/**
	 * "Me guardas 2 porfa" names no flavor and does not need to while only one is sold.
	 *
	 * <p>Without a quantity that shortcut is not taken. The interpreter leaves out both
	 * flavor and quantity when a message asks for several flavors, so assuming the only one
	 * sold would silently drop the rest of that order.
	 */
	private static Product onlyChoice(MessageInterpretation interpretation, List<Product> catalog, Set<Issue> issues) {
		List<Product> active = catalog.stream().filter(Product::isActive).toList();
		if (active.size() == 1 && interpretation.quantity() != null) {
			return active.getFirst();
		}
		issues.add(Issue.MISSING_PRODUCT);
		return null;
	}

	private static Product named(String name, List<Product> catalog, Set<Issue> issues) {
		List<Product> matches = catalog.stream()
				.filter(candidate -> candidate.getName().equalsIgnoreCase(name))
				.toList();
		if (matches.isEmpty()) {
			issues.add(Issue.UNKNOWN_PRODUCT);
			return null;
		}
		Optional<Product> active = matches.stream().filter(Product::isActive).findFirst();
		if (active.isEmpty()) {
			issues.add(Issue.DISCONTINUED_PRODUCT);
		}
		return active.orElse(null);
	}

}
