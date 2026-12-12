package io.github.chinmay28.countroster.core

/**
 * When the app draws its own mode strip above the page.
 *
 * The mode ("On this phone" / "Server · pi.local") and the one-tap switch
 * live in the web client, on the Settings page's About section, which reaches the
 * app through the bridge. But the page is not always there to show them: in
 * server mode it is whatever that server serves, which may predate the
 * controls, and a server that cannot be reached serves nothing at all. The
 * strip is the fallback for exactly those cases, so a phone is never left in
 * a mode it has no visible way out of.
 */
object ModeStrip {
    /** How long a loaded page gets to ask for the mode before the strip steps in. */
    const val GRACE_MS = 4_000L

    /**
     * [pageShowsMode]: the page on screen has asked the app for its mode,
     * which only a client that renders the controls does. [errorShown]: the
     * app's own error screen is covering the page. [settled]: the page
     * finished loading at least [GRACE_MS] ago.
     */
    fun visible(pageShowsMode: Boolean, errorShown: Boolean, settled: Boolean): Boolean =
        errorShown || (settled && !pageShowsMode)
}
