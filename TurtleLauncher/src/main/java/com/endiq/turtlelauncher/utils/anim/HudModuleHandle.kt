package com.endiq.turtlelauncher.utils.anim

/**
 * A handle on one HUD module's on-screen box.
 *
 * Two things can back a module, and both look the same from the renderer's side:
 *
 *  - a [com.petterp.floatingx.listener.control.IFxScopeControl] window, the shape this feature
 *    started with;
 *  - a plain view parented into the activity's own content view.
 *
 * The second one exists because the first one cannot stop eating touches. FloatingX always marks
 * its container `isClickable = true`, so a floating HUD is a transparent sheet over the game that
 * swallows every tap - which is exactly the "cannot do anything in game" report. A view added to
 * the activity's content view and left non-clickable passes touches straight through to whatever
 * is under it, so that is how the modules are drawn now.
 */
interface HudModuleHandle {

    /** Moves the module to an absolute screen position, in pixels. */
    fun moveTo(x: Float, y: Float)

    /** Removes the module from the screen and releases whatever backs it. */
    fun release()
}
