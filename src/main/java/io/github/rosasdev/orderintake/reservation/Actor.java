package io.github.rosasdev.orderintake.reservation;

/** On whose decision something happened to a reservation. */
public enum Actor {

	/**
	 * A person using the API. The API has no authentication, so this means "not the agent"
	 * rather than a verified identity.
	 */
	OWNER,

	/** The agent, acting on a customer message. It can only create drafts. */
	AGENT

}
