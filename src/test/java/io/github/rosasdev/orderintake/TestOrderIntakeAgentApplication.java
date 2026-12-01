package io.github.rosasdev.orderintake;

import org.springframework.boot.SpringApplication;
import org.springframework.util.StringUtils;

public class TestOrderIntakeAgentApplication {

	public static void main(String[] args) {
		// The key of the tests is public, so running by hand asks for a real one.
		SpringApplication.from(OrderIntakeAgentApplication::main)
				.with(TestcontainersConfiguration.class)
				.run(StringUtils.addStringToArray(args, "--order-intake.api-key=${ORDER_INTAKE_API_KEY:}"));
	}

}
