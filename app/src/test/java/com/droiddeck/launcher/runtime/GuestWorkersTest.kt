package com.droiddeck.launcher.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestWorkersTest {
    @Test
    fun tableFdStaysAboveLowAndroidRuntimeDescriptors() {
        assertEquals(GuestWorkers.TABLE_FD_FLOOR, GuestWorkers.tableFdFor(intArrayOf(0, 1, 2)))
        assertEquals(GuestWorkers.TABLE_FD_FLOOR, GuestWorkers.tableFdFor(intArrayOf(0, 1, 2, 4)))
        assertTrue(GuestWorkers.tableFdFor(intArrayOf()) >= GuestWorkers.TABLE_FD_FLOOR)
    }

    @Test
    fun tableFdAdvancesPastHighInheritedDescriptors() {
        assertEquals(901, GuestWorkers.tableFdFor(intArrayOf(0, 1, 2, 900)))
    }
}
