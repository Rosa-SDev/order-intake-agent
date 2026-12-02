package io.github.rosasdev.orderintake.intake;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import io.github.rosasdev.orderintake.intake.ModelCallLimit.ModelTimeoutException;
import io.github.rosasdev.orderintake.shared.HandlingProperties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/** The time limit around a model, with no Spring context and no network. */
class ModelCallLimitTest {

	private final ModelCallLimit limit = new ModelCallLimit(
			new HandlingProperties(Duration.ofMillis(200), Duration.ofMinutes(5), Duration.ofMinutes(1)));

	@AfterEach
	void stop() {
		this.limit.stop();
	}

	@Test
	void givesUpOnAModelThatDoesNotAnswerAndInterruptsIt() throws InterruptedException {
		CountDownLatch interrupted = new CountDownLatch(1);
		ChatModel hanging = prompt -> {
			try {
				Thread.sleep(Duration.ofMinutes(1));
			}
			catch (InterruptedException ex) {
				interrupted.countDown();
			}
			return answer("too late");
		};

		long start = System.nanoTime();
		assertThatExceptionOfType(ModelTimeoutException.class)
			.isThrownBy(() -> this.limit.limit(hanging).call(new Prompt("hola")))
			.withMessageContaining("PT0.2S");

		assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(10));
		assertThat(interrupted.await(10, TimeUnit.SECONDS)).isTrue();
	}

	@Test
	void givesOneHandlingOneBudgetForAllItsCalls() {
		ChatModel slow = this.limit.limit(prompt -> {
			try {
				Thread.sleep(Duration.ofMillis(120));
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			return answer("hola");
		});
		assertThat(slow.call(new Prompt("hola")).getResult().getOutput().getText()).isEqualTo("hola");
		assertThat(slow.call(new Prompt("hola")).getResult().getOutput().getText()).isEqualTo("hola");

		assertThatExceptionOfType(ModelTimeoutException.class).isThrownBy(() -> this.limit.withinOneHandling(() -> {
			slow.call(new Prompt("hola"));
			return slow.call(new Prompt("hola"));
		}));

		assertThat(this.limit.withinOneHandling(() -> slow.call(new Prompt("hola")))).isNotNull();
	}

	@Test
	void passesOnAnAnswerInTime() {
		ChatResponse response = this.limit.limit(prompt -> answer("hola")).call(new Prompt("hola"));

		assertThat(response.getResult().getOutput().getText()).isEqualTo("hola");
	}

	@Test
	void passesOnTheModelsOwnFailureUnchanged() {
		IllegalStateException failure = new IllegalStateException("quota exceeded");
		ChatModel failing = prompt -> {
			throw failure;
		};

		assertThatExceptionOfType(IllegalStateException.class)
			.isThrownBy(() -> this.limit.limit(failing).call(new Prompt("hola")))
			.isSameAs(failure);
	}

	@Test
	void keepsTheModelsOptions() {
		ChatOptions options = ChatOptions.builder().temperature(0.0).build();
		ChatModel model = new ChatModel() {
			@Override
			public ChatResponse call(Prompt prompt) {
				return answer("hola");
			}

			@Override
			public ChatOptions getOptions() {
				return options;
			}

			@Override
			public ChatOptions getDefaultOptions() {
				return options;
			}
		};

		assertThat(this.limit.limit(model).getOptions()).isSameAs(options);
		assertThat(this.limit.limit(model).getDefaultOptions()).isSameAs(options);
	}

	private static ChatResponse answer(String text) {
		return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
	}

}
