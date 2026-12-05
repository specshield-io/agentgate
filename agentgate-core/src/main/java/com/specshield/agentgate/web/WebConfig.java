package com.specshield.agentgate.web;

import com.specshield.agentgate.application.Callers;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class WebConfig implements WebMvcConfigurer {

    private final CallerSource callers;
    private final Callers directory;

    WebConfig(CallerSource callers, Callers directory) {
        this.callers = callers;
        this.directory = directory;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new ActorArgumentResolver(callers, directory));
    }
}
