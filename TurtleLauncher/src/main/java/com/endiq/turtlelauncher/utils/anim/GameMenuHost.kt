package com.endiq.turtlelauncher.utils.anim

/**
 * The live in-game menu, if there is one.
 *
 * The settings entry point and the in-game entry point lead to two different editors, and only
 * the in-game one can move the windows the game actually draws. Rather than have the settings
 * code reach into `GameMenuViewWrapper` (and have to know whether a game is running), the live
 * wrapper registers itself here for as long as it exists.
 *
 * A weak reference on purpose: this is a long-lived object holding an activity-scoped wrapper,
 * and a stale strong reference would leak the whole game session.
 */
object GameMenuHost {

    interface Host {
        /** Opens the drag editor over the running game. */
        fun openHudEditor()
    }

    private var ref: java.lang.ref.WeakReference<Host>? = null

    var current: Host?
        get() = ref?.get()
        set(value) {
            ref = if (value == null) null else java.lang.ref.WeakReference(value)
        }
}
