package io.github.rosasdev.orderintake.security;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

@Configuration(proxyBeanMethods = false)
class PageSecurityConfiguration {

	/** First of all filters, so that a refusal of the API carries the headers too. */
	@Bean
	FilterRegistrationBean<PageSecurityHeadersFilter> pageSecurityHeadersFilter() {
		FilterRegistrationBean<PageSecurityHeadersFilter> registration = new FilterRegistrationBean<>(
				new PageSecurityHeadersFilter());
		registration.addUrlPatterns("/*");
		registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
		return registration;
	}

}
