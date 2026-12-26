package com.liftsync.config.interceptor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.exception.ForbiddenException;
import com.liftsync.model.user.Role;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class UserOwnershipInterceptorTest {

    private static final String CALLER_PUBLIC_ID = "0b8f2c6e-1d2a-4c3b-9e4f-5a6b7c8d9e0f";
    private static final String OTHER_PUBLIC_ID = "7c1d9a2b-3e4f-4a5b-8c6d-1e2f3a4b5c6d";

    private final UserOwnershipInterceptor interceptor =
            new UserOwnershipInterceptor(mock(MessageResolver.class));

    private boolean preHandle(String method, String uri, Role role) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setAttribute("userId", 7L);
        request.setAttribute("userRole", role);
        request.setAttribute("userPublicId", CALLER_PUBLIC_ID);

        return interceptor.preHandle(request, new MockHttpServletResponse(), new Object());
    }

    @Test
    @DisplayName("A pending coach can read and update their coach personal info")
    void pendingCoach_personalInfo_isAllowed() {
        assertThat(preHandle("GET", "/api/coaches/personal-info", Role.COACH_PENDING)).isTrue();
        assertThat(preHandle("PUT", "/api/coaches/personal-info", Role.COACH_PENDING)).isTrue();
    }

    @Test
    @DisplayName("A verified coach keeps access to their coach personal info")
    void coach_personalInfo_isAllowed() {
        assertThat(preHandle("GET", "/api/coaches/personal-info", Role.COACH)).isTrue();
        assertThat(preHandle("PUT", "/api/coaches/personal-info", Role.COACH)).isTrue();
    }

    @Test
    @DisplayName("A pending coach is still kept out of every other coach endpoint")
    void pendingCoach_otherCoachEndpoints_areForbidden() {
        assertThatThrownBy(() -> preHandle("GET", "/api/coaches/athletes", Role.COACH_PENDING))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> preHandle("GET", "/api/coaches/secret-code", Role.COACH_PENDING))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("An athlete cannot reach coach personal info")
    void athlete_personalInfo_isForbidden() {
        assertThatThrownBy(() -> preHandle("GET", "/api/coaches/personal-info", Role.ATHLETE))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("A pending coach keeps access to the pending area")
    void pendingCoach_pendingArea_isAllowed() {
        assertThat(preHandle("GET", "/api/coaches/pending", Role.COACH_PENDING)).isTrue();
    }

    @Test
    @DisplayName("A verified coach is kept out of the pending area")
    void coach_pendingArea_isForbidden() {
        assertThatThrownBy(() -> preHandle("GET", "/api/coaches/pending", Role.COACH))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("An athlete reaches every food tracker endpoint")
    void athlete_foodTracker_isAllowed() {
        assertThat(preHandle("POST", "/api/athletes/food-logs", Role.ATHLETE)).isTrue();
        assertThat(preHandle("GET", "/api/athletes/food-logs/days/2026-11-30", Role.ATHLETE)).isTrue();
        assertThat(preHandle("PUT", "/api/athletes/food-logs/quick/log-1", Role.ATHLETE)).isTrue();
        assertThat(preHandle("GET", "/api/athletes/food-favourites", Role.ATHLETE)).isTrue();
        assertThat(preHandle("DELETE", "/api/athletes/food-favourites/food-1", Role.ATHLETE)).isTrue();
    }

    @Test
    @DisplayName("A coach is kept out of the food tracker, though the athlete fallback admits coaches")
    void coach_foodTracker_isForbidden() {
        assertThatThrownBy(() -> preHandle("POST", "/api/athletes/food-logs", Role.COACH))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> preHandle("GET", "/api/athletes/food-logs/recent", Role.COACH))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> preHandle("GET", "/api/athletes/food-favourites", Role.COACH))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> preHandle("PUT", "/api/athletes/food-favourites/food-1", Role.COACH))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("A coach still reaches the athlete fallback and an athlete's personal info")
    void coach_athleteReads_areAllowed() {
        assertThat(preHandle("GET", "/api/athletes/coaches", Role.COACH)).isTrue();
        assertThat(preHandle("GET", "/api/athletes/" + OTHER_PUBLIC_ID + "/personal-info", Role.COACH)).isTrue();
    }

    @Test
    @DisplayName("An athlete reads their own personal info and no one else's")
    void athlete_personalInfo_isOwnOnly() {
        assertThat(preHandle("GET", "/api/athletes/" + CALLER_PUBLIC_ID + "/personal-info", Role.ATHLETE)).isTrue();
        assertThatThrownBy(() -> preHandle("GET", "/api/athletes/" + OTHER_PUBLIC_ID + "/personal-info", Role.ATHLETE))
                .isInstanceOf(ForbiddenException.class);
    }
}
