package io.github.rosasdev.orderintake.customer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Someone who orders cookies.
 *
 * <p>The alias is how the owner recognises the person and is required; the contact is
 * optional, because someone can order in person without ever writing a message. The alias
 * is deliberately not unique: two different people can both be known as the same
 * nickname, and an alias is a human label rather than an identifier.
 *
 * <p>Nothing here validates that the data is synthetic. That is a rule about which data we
 * put in, not an invariant this class can enforce.
 */
@Entity
@Table(name = "customer")
public class Customer {

	private static final int MAX_ALIAS_LENGTH = 60;

	private static final int MAX_CONTACT_LENGTH = 120;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = MAX_ALIAS_LENGTH)
	private String alias;

	@Column(length = MAX_CONTACT_LENGTH)
	private String contact;

	protected Customer() {
		// for Hibernate
	}

	public Customer(String alias, String contact) {
		this.alias = requireAlias(alias);
		this.contact = optionalContact(contact);
	}

	public void changeContact(String newContact) {
		this.contact = optionalContact(newContact);
	}

	private static String requireAlias(String alias) {
		if (alias == null || alias.isBlank()) {
			throw new IllegalArgumentException("customer alias must not be blank");
		}
		String stripped = alias.strip();
		if (stripped.length() > MAX_ALIAS_LENGTH) {
			throw new IllegalArgumentException(
					"customer alias must be at most " + MAX_ALIAS_LENGTH + " characters, but was " + stripped.length());
		}
		return stripped;
	}

	private static String optionalContact(String contact) {
		if (contact == null || contact.isBlank()) {
			return null;
		}
		String stripped = contact.strip();
		if (stripped.length() > MAX_CONTACT_LENGTH) {
			throw new IllegalArgumentException(
					"customer contact must be at most " + MAX_CONTACT_LENGTH + " characters, but was "
							+ stripped.length());
		}
		return stripped;
	}

	public Long getId() {
		return this.id;
	}

	public String getAlias() {
		return this.alias;
	}

	public String getContact() {
		return this.contact;
	}

}
