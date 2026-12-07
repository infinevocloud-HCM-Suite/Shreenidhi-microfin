package com.shreenidhi.microfin.architecture.fixtures;

/** Negative fixture verifying ArchUnit catches System.out / PrintStream usage. */
public class PrintStreamViolationFixture {

    public void logBadly() {
        System.out.println("forbidden");
    }
}

