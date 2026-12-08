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
}
