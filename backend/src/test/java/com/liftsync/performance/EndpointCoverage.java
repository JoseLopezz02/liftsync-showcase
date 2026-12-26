package com.liftsync.performance;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static java.util.Map.entry;

final class EndpointCoverage {

    private static final String SAME_HANDLER =
            "Same handler as the client's call; it branches on the path variable, not on the method.";

    static final Map<String, String> EXCLUDED = Map.ofEntries(
            entry("GET /api/auth/oauth2/redirect",
                    "Exchanges the code with Google or Microsoft; the time is the provider's."),
            entry("POST /api/auth/oauth2/mobile/google",
                    "Verifies the ID token against Google; the time is the provider's."),
            entry("POST /api/auth/oauth2/mobile/microsoft",
                    "Verifies the ID token against Microsoft; the time is the provider's."),
            entry("PUT /api/coaches/athletes/{athleteId}/macros", SAME_HANDLER),
            entry("POST /api/coaches/athletes/{athleteId}/macros/{macrosId}", SAME_HANDLER),
            entry("PUT /api/coaches/athletes/{athleteId}/diets", SAME_HANDLER),
            entry("POST /api/coaches/athletes/{athleteId}/diets/{dietId}", SAME_HANDLER));

    private EndpointCoverage() {
    }

    static Set<String> registered(RequestMappingHandlerMapping mapping) {
        Set<String> endpoints = new TreeSet<>();
        mapping.getHandlerMethods().keySet().forEach(info -> {
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String pattern : info.getPatternValues()) {
                if (!pattern.startsWith("/api/")) {
                    continue;
                }
                for (RequestMethod method : methods) {
                    endpoints.add(method.name() + " " + pattern);
                }
            }
        });
        return endpoints;
    }

    static List<String> uncovered(Set<String> registered, Collection<PerformanceCase> cases) {
        Set<String> covered = keys(cases);
        return registered.stream()
                .filter(endpoint -> !covered.contains(endpoint) && !EXCLUDED.containsKey(endpoint))
                .toList();
    }

    /** Cases or exclusions that no longer match a mapping: the path was renamed or removed. */
    static List<String> stale(Set<String> registered, Collection<PerformanceCase> cases) {
        Set<String> listed = new TreeSet<>(keys(cases));
        listed.addAll(EXCLUDED.keySet());
        return listed.stream().filter(endpoint -> !registered.contains(endpoint)).toList();
    }

    private static Set<String> keys(Collection<PerformanceCase> cases) {
        return cases.stream().map(PerformanceCase::key).collect(Collectors.toSet());
    }
}
