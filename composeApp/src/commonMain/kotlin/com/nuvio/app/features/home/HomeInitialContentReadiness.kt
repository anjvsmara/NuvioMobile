package com.nuvio.app.features.home

/** Existing rows may render during refresh; a source-free Home is ready when initial loading ends. */
internal fun isInitialHomeContentReady(
    hasRenderableHomeRows: Boolean,
    showNoSources: Boolean,
    isInitialHomeContentLoading: Boolean,
): Boolean = hasRenderableHomeRows || (showNoSources && !isInitialHomeContentLoading)
