package dev.nestaida.mtr4atc.common;

import java.util.Objects;

public record BlockSectionId(String value) {
    public BlockSectionId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) throw new IllegalArgumentException("Block section ID must not be blank");
    }
}
