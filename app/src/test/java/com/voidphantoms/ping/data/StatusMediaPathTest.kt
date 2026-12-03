package com.voidphantoms.ping.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StatusMediaPathTest {
    @Test fun encodesOnlyMediaInsideTheSignedInUsersStatusFolder() {
        assertEquals("status/user-1/photo%20one.jpg", encodeOwnStatusMediaPath("status/user-1/photo one.jpg", "user-1"))
    }

    @Test fun rejectsAnotherUsersMediaAndPathTraversal() {
        assertThrows(IllegalArgumentException::class.java) {
            encodeOwnStatusMediaPath("status/user-2/photo.jpg", "user-1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            encodeOwnStatusMediaPath("status/user-1/../secret.jpg", "user-1")
        }
    }
}
