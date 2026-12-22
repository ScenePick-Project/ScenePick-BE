package com.project.scenepickbe.common.config;

import com.project.scenepickbe.common.jwt.JwtAuthenticationEntryPoint;
import com.project.scenepickbe.common.jwt.JwtAuthenticationFilter;
import com.project.scenepickbe.common.jwt.JwtTokenProvider;
import com.project.scenepickbe.common.security.oauth.CustomerOauth2UserService;
import com.project.scenepickbe.common.security.oauth.OAuth2SuccessHandler;
import com.project.scenepickbe.common.security.oauth.OAuthLinkAuthorizationRequestRepository;
import com.project.scenepickbe.user.dao.UserDao;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;

import java.util.Collections;
import java.util.List;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

	private final CustomerOauth2UserService customerOauth2UserService;
	private final OAuth2SuccessHandler oAuth2SuccessHandler;

	@Bean
	public OAuthLinkAuthorizationRequestRepository oauthAuthorizationRequests() {
		return new OAuthLinkAuthorizationRequestRepository();
	}

	@Bean
	public SecurityFilterChain securityFilterChain(
		HttpSecurity http,
		JwtTokenProvider jwtTokenProvider,
		JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint,
		UserDao users
	) throws Exception {
		RequestMatcher publicReadEndpoints = request -> {
			if (!"GET".equals(request.getMethod())) {
				return false;
			}

			String requestPath = request.getRequestURI().substring(request.getContextPath().length());
			String contentReadPathPattern = "/api/v1/contents/[^/]+(?:/(?:credits|reviews|rating-summary|seasons(?:/[^/]+/(?:episodes|credits))?))?";
			return requestPath.equals("/api/v1/home/recommendations")
				|| requestPath.equals("/ws/chat")
				|| requestPath.matches("/api/v1/contents/[1-9][0-9]*/chat/messages")
				|| requestPath.matches(contentReadPathPattern)
				|| requestPath.matches("/api/v1/reviews/[^/]+");
		};
		http
			.sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.csrf(csrf -> csrf.disable())
			.cors(cors -> cors.configurationSource(request -> {
				CorsConfiguration corsConfiguration = new CorsConfiguration();
				corsConfiguration.setAllowedOrigins(List.of("http://localhost:5173", "https://scenepick.co.kr"));
				corsConfiguration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
				corsConfiguration.setAllowCredentials(true);
				corsConfiguration.setAllowedHeaders(Collections.singletonList("*"));
				return corsConfiguration;
			}))
			.exceptionHandling(e -> e.authenticationEntryPoint(jwtAuthenticationEntryPoint))
			.authorizeHttpRequests(
				auth -> auth
					.requestMatchers(publicReadEndpoints).permitAll()
					.requestMatchers(
						"/api/v1/user/signup",
						"/api/v1/user/refresh",
						"/api/v1/user/login",
						"/api/v1/user/logout",
						"/api/v1/user/me",
						"/actuator/health"
					)
					.permitAll()
					// Swagger 경로 접근
					.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html", "/swagger-resources/**")
					.permitAll()
					.anyRequest()
					.authenticated()
			)

			// CustomerOauth2UserService 등록
			.oauth2Login(oauth2 -> oauth2
				.authorizationEndpoint(endpoint -> endpoint.authorizationRequestRepository(oauthAuthorizationRequests()))
				.userInfoEndpoint(userInfo -> userInfo
					.userService(customerOauth2UserService)
				)
				.successHandler(oAuth2SuccessHandler)
				.failureHandler(oAuth2SuccessHandler)
			)
			// JWT 쿠키 필터 추가
			.addFilterBefore(new JwtAuthenticationFilter(jwtTokenProvider, jwtAuthenticationEntryPoint, publicReadEndpoints, users),
				UsernamePasswordAuthenticationFilter.class);

		return http.build();
	}

	@Bean
	public PasswordEncoder passwordEncoder() {

		return new BCryptPasswordEncoder();
	}
}
