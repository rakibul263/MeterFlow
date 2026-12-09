package com.meterflow.shared.api;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * RFC 9562 time-ordered UUIDv7 generator optimizing PostgreSQL B-tree insert locality.
 */
public final class UuidV7Generator {

    private static final SecureRandom RANDOM = new SecureRandom();

    private UuidV7Generator() {
    }

    public static UUID next() {
        long timestampMs = System.currentTimeMillis();
        byte[] randomBytes = new byte[10];
        RANDOM.nextBytes(randomBytes);

        long msb = (timestampMs & 0xFFFFFFFFFFFFL) << 16;
        msb |= 0x7000L; // version 7
        msb |= ((randomBytes[0] & 0x0FL) << 8) | (randomBytes[1] & 0xFFL);

        long lsb = 0x8000000000000000L; // RFC 4122/9562 variant
        lsb |= ((long) (randomBytes[2] & 0x3FL)) << 56;
        for (int i = 3; i < 10; i++) {
            lsb |= ((long) (randomBytes[i] & 0xFFL)) << ((9 - i) * 8);
        }
        return new UUID(msb, lsb);
    }
}
