package app.nova.shared;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;

/** Time-ordered UUIDv7 identifiers (RFC 9562): sortable, index-friendly, not guessable. */
public final class Ids {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Ids() {}

    public static UUID newId() {
        return newId(Clock.systemUTC());
    }

    public static UUID newId(Clock clock) {
        long millis = clock.millis();
        byte[] rand = new byte[10];
        RANDOM.nextBytes(rand);
        long msb = (millis << 16) | 0x7000L | (((rand[0] & 0xFFL) << 4 | (rand[1] & 0xF0L) >> 4) & 0x0FFFL);
        long lsb = 0x8000000000000000L;
        for (int i = 2; i < 10; i++) {
            lsb |= (rand[i] & 0xFFL) << (8 * (9 - i));
        }
        lsb = (lsb & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
        return new UUID(msb, lsb);
    }
}
