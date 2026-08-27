package com.triagemate.triage.control.rag;

/**
 * Published after a decision explanation is successfully curated.
 * Listeners can use this to trigger embedding generation.
 */
public record ExplanationCuratedEvent(long explanationId) {}
