package com.sumirelabs.pulsar.api;

/** Test-only shape of Pulsar's public chunk-readiness API. */
public interface ExtendedChunk {
    boolean pulsar$isLightReady();
}
