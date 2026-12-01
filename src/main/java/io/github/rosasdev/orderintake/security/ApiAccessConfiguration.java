package io.github.rosasdev.orderintake.security;

import io.modelcontextprotocol.server.transport.ServerHttpHeaderValidator;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ApiAccessConfiguration {

	@Bean
	FilterRegistrationBean<ApiAccessFilter> apiAccessFilter(@Value("${order-intake.api-key}") String apiKey,
			ServerHttpHeaderValidator requestSourceValidator) {
		FilterRegistrationBean<ApiAccessFilter> registration = new FilterRegistrationBean<>(
				new ApiAccessFilter(apiKey, requestSourceValidator));
		registration.addUrlPatterns("/api/*");
		return registration;
	}

}
