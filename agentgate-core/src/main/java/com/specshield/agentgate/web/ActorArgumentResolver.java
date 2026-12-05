package com.specshield.agentgate.web;

import com.specshield.agentgate.application.Callers;
import com.specshield.agentgate.application.UnknownCallerException;
import com.specshield.agentgate.domain.Actor;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Supplies the {@link Actor} parameter of controller methods: the authenticated caller with the role the directory
 * holds for them. A request without a known caller fails with 403 before the controller runs.
 */
class ActorArgumentResolver implements HandlerMethodArgumentResolver {

    private final CallerSource callers;
    private final Callers directory;

    ActorArgumentResolver(CallerSource callers, Callers directory) {
        this.callers = callers;
        this.directory = directory;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == Actor.class;
    }

    @Override
    public Actor resolveArgument(
            MethodParameter parameter,
            ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest,
            WebDataBinderFactory binderFactory) {
        HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
        return callers.current(request).map(directory::actorFor).orElseThrow(UnknownCallerException::new);
    }
}
