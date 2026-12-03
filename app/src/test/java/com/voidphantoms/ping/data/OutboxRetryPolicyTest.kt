package com.voidphantoms.ping.data

import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxRetryPolicyTest {
    @Test fun transportFailuresAreRetriedUntilTheAttemptLimit() {
        assertFalse(OutboxRetryPolicy.shouldDeadLetter(IOException("connection reset"), 1))
        assertTrue(OutboxRetryPolicy.shouldDeadLetter(IOException("connection reset"), OutboxRetryPolicy.MAX_ATTEMPTS))
    }

    @Test fun transientHttpFailuresAreRetried() {
        for (status in listOf(408, 425, 429, 500, 502, 503, 599)) {
            assertFalse(OutboxRetryPolicy.shouldDeadLetter(PingHttpException(status, "temporary"), 1))
        }
    }

    @Test fun permanentHttpFailuresAreDeadLetteredImmediately() {
        for (status in listOf(400, 401, 403, 404, 409, 422)) {
            assertTrue(OutboxRetryPolicy.shouldDeadLetter(PingHttpException(status, "permanent"), 1))
        }
    }

    @Test fun malformedLocalActionsDoNotBlockOtherOutboxItems() {
        assertTrue(OutboxRetryPolicy.shouldDeadLetter(IllegalArgumentException("bad item"), 1))
        assertTrue(OutboxRetryPolicy.shouldDeadLetter(IllegalStateException("missing target"), 1))
    }
}
