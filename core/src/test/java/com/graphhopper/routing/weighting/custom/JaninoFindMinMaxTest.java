package com.graphhopper.routing.weighting.custom;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;

/**
 * Runs the tests of FindMinMaxTest for the Janino backend (the default is the closure backend).
 */
class JaninoFindMinMaxTest extends FindMinMaxTest {
    @BeforeAll
    static void useJanino() {
        CustomModelParser.setUseJanino(true);
    }

    @AfterAll
    static void useDefault() {
        CustomModelParser.setUseJanino(false);
    }
}
