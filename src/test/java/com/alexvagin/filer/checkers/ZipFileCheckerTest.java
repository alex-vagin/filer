package com.alexvagin.filer.checkers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ZipFileCheckerTest {

    @Test
    void test() {
        ZipFileChecker zipFileChecker = new ZipFileChecker();
        boolean result = zipFileChecker.test(this.getClass().getClassLoader().getResourceAsStream("test.zip"));
        assertTrue(result);
    }
}
