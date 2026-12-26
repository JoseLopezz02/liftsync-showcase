package com.liftsync.messaging.notification;

import com.liftsync.model.user.Role;

import java.util.Set;


public enum MobileNotificationType {

    ATHLETE_REQUEST_COACHING(Set.of(Role.COACH),
            "notification.athleteRequestCoaching.title", "notification.athleteRequestCoaching.body"),
    ATHLETE_REQUEST_COACHING_ACCEPTED(Set.of(Role.ATHLETE),
            "notification.athleteRequestCoachingAccepted.title", "notification.athleteRequestCoachingAccepted.body"),
    ATHLETE_REQUEST_COACHING_DENIED(Set.of(Role.ATHLETE),
            "notification.athleteRequestCoachingDenied.title", "notification.athleteRequestCoachingDenied.body"),
    NEW_ATHLETE_JOINED(Set.of(Role.COACH),
            "notification.newAthleteJoined.title", "notification.newAthleteJoined.body"),
    NEW_MACROS_ADDED(Set.of(Role.ATHLETE),
            "notification.newMacrosAdded.title", "notification.newMacrosAdded.body"),
    MACROS_UPDATED(Set.of(Role.ATHLETE),
            "notification.macrosUpdated.title", "notification.macrosUpdated.body"),
    NEW_DIET_PLAN_ADDED(Set.of(Role.ATHLETE),
            "notification.newDietPlanAdded.title", "notification.newDietPlanAdded.body"),
    DIET_PLAN_UPDATED(Set.of(Role.ATHLETE),
            "notification.dietPlanUpdated.title", "notification.dietPlanUpdated.body"),
    NEW_BLOCK_ADDED(Set.of(Role.ATHLETE),
            "notification.newBlockAdded.title", "notification.newBlockAdded.body"),
    NEW_QUESTIONNAIRE_ASSIGNED(Set.of(Role.ATHLETE),
            "notification.newQuestionnaireAssigned.title", "notification.newQuestionnaireAssigned.body"),
    COACH_NEW_REVIEW(Set.of(Role.COACH),
            "notification.coachNewReview.title", "notification.coachNewReview.body"),

    CHAT_MESSAGE(Roles.CHAT, "notification.chatMessage.title", "notification.chatMessage.body"),
    CHAT_PHOTO(Roles.CHAT, "notification.chatMessage.title", "notification.chatPhoto.body"),
    CHAT_VIDEO(Roles.CHAT, "notification.chatMessage.title", "notification.chatVideo.body"),
    CHAT_VOICE(Roles.CHAT, "notification.chatMessage.title", "notification.chatVoice.body");


    private static class Roles {
        static final Set<Role> CHAT = Set.of(Role.COACH, Role.COACH_PENDING, Role.ATHLETE, Role.ADMIN);
    }

    private final Set<Role> roles;
    private final String titleKey;
    private final String bodyKey;

    MobileNotificationType(Set<Role> roles, String titleKey, String bodyKey) {
        this.roles = roles;
        this.titleKey = titleKey;
        this.bodyKey = bodyKey;
    }

    // One opt-out covers every kind of chat message.
    public MobileNotificationType getPreferenceType() {
        return switch (this) {
            case CHAT_PHOTO, CHAT_VIDEO, CHAT_VOICE -> CHAT_MESSAGE;
            default -> this;
        };
    }

    public Set<Role> getRoles() {
        return this.roles;
    }

    public String getTitleKey() {
        return this.titleKey;
    }

    public String getBodyKey() {
        return this.bodyKey;
    }
}
