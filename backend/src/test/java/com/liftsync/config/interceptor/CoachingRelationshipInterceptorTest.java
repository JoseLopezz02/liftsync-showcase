package com.liftsync.config.interceptor;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.exception.ForbiddenException;
import com.liftsync.exception.NotFoundException;
import com.liftsync.model.user.Role;
import com.liftsync.model.user.User;
import com.liftsync.service.user.CoachingRelationshipService;
import com.liftsync.service.user.UserService;
import com.liftsync.validation.annotation.RequireCoachingRelationship;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Both apps show a 404 or a 403 on an athlete page as "This athlete is no longer available":
 * the account was deleted, or the coaching ended. These answers are a contract.
 */
class CoachingRelationshipInterceptorTest {

    private static final long COACH_ID = 7L;
    private static final String ATHLETE_PUBLIC_ID = "athlete-public-id";

    private final CoachingRelationshipService coachingRelationshipService = mock(CoachingRelationshipService.class);
    private final UserService userService = mock(UserService.class);
    private final CoachingRelationshipInterceptor interceptor = new CoachingRelationshipInterceptor(
            coachingRelationshipService, userService, mock(MessageResolver.class));

    static class AthletePages {
        @RequireCoachingRelationship
        public void athleteProfile() {
        }
    }

    private boolean preHandle() throws NoSuchMethodException {
        MockHttpServletRequest request =
                new MockHttpServletRequest("GET", "/api/coaches/athletes/" + ATHLETE_PUBLIC_ID);
        request.setAttribute("userId", COACH_ID);
        request.setAttribute("userRole", Role.COACH);
        request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("athleteId", ATHLETE_PUBLIC_ID));
        HandlerMethod handler = new HandlerMethod(new AthletePages(), AthletePages.class.getMethod("athleteProfile"));

        return interceptor.preHandle(request, new MockHttpServletResponse(), handler);
    }

    private User athlete() {
        User athlete = new User();
        athlete.setId(42L);
        return athlete;
    }

    @Test
    @DisplayName("An athlete whose account no longer exists answers 404")
    void deletedAthlete_isNotFound() {
        when(userService.findUserByPublicId(ATHLETE_PUBLIC_ID)).thenThrow(new NotFoundException("error.user.notfound"));

        assertThatThrownBy(this::preHandle).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("A lookup that finds no athlete answers 404 too, never 400")
    void missingAthlete_isNotFound() {
        when(userService.findUserByPublicId(ATHLETE_PUBLIC_ID)).thenReturn(null);

        assertThatThrownBy(this::preHandle).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("An athlete the coach no longer coaches answers 403")
    void unlinkedAthlete_isForbidden() {
        when(userService.findUserByPublicId(ATHLETE_PUBLIC_ID)).thenReturn(athlete());
        when(coachingRelationshipService.existsRelationCoachingAccepted(COACH_ID, 42L)).thenReturn(false);

        assertThatThrownBy(this::preHandle).isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("The coach of the athlete passes")
    void linkedAthlete_passes() throws Exception {
        when(userService.findUserByPublicId(ATHLETE_PUBLIC_ID)).thenReturn(athlete());
        when(coachingRelationshipService.existsRelationCoachingAccepted(COACH_ID, 42L)).thenReturn(true);

        assertThat(preHandle()).isTrue();
    }
}
