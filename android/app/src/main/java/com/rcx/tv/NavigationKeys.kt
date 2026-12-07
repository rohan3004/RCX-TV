package com.rcx.tv

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object Main : NavKey
/** TV start screen: hero + shelves. Phone and tablet never navigate here. */
@Serializable data object Home : NavKey
@Serializable data object Settings : NavKey
@Serializable data object Login : NavKey
@Serializable data object Search : NavKey
/** [catchup]: replay that programme instead of live (null = live; older saved stacks have none). */
@Serializable data class Player(
    val channelIndex: Int,
    val group: String? = null,
    val catchup: com.rcx.tv.data.CatchupRequest? = null,
) : NavKey
@Serializable data object Guide : NavKey
