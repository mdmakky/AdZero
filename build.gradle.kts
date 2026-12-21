plugins {
    // Puts every plugin build-logic depends on (AGP, Compose, KSP, Hilt) on one shared classpath.
    id("adzero.library") apply false
}
