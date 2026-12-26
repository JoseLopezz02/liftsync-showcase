package com.liftsync.config.security;

public final class SecurityPaths {

    public static final String API_PATTERN = "/api/**";
    public static final String WS_PATTERN = "/api/ws/**";
    public static final String CHAT_WS_PATH = "/api/ws/chat";
    public static final String BLOCKS_WS_PATH = "/api/ws/blocks";

    private static final String[] PUBLIC_API_PATHS = {
            "/api/auth/oauth2/google",
            "/api/auth/oauth2/microsoft",
            "/api/auth/oauth2/redirect",
            "/api/auth/oauth2/mobile/microsoft",
            "/api/auth/oauth2/mobile/google",
            "/api/auth/oauth2/mobile/apple",
            "/api/auth/refresh",
            "/api/auth/browser/refresh",
            "/api/login",
            "/api/register",
            "/api/register/code/verify",
            "/api/register/code",
            "/api/register/code/resend",
            "/api/dev/**",
            "/api/ratings",
            "/api/user/password/forgot",
            "/api/user/password/reset",
            "/api/user/account/reactivate",
            "/api/app/config",
            "/api/email/exists",
            "/api/login/code",
            "/api/login/code/verify",
            "/api/login/code/resend",
    };

    private SecurityPaths() {}

    public static String[] publicApiPaths() {
        return PUBLIC_API_PATHS.clone();
    }

}
