package io.github.rosasdev.orderintake;

import org.springframework.boot.SpringApplication;

public class TestOrderIntakeAgentApplication {

	public static void main(String[] args) {
		SpringApplication.from(OrderIntakeAgentApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
