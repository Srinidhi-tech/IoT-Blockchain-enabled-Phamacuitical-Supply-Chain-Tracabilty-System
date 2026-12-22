package com.pharmatrace.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;

/**
 * Global CORS configuration driven by environment / application properties
 * (pharmatrace.cors.allowed-origins) so a separately hosted frontend website
 * can call the API without any hardcoded LAN IP or wildcard conflicts.
 */
@Configuration
public class WebCorsConfig implements WebMvcConfigurer {

    private final PharmaTraceProperties properties;

    public WebCorsConfig(PharmaTraceProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        String[] patterns = properties.getCors().getAllowedOrigins().stream()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);

        if (patterns.length == 0) {
            patterns = new String[]{"*"};
        }

        // Log-safe: allowOriginPatterns supports "*" as well as wildcards like "https://*.vercel.app"
        registry.addMapping("/api/**")
                .allowedOriginPatterns(Arrays.copyOf(patterns, patterns.length))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("Content-Type")
                .allowCredentials(false)
                .maxAge(3600);
    }
}
