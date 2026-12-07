package com.rcx.tv.ui.settings

import android.view.KeyEvent
import com.rcx.tv.data.KeySpec
import com.rcx.tv.data.RemoteAction
import com.rcx.tv.data.RemoteKeys
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteGroupsTest {
    @Test fun everyActionIsListedExactlyOnce() {
        val listed = remoteGroups.flatMap { it.second }
        assertEquals(RemoteAction.entries.toSet(), listed.toSet())
        assertEquals(listed.size, listed.toSet().size)
    }

    @Test fun newActionsHaveFireTvFriendlyDefaults() {
        val d = RemoteKeys.Default
        assertEquals(RemoteAction.Info, d.actionFor(KeySpec(KeyEvent.KEYCODE_INFO)))
        assertEquals(RemoteAction.SeekBack, d.actionFor(KeySpec(KeyEvent.KEYCODE_MEDIA_REWIND)))
        assertEquals(RemoteAction.SeekForward, d.actionFor(KeySpec(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)))
    }
}
