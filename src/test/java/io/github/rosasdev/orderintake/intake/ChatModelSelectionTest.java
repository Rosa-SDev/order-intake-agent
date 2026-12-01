package io.github.rosasdev.orderintake.intake;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.model.google.genai.autoconfigure.chat.GoogleGenAiChatAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.ai.retry.autoconfigure.SpringAiRetryAutoConfiguration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** Choosing a provider is configuration only, per ADR-0003. Nothing here calls a model. */
class ChatModelSelectionTest {

	@Nested
	@SpringBootTest
	@Import(TestcontainersConfiguration.class)
	class WithoutAProfile {

		@Autowired
		private ObjectProvider<ChatModel> chatModel;

		@Test
		void startsWithoutAModelOrAKey() {
			assertThat(this.chatModel.getIfAvailable()).isNull();
		}

	}

	@Nested
	@SpringBootTest(properties = "GEMINI_API_KEY=not-a-real-key")
	@ActiveProfiles("gemini")
	@Import(TestcontainersConfiguration.class)
	class WithTheGeminiProfile {

		@Autowired
		private ChatModel chatModel;

		@Test
		void usesGeminiWithADeterministicTemperature() {
			assertThat(this.chatModel).isInstanceOf(GoogleGenAiChatModel.class);
			assertThat(this.chatModel.getOptions().getTemperature()).isZero();
			assertThat(this.chatModel.getOptions().getModel()).startsWith("gemini-");
		}

	}

	/** Without a key it must not start, rather than fail on the first customer message. */
	@Nested
	class WithTheGeminiProfileButNoKey {

		@Test
		void refusesToStart() {
			new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer())
					.withPropertyValues("spring.profiles.active=gemini", "GEMINI_API_KEY=")
					.withConfiguration(AutoConfigurations.of(ToolCallingAutoConfiguration.class,
							SpringAiRetryAutoConfiguration.class, GoogleGenAiChatAutoConfiguration.class))
					.run(context -> assertThat(context).getFailure().rootCause().hasMessageContaining("api-key"));
		}

	}

}
