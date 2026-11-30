package io.github.rosasdev.orderintake;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OrderIntakeAgentApplicationTests {

	@Test
	void contextLoads() {
	}

}
