package com.graphhopper.routing.weighting.custom;

/**
 * Runs the tests of ClosureBackendTest for the class file backend: same results as Janino, same rejections.
 */
public class ClassFileBackendTest extends ClosureBackendTest {
    @Override
    protected boolean useClassFile() {
        return true;
    }
}
