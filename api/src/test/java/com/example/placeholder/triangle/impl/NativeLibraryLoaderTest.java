package com.example.placeholder.triangle.impl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class NativeLibraryLoaderTest {

    @Test
    void aLibraryThatIsNotBundledFailsToLink() {
        assertThatThrownBy(() -> NativeLibraryLoader.load("no-such-library"))
                .isInstanceOf(UnsatisfiedLinkError.class)
                .hasMessageContaining("no-such-library")
                .hasMessageContaining("not on the classpath");
    }

    @Test
    void theFileThePropertyNamesIsLoadedInsteadOfTheBundledLibrary() {
        String property = "triangle.test.library";
        System.setProperty(property, "no-such-file.dll");
        try {
            assertThatThrownBy(() -> NativeLibraryLoader.load("no-such-library", property))
                    .isInstanceOf(UnsatisfiedLinkError.class)
                    .hasMessageContaining("no-such-file.dll")
                    .hasMessageNotContaining("not on the classpath");
        } finally {
            System.clearProperty(property);
        }
    }
}
