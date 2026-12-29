package com.whut.training.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.exception.BusinessException;
import com.whut.training.service.AuthService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.MvcRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.web.servlet.handler.HandlerMappingIntrospector;

import java.io.IOException;

@Configuration(proxyBeanMethods = false)
public class ApiSecurityConfig {
    private static final String CONTESTS = "/api/team-training-contests";

    /** Keep the existing opaque access tokens, revocation and per-request database role lookup. */
    @Bean
    AuthenticationManager accessTokens(AuthService auth) {
        return authentication -> {
            if (!(authentication instanceof BearerTokenAuthenticationToken bearer)) {
                throw new BadCredentialsException("invalid authorization header");
            }
            try {
                return UserContext.authenticated(auth.validateAccessTokenAndGetUser(bearer.getToken()));
            } catch (BusinessException ex) {
                if (ex.getCode() == 401) throw new BadCredentialsException(ex.getMessage());
                if (ex.getCode() == 404) throw new BadCredentialsException("invalid access token");
                throw ex;
            }
        };
    }

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, HandlerMappingIntrospector introspector,
                                    AuthenticationManager manager, ObjectMapper mapper) throws Exception {
        var mvc = new MvcRequestMatcher.Builder(introspector);
        var open = new OrRequestMatcher(
                mvc.pattern(HttpMethod.GET, "/api/health"),
                mvc.pattern(HttpMethod.HEAD, "/api/health"),
                mvc.pattern(HttpMethod.POST, "/api/users/register"),
                mvc.pattern(HttpMethod.POST, "/api/auth/login"),
                mvc.pattern(HttpMethod.POST, "/api/auth/refresh"),
                mvc.pattern(HttpMethod.POST, "/api/auth/logout"));
        AuthenticationEntryPoint unauthorized = (request, response, error) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            fail(mapper, response, 401, error instanceof BadCredentialsException
                    ? error.getMessage() : "invalid authorization header");
        };
        var resolver = new DefaultBearerTokenResolver();
        var bearer = new BearerTokenAuthenticationFilter(manager);
        // An expired Authorization header must not prevent refresh or logout.
        bearer.setBearerTokenResolver(request -> open.matches(request) ? null : resolver.resolve(request));
        bearer.setAuthenticationEntryPoint(unauthorized);

        return http.securityMatcher(mvc.pattern("/api/**"))
                .cors(Customizer.withDefaults())
                // Only explicit Authorization / X-Refresh-Token headers authenticate this API, never cookies.
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(bearer, AnonymousAuthenticationFilter.class)
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler((req, res, ex) -> fail(mapper, res, 403, "权限不足")))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(open).permitAll()
                        .requestMatchers("/api/admin/system/**", "/api/admin/users/*/role",
                                "/api/admin/users/*/reset-password").hasRole("SUPER_ADMIN")
                        .requestMatchers("/api/admin/**", "/api/roles", "/api/users",
                                CONTESTS + "/*/attendance").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, CONTESTS + "/**").authenticated()
                        .requestMatchers(HttpMethod.HEAD, CONTESTS + "/**").authenticated()
                        .requestMatchers(CONTESTS + "/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .build();
    }

    private static void fail(ObjectMapper mapper, HttpServletResponse response, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        mapper.writeValue(response.getOutputStream(), ApiResponse.fail(status, message));
    }
}
