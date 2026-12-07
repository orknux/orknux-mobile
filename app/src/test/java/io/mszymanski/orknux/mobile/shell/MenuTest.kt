package io.mszymanski.orknux.mobile.shell

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuTest {
    /** A phone of about 915 dp: two workspaces fit under three perspectives, fifteen do not. */
    @Test
    fun aSearchComesOnlyWhenTheWorkspacesWouldNotFit() {
        assertFalse(Menu.overflows(3, 2, 915))
        assertTrue(Menu.overflows(3, 15, 915))
        assertTrue(Menu.overflows(3, 6, 500))
    }
}
