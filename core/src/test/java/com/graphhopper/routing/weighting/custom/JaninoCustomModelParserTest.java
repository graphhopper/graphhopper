package com.graphhopper.routing.weighting.custom;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;

/**
 * Runs the tests of CustomModelParserTest for the Janino backend (the default is the closure backend).
 */
class JaninoCustomModelParserTest extends CustomModelParserTest {
    @BeforeAll
    static void useJanino() {
        CustomModelParser.setUseJanino(true);
    }

    @AfterAll
    static void useDefault() {
        CustomModelParser.setUseJanino(false);
    }
}
