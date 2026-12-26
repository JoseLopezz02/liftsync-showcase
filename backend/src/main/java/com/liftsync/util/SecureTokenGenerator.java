package com.liftsync.util;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Create tokens for credentials that travel as a bare string
 *
 * <p>256 bits from {@link SecureRandom}, base64url encoded without padding so the result
 * needs no further escaping in a URL. Anything that persists one should store a hash of
 * it rather than the token itself.
 */
public final class SecureTokenGenerator {

    private static final int TOKEN_BYTES = 32;

    /** {@link SecureRandom} is thread safe, so one shared instance serves every caller. */
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private SecureTokenGenerator() {}

    public static String generate() {
        byte[] bytes = new byte[TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);

        return ENCODER.encodeToString(bytes);
    }

    /** A code a person types: {@code digits} digits, never starting with 0. */
    public static String numericCode(int digits) {
        int low = (int) Math.pow(10, digits - 1);
        return String.valueOf(low + SECURE_RANDOM.nextInt(9 * low));
    }
}
