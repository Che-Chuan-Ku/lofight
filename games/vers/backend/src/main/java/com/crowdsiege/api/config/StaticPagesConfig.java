package com.crowdsiege.api.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * The game is served under /vers/ (static files live in /app/static/vers/, see docker-entrypoint.sh).
 * In production a reverse proxy sends /vers/** and /api/csg/v1/** here and / belongs to the platform service;
 * the redirects below only matter when this service runs on its own.
 */
@Configuration
public class StaticPagesConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/", "/vers/");
        registry.addRedirectViewController("/vers", "/vers/");
        registry.addViewController("/vers/").setViewName("forward:/vers/index.html");
    }
}
